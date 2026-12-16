# -*- coding: utf-8 -*-
"""MySQL 知识库：文档解析、切块、向量化、CRUD 与向量检索。

MySQL 是唯一数据源：文档写 kb_document，切块和 512 维向量写 kb_chunk。
检索时从 MySQL 加载向量矩阵做余弦召回，再由 reranker 精排。
"""
import hashlib
import logging
import os
import re
import threading
from io import BytesIO
from typing import Any, Dict, List, Optional

import numpy as np
import pymysql

from . import db, vector_store

logger = logging.getLogger("fitness_ai.knowledge_db")

CHUNK_SIZE = int(db.env("RAG_DB_CHUNK_SIZE", "320"))
CHUNK_OVERLAP = int(db.env("RAG_DB_CHUNK_OVERLAP", "50"))
# 切块参数兜底：块长必须为正，重叠必须小于块长，否则切块循环步长为 0 会死循环
if CHUNK_SIZE <= 0:
    CHUNK_SIZE = 320
if CHUNK_OVERLAP < 0:
    CHUNK_OVERLAP = 0
if CHUNK_OVERLAP >= CHUNK_SIZE:
    CHUNK_OVERLAP = max(0, CHUNK_SIZE // 4)
MIN_SCORE = float(db.env("RAG_DB_MIN_SCORE", "0.30"))
MAX_FILE_SIZE = 50 * 1024 * 1024

_SENTENCE_RE = re.compile(r"(?<=[。！？；;])")
_SECTION_CN_RE = re.compile(r"^[一二三四五六七八九十百]+、.+")
_SECTION_CHAPTER_RE = re.compile(r"^第[一二三四五六七八九十百]+[章节部分].*")

_cache_lock = threading.Lock()
_cache_signature = None
_cache_rows: List[Dict[str, Any]] = []
_cache_matrix = None


def _invalidate_cache() -> None:
    global _cache_signature, _cache_rows, _cache_matrix
    with _cache_lock:
        _cache_signature = None
        _cache_rows = []
        _cache_matrix = None


def _section_title(line: str) -> Optional[str]:
    """识别 Markdown 标题、中文序号标题和【小节】标题。"""
    line = line.strip()
    if not line or len(line) > 60:
        return None
    if line.startswith("#"):
        title = line.lstrip("#").strip()
        return title or None
    if _SECTION_CN_RE.match(line) or _SECTION_CHAPTER_RE.match(line):
        return line
    if line.startswith("【") and line.endswith("】") and len(line) <= 30:
        return line.strip("【】")
    return None


def _split_long(text: str) -> List[str]:
    """超长段落按句子切分，并保留少量重叠，避免语义被截断。"""
    sentences = [s for s in _SENTENCE_RE.split(text) if s.strip()]
    chunks, current = [], ""
    for sentence in sentences:
        if len(sentence) > CHUNK_SIZE:
            if current.strip():
                chunks.append(current.strip())
                current = ""
            start = 0
            while start < len(sentence):
                chunks.append(sentence[start:start + CHUNK_SIZE])
                start += CHUNK_SIZE - CHUNK_OVERLAP
            continue
        if len(current) + len(sentence) <= CHUNK_SIZE:
            current += sentence
        else:
            if current.strip():
                chunks.append(current.strip())
            current = (current[-CHUNK_OVERLAP:] if CHUNK_OVERLAP else "") + sentence
            while len(current) > CHUNK_SIZE:
                chunks.append(current[:CHUNK_SIZE])
                current = current[CHUNK_SIZE - CHUNK_OVERLAP:]
    if current.strip():
        chunks.append(current.strip())
    return [c.strip() for c in chunks if c.strip()]


def _split_body(body: str) -> List[str]:
    paragraphs = [p.strip() for p in re.split(r"\n\s*\n", body) if p.strip()]
    if not paragraphs:
        paragraphs = [body.strip()]
    chunks, current = [], ""
    for paragraph in paragraphs:
        if len(paragraph) > CHUNK_SIZE:
            if current.strip():
                chunks.append(current.strip())
                current = ""
            chunks.extend(_split_long(paragraph))
        elif not current:
            current = paragraph
        elif len(current) + 1 + len(paragraph) <= CHUNK_SIZE:
            current += "\n" + paragraph
        else:
            chunks.append(current.strip())
            current = paragraph
    if current.strip():
        chunks.append(current.strip())
    return [c for c in chunks if c.strip()]


def split_chunks(text: str, doc_title: str) -> List[Dict[str, str]]:
    """按小节和段落切块，块标题带上文档名和小节名。"""
    text = (text or "").replace("\r\n", "\n").replace("\r", "\n").strip()
    if not text:
        return []

    sections, section_title, lines = [], "", []
    for line in text.split("\n"):
        title = _section_title(line)
        if title is not None:
            if lines and any(item.strip() for item in lines):
                sections.append((section_title, "\n".join(lines)))
            section_title, lines = title, []
        else:
            lines.append(line)
    if lines and any(item.strip() for item in lines):
        sections.append((section_title, "\n".join(lines)))
    if not sections:
        sections = [("", text)]

    chunks = []
    for title, body in sections:
        body = body.strip()
        if not body:
            continue
        for piece in _split_body(body):
            chunk_title = doc_title if not title else "%s · %s" % (doc_title, title)
            chunks.append({"title": chunk_title[:200], "content": piece})
    if not chunks:
        chunks.append({"title": doc_title[:200], "content": text})
    return chunks


def _decode_text(raw: bytes) -> str:
    for encoding in ("utf-8-sig", "utf-8", "gb18030"):
        try:
            return raw.decode(encoding)
        except UnicodeDecodeError:
            continue
    raise ValueError("文件编码无法识别，请使用 UTF-8 编码的文本")


def _extract_text(filename: str, raw: bytes):
    ext = os.path.splitext(filename)[1].lower().lstrip(".")
    if ext in ("txt", "md", "markdown"):
        return _decode_text(raw), ("md" if ext in ("md", "markdown") else "txt")
    if ext == "docx":
        from docx import Document

        document = Document(BytesIO(raw))
        parts = [p.text.strip() for p in document.paragraphs if p.text.strip()]
        for table in document.tables:
            for row in table.rows:
                cells = [cell.text.strip() for cell in row.cells if cell.text.strip()]
                if cells:
                    parts.append(" | ".join(cells))
        return "\n".join(parts), "docx"
    raise ValueError("仅支持 .txt、.md、.docx 文件")


def _derive_title(text: str, filename: str, provided: Optional[str]) -> str:
    if provided and provided.strip():
        return provided.strip()[:200]
    for line in text.splitlines():
        line = line.strip()
        if line:
            title = re.sub(r"^#+\s*", "", line).strip()
            if title:
                return title[:200]
    stem = os.path.splitext(os.path.basename(filename))[0]
    return (stem or "未命名文档")[:200]


def _format_time(value) -> str:
    return value.strftime("%Y-%m-%d %H:%M:%S") if value else ""


def _doc_row(row: Dict[str, Any]) -> Dict[str, Any]:
    return {
        "id": row["id"],
        "title": row["title"],
        "filename": row.get("filename") or "",
        "fileType": row.get("file_type") or "",
        "fileSize": int(row.get("file_size") or 0),
        "chunkCount": int(row.get("chunk_count") or 0),
        "status": row.get("status") or "",
        "createdAt": _format_time(row.get("created_at")),
        "updatedAt": _format_time(row.get("updated_at")),
    }


def upload_document(filename: str, raw: bytes, title: Optional[str] = None) -> Dict[str, Any]:
    if not raw:
        raise ValueError("文件内容为空")
    if len(raw) > MAX_FILE_SIZE:
        raise ValueError("文件超过 50MB 限制")
    if not filename:
        filename = "未命名.txt"

    text, file_type = _extract_text(filename, raw)
    text = text.strip()
    if not text:
        raise ValueError("文档没有可提取的文本")
    doc_title = _derive_title(text, filename, title)
    text_lines = text.splitlines()
    if text_lines:
        first_line = re.sub(r"^#+\s*", "", text_lines[0].strip()).strip()
        if first_line and first_line == doc_title:
            text = "\n".join(text_lines[1:]).strip() or text
    file_hash = hashlib.sha256(raw).hexdigest()

    with db.connect() as conn:
        with conn.cursor() as cur:
            cur.execute("SELECT id,title,chunk_count FROM kb_document WHERE file_hash=%s", (file_hash,))
            existing = cur.fetchone()
    if existing:
        return {
            "id": existing["id"],
            "title": existing["title"],
            "filename": filename,
            "chunkCount": int(existing["chunk_count"] or 0),
            "duplicated": True,
        }

    chunks = split_chunks(text, doc_title)
    if not chunks:
        raise ValueError("切块结果为空")
    vectors = vector_store.encode([chunk["content"] for chunk in chunks])
    if vectors is None:
        raise RuntimeError("向量模型不可用，请检查 models/bge-small-zh-v1.5")

    try:
        with db.connect() as conn:
            with conn.cursor() as cur:
                cur.execute(
                    """INSERT INTO kb_document
                       (title, filename, file_type, file_hash, file_path, file_size, chunk_count, status)
                       VALUES (%s,%s,%s,%s,%s,%s,%s,%s)""",
                    (doc_title, filename[:255], file_type, file_hash, None, len(raw), 0, "processing"),
                )
                document_id = cur.lastrowid
                payload = []
                for index, (chunk, vector) in enumerate(zip(chunks, vectors)):
                    payload.append((
                        document_id,
                        index,
                        chunk["title"],
                        chunk["content"],
                        np.asarray(vector, dtype="<f4").tobytes(),
                    ))
                cur.executemany(
                    "INSERT INTO kb_chunk (document_id, seq, title, content, embedding) VALUES (%s,%s,%s,%s,%s)",
                    payload,
                )
                cur.execute(
                    "UPDATE kb_document SET chunk_count=%s, status='ready' WHERE id=%s",
                    (len(chunks), document_id),
                )
            conn.commit()
    except pymysql.err.IntegrityError:
        with db.connect() as conn:
            with conn.cursor() as cur:
                cur.execute("SELECT id,title,chunk_count FROM kb_document WHERE file_hash=%s", (file_hash,))
                existing = cur.fetchone()
        if existing:
            return {
                "id": existing["id"],
                "title": existing["title"],
                "filename": filename,
                "chunkCount": int(existing["chunk_count"] or 0),
                "duplicated": True,
            }
        raise

    _invalidate_cache()
    logger.info("知识文档入库完成: id=%s, title=%s, chunks=%s", document_id, doc_title, len(chunks))
    return {
        "id": document_id,
        "title": doc_title,
        "filename": filename,
        "fileType": file_type,
        "fileSize": len(raw),
        "chunkCount": len(chunks),
        "status": "ready",
        "duplicated": False,
    }


def _ensure_cache() -> None:
    global _cache_signature, _cache_rows, _cache_matrix
    with _cache_lock:
        with db.connect() as conn:
            with conn.cursor() as cur:
                cur.execute(
                    "SELECT COUNT(*) AS total, COALESCE(MAX(id),0) AS max_id, "
                    "COALESCE(MAX(created_at),'') AS latest FROM kb_chunk"
                )
                stat = cur.fetchone()
                signature = (stat["total"], stat["max_id"], str(stat["latest"]))
                if signature == _cache_signature:
                    return
                cur.execute(
                    """SELECT c.id, c.document_id, c.seq, c.title AS chunk_title,
                              c.content, c.embedding, d.title AS doc_title
                       FROM kb_chunk c JOIN kb_document d ON d.id = c.document_id
                       WHERE d.status = 'ready' AND c.embedding IS NOT NULL
                       ORDER BY c.id"""
                )
                rows = cur.fetchall()

        vectors, valid_rows = [], []
        for row in rows:
            vector = np.frombuffer(row["embedding"], dtype=np.float32)
            if vector.size == 0:
                continue
            vectors.append(vector)
            valid_rows.append(row)
        matrix = np.vstack(vectors).astype(np.float32) if vectors else None
        if matrix is not None:
            norms = np.linalg.norm(matrix, axis=1, keepdims=True)
            norms[norms == 0] = 1.0
            matrix = matrix / norms
        _cache_signature = signature
        _cache_rows = valid_rows
        _cache_matrix = matrix
        logger.info("MySQL 知识向量缓存已加载: %s 个块", len(valid_rows))


def search(query: str, top_k: int = 10) -> List[Dict[str, Any]]:
    """从 MySQL 向量缓存中做余弦召回。"""
    query = (query or "").strip()
    if not query:
        return []
    _ensure_cache()
    if _cache_matrix is None or not _cache_rows:
        return []
    query_vectors = vector_store.encode([query])
    if query_vectors is None:
        return []
    query_vector = np.asarray(query_vectors[0], dtype=np.float32)
    norm = float(np.linalg.norm(query_vector))
    if norm:
        query_vector = query_vector / norm
    scores = _cache_matrix @ query_vector

    results = []
    for index in np.argsort(-scores)[:max(1, int(top_k))]:
        score = float(scores[int(index)])
        if score < MIN_SCORE:
            continue
        row = _cache_rows[int(index)]
        results.append({
            "id": "kb-%03d" % int(row["document_id"]),
            "document_id": int(row["document_id"]),
            "chunk_id": "chunk-%d" % int(row["id"]),
            "title": row["doc_title"],
            "section": row["chunk_title"],
            "content": row["content"],
            "score": round(score, 4),
        })
    return results


def list_documents(page_num: int = 1, page_size: int = 10, keyword: Optional[str] = None) -> Dict[str, Any]:
    page_num = max(1, int(page_num or 1))
    page_size = min(100, max(1, int(page_size or 10)))
    where, params = "", []
    if keyword and keyword.strip():
        like = "%" + keyword.strip() + "%"
        where = "WHERE title LIKE %s OR filename LIKE %s"
        params = [like, like]

    with db.connect() as conn:
        with conn.cursor() as cur:
            cur.execute("SELECT COUNT(*) AS total FROM kb_document " + where, params)
            total = int(cur.fetchone()["total"] or 0)
            cur.execute("SELECT COALESCE(SUM(chunk_count),0) AS total FROM kb_document " + where, params)
            chunk_total = int(cur.fetchone()["total"] or 0)
            cur.execute(
                """SELECT id,title,filename,file_type,file_size,chunk_count,status,created_at,updated_at
                   FROM kb_document %s ORDER BY id DESC LIMIT %%s OFFSET %%s""" % where,
                params + [page_size, (page_num - 1) * page_size],
            )
            rows = cur.fetchall()
    return {
        "records": [_doc_row(row) for row in rows],
        "total": total,
        "documentTotal": total,
        "chunkTotal": chunk_total,
        "pageNum": page_num,
        "pageSize": page_size,
    }


def get_chunks(document_id: int) -> Dict[str, Any]:
    with db.connect() as conn:
        with conn.cursor() as cur:
            cur.execute(
                """SELECT id,title,filename,file_type,file_size,chunk_count,status,created_at,updated_at
                   FROM kb_document WHERE id=%s""",
                (document_id,),
            )
            document = cur.fetchone()
            if not document:
                raise ValueError("文档不存在")
            cur.execute(
                "SELECT seq,title,content FROM kb_chunk WHERE document_id=%s ORDER BY seq",
                (document_id,),
            )
            chunks = cur.fetchall()
    return {"document": _doc_row(document), "chunks": chunks}


def delete_document(document_id: int) -> Dict[str, Any]:
    with db.connect() as conn:
        with conn.cursor() as cur:
            cur.execute("SELECT id,title FROM kb_document WHERE id=%s", (document_id,))
            document = cur.fetchone()
            if not document:
                raise ValueError("文档不存在")
            cur.execute("DELETE FROM kb_chunk WHERE document_id=%s", (document_id,))
            deleted_chunks = cur.rowcount
            cur.execute("DELETE FROM kb_document WHERE id=%s", (document_id,))
        conn.commit()
    _invalidate_cache()
    return {"id": document_id, "title": document["title"], "deletedChunks": deleted_chunks}


def status() -> Dict[str, Any]:
    try:
        with db.connect() as conn:
            with conn.cursor() as cur:
                cur.execute("SELECT COUNT(*) AS documents, COALESCE(SUM(chunk_count),0) AS chunks FROM kb_document")
                stat = cur.fetchone()
                cur.execute("SELECT COUNT(*) AS embedded FROM kb_chunk WHERE embedding IS NOT NULL")
                embedded = int(cur.fetchone()["embedded"] or 0)
        return {
            "database": "mysql",
            "documents": int(stat["documents"] or 0),
            "chunks": int(stat["chunks"] or 0),
            "embedded": embedded,
            "cache_chunks": len(_cache_rows),
        }
    except Exception as exc:  # noqa: BLE001 健康检查不阻断服务
        return {"database": "mysql", "error": str(exc)}
