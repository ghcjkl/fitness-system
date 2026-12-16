# -*- coding: utf-8 -*-
"""文档解析与切块：当前支持 Markdown、TXT 与 Word(.docx)。

- 按标题（# ~ #### 或 Word 标题样式）分节，小节内按句子切块，块长 320 字、相邻块重叠 40 字；
- 小节标题带上文档标题（“文档 · 小节”），检索结果和前端来源更易读；
- Word 表格按行转成“单元格 | 单元格”文本并入正文；
- 解析失败抛出 ValueError，由接口层转成 400。
"""
import io
import os
import re
from typing import Dict, List, Tuple

CHUNK_SIZE = int(os.getenv("RAG_CHUNK_SIZE") or 320)
CHUNK_OVERLAP = int(os.getenv("RAG_CHUNK_OVERLAP") or 40)
MAX_FILE_SIZE = 50 * 1024 * 1024

ALLOWED_EXT = {".md": "md", ".markdown": "md", ".txt": "txt", ".docx": "docx"}

_SENTENCE_RE = re.compile(r"(?<=[。；;！!？?\n])")
_HEADING_RE = re.compile(r"^(#{1,4})\s+(.+?)\s*#*$")
_DOCX_HEADING_RE = re.compile(r"^(?:heading|标题)\s*([1-6])$", re.IGNORECASE)


def file_type(filename: str) -> str:
    ext = os.path.splitext(filename or "")[1].lower()
    if ext not in ALLOWED_EXT:
        raise ValueError("暂不支持的文件类型：%s（当前支持 .md / .txt / .docx）" % (ext or "未知"))
    return ALLOWED_EXT[ext]


def split_text(text: str) -> List[str]:
    """按句子切块，块长不超过 CHUNK_SIZE，相邻块保留 CHUNK_OVERLAP 字重叠。"""
    text = (text or "").strip()
    if not text:
        return []
    sentences = [s for s in _SENTENCE_RE.split(text) if s and s.strip()]
    chunks: List[str] = []
    current = ""
    for sentence in sentences:
        if len(current) + len(sentence) <= CHUNK_SIZE:
            current += sentence
            continue
        if current:
            chunks.append(current)
            tail = current[-CHUNK_OVERLAP:] if CHUNK_OVERLAP > 0 else ""
            current = tail + sentence
        else:
            current = sentence
        while len(current) > CHUNK_SIZE:
            chunks.append(current[:CHUNK_SIZE])
            current = current[CHUNK_SIZE - CHUNK_OVERLAP:]
    if current.strip():
        chunks.append(current)
    return [chunk.strip() for chunk in chunks if chunk.strip()]


def _decode(data: bytes) -> str:
    for encoding in ("utf-8-sig", "gb18030"):
        try:
            return data.decode(encoding)
        except UnicodeDecodeError:
            continue
    return data.decode("utf-8", errors="replace")


def _parse_markdown(text: str, stem: str) -> Tuple[str, List[Dict[str, str]]]:
    title = stem
    sections: List[Tuple[str, str]] = []
    current_title = stem
    buffer: List[str] = []

    def flush():
        body = "\n".join(buffer).strip()
        if body:
            sections.append((current_title, body))

    for line in text.splitlines():
        match = _HEADING_RE.match(line.strip())
        if match:
            flush()
            heading = match.group(2).strip()
            if title == stem and match.group(1) == "#":
                title = heading
            current_title = heading
            buffer = []
            continue
        buffer.append(line)
    flush()

    if not sections:
        sections = [(title, text)]

    chunks: List[Dict[str, str]] = []
    for section_title, body in sections:
        label = title if section_title == title else "%s · %s" % (title, section_title)
        for piece in split_text(body):
            chunks.append({"title": label, "content": piece})
    return title, chunks


def _parse_text(text: str, stem: str) -> Tuple[str, List[Dict[str, str]]]:
    chunks = [{"title": stem, "content": piece} for piece in split_text(text)]
    return stem, chunks


def _docx_heading_level(style_name: str) -> int:
    """识别 Word 标题样式：Heading 1 / 标题 1 / Title。"""
    name = (style_name or "").strip()
    if name.lower() == "title":
        return 1
    match = _DOCX_HEADING_RE.match(name)
    return int(match.group(1)) if match else 0


def _parse_docx(data: bytes, stem: str) -> Tuple[str, List[Dict[str, str]]]:
    """按正文顺序解析段落与表格，标题样式作为分节依据。"""
    try:
        from docx import Document
        from docx.oxml.ns import qn
        from docx.table import Table
        from docx.text.paragraph import Paragraph
    except ImportError:
        raise ValueError("服务缺少 python-docx 依赖，无法解析 Word 文件")
    try:
        document = Document(io.BytesIO(data))
    except Exception:
        raise ValueError("Word 文件解析失败，请确认文件未损坏")

    title = stem
    sections: List[Tuple[str, str]] = []
    current_title = stem
    buffer: List[str] = []

    def flush():
        body = "\n".join(buffer).strip()
        if body:
            sections.append((current_title, body))
        buffer.clear()

    for child in document.element.body.iterchildren():
        if child.tag == qn("w:p"):
            paragraph = Paragraph(child, document)
            text = paragraph.text.strip()
            if not text:
                continue
            level = _docx_heading_level(paragraph.style.name if paragraph.style else "")
            if level:
                flush()
                if title == stem and level == 1:
                    title = text
                current_title = text
            else:
                buffer.append(text)
        elif child.tag == qn("w:tbl"):
            table = Table(child, document)
            rows = []
            for row in table.rows:
                cells = [cell.text.strip().replace("\n", " ") for cell in row.cells]
                if any(cells):
                    rows.append(" | ".join(cells))
            if rows:
                buffer.append("\n".join(rows))
    flush()

    if not sections:
        raise ValueError("Word 文件里没有可用文本，扫描版图片请先转成文字")

    chunks: List[Dict[str, str]] = []
    for section_title, body in sections:
        label = title if section_title == title else "%s · %s" % (title, section_title)
        for piece in split_text(body):
            chunks.append({"title": label, "content": piece})
    return title, chunks


def parse(filename: str, data: bytes) -> Tuple[str, List[Dict[str, str]]]:
    """解析上传文件，返回 (文档标题, 知识块列表)。"""
    if len(data) > MAX_FILE_SIZE:
        raise ValueError("文件超过 50MB 限制")
    ftype = file_type(filename)
    stem = os.path.splitext(os.path.basename(filename))[0] or "未命名文档"
    if ftype == "docx":
        title, chunks = _parse_docx(data, stem)
    else:
        text = _decode(data)
        if not text.strip():
            raise ValueError("文件内容为空或无法解析")
        if ftype == "md":
            title, chunks = _parse_markdown(text, stem)
        else:
            title, chunks = _parse_text(text, stem)
    if not chunks:
        raise ValueError("未解析出有效内容")
    return title, chunks


def extension(filename: str) -> str:
    return os.path.splitext(filename or "")[1].lower()
