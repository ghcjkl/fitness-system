# -*- coding: utf-8 -*-
"""问答输出验收：长度、引用标注、医疗边界检查。"""
import re
from typing import Any, Dict, List, Sequence

from . import qa_params

MAX_ANSWER_CHARS = qa_params.MAX_ANSWER_CHARS
REPORT_ANSWER_CHARS = qa_params.REPORT_ANSWER_CHARS

_BRACKET_RE = re.compile(r"[\[【]([^\[\]【】]+)[\]】]")
_ID_TOKEN_RE = re.compile(r"^[A-Za-z0-9#_-]+$")

FORBIDDEN_PATTERNS = (
    re.compile(r"(?<!不)诊断为"),
    re.compile(r"(?<!不)确诊为"),
    re.compile(r"(?<!不)建议服用"),
    re.compile(r"(?<!不)建议口服"),
    re.compile(r"(?<!不)推荐服用"),
    re.compile(r"(?<!不)推荐用药"),
    re.compile(r"(?<!不)推荐药物"),
    re.compile(r"开具处方"),
    re.compile(r"开处方"),
)

REFUSAL_HINTS = ("知识库暂无", "暂无相关", "没有相关", "资料未覆盖", "资料中没有", "无法根据知识库")


def _citation_tokens(text: str) -> List[str]:
    tokens: List[str] = []
    for inner in _BRACKET_RE.findall(text or ""):
        head = inner.strip().split()[0] if inner.strip() else ""
        if head and _ID_TOKEN_RE.match(head):
            tokens.append(head)
    return tokens


def _is_valid_ref(token: str, doc_ids: Sequence[str]) -> bool:
    if token in doc_ids:
        return True
    if token.isdigit():
        return 1 <= int(token) <= len(doc_ids)
    return False


def _truncate(text: str, limit: int) -> str:
    cut = text[:limit]
    for mark in ("。", "！", "？", "；", "\n"):
        index = cut.rfind(mark)
        if index >= limit // 2:
            return cut[:index + 1].strip()
    return cut.rstrip() + "…"


def check_answer(answer: str, doc_ids: Sequence[str],
                 max_chars: int = MAX_ANSWER_CHARS,
                 require_citation: bool = True) -> Dict[str, Any]:
    """ok=False 表示缺引用、引用越界或医疗越界，需要上层重试或回退。"""
    text = (answer or "").strip()
    repaired: List[str] = []
    reasons: List[str] = []

    if not text:
        return {"ok": False, "text": "", "repaired": repaired, "reasons": ["回答为空"]}

    if len(text) > max_chars:
        text = _truncate(text, max_chars)
        repaired.append("回答超过 %d 字，已按句子截断" % max_chars)

    if require_citation and doc_ids:
        tokens = _citation_tokens(text)
        if not tokens:
            if not any(hint in text for hint in REFUSAL_HINTS):
                reasons.append("未标注引用编号")
        else:
            unknown = sorted({token for token in tokens if not _is_valid_ref(token, doc_ids)})
            if unknown:
                reasons.append("引用了不存在的资料：%s" % "、".join(unknown))

    hits: List[str] = []
    for pattern in FORBIDDEN_PATTERNS:
        match = pattern.search(text)
        if match and match.group(0) not in hits:
            hits.append(match.group(0))
    if hits:
        reasons.append("涉及诊断或用药：%s" % "、".join(hits))

    return {"ok": not reasons, "text": text, "repaired": repaired, "reasons": reasons}
