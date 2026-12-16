# -*- coding: utf-8 -*-
"""CrossEncoder 精排：对召回候选做二次相关性打分。

流程：向量/关键词召回 RAG_RECALL_K 条 → bge-reranker 打分 → 保留 RAG_RERANK_K 条。
模型默认使用本地 models/bge-reranker-base；未下载或加载失败时自动退回原始排序，
不影响问答链路可用性。
"""
import logging
import os
import threading
from typing import Any, Dict, List, Optional, Tuple

logger = logging.getLogger("fitness_ai.rerank")

BASE_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DEFAULT_MODEL_DIR = os.path.join(BASE_DIR, "models", "bge-reranker-base")

_model = None
_model_failed = False
_model_lock = threading.Lock()


def _env_bool(name: str, default: bool) -> bool:
    value = os.getenv(name)
    if value is None or value == "":
        return default
    return value.strip().lower() not in ("0", "false", "no", "off")


def _env_int(name: str, default: int) -> int:
    try:
        return int(os.getenv(name) or default)
    except (TypeError, ValueError):
        return default


def enabled() -> bool:
    return _env_bool("RAG_RERANK_ENABLED", True)


def recall_k() -> int:
    return max(1, _env_int("RAG_RECALL_K", 10))


def rerank_k() -> int:
    return max(1, _env_int("RAG_RERANK_K", 5))


def model_path() -> str:
    return (os.getenv("RAG_RERANK_MODEL") or DEFAULT_MODEL_DIR).strip()


def _load_model():
    """懒加载本地 CrossEncoder；失败只记录一次并永久降级。"""
    global _model, _model_failed
    if _model is not None:
        return _model
    if _model_failed:
        return None
    with _model_lock:
        if _model is not None:
            return _model
        if _model_failed:
            return None
        path = model_path()
        if not os.path.isdir(path):
            logger.warning("rerank 模型目录不存在，跳过精排: %s", path)
            _model_failed = True
            return None
        try:
            from sentence_transformers import CrossEncoder

            _model = CrossEncoder(
                path,
                device=os.getenv("RAG_RERANK_DEVICE") or os.getenv("EMBED_DEVICE") or "cpu",
                max_length=_env_int("RAG_RERANK_MAX_LENGTH", 512),
            )
            logger.info("rerank 模型加载完成: %s", path)
        except Exception as exc:  # noqa: BLE001 模型损坏或依赖缺失时降级
            logger.warning("rerank 模型加载失败，跳过精排: %s", exc)
            _model_failed = True
            _model = None
    return _model


def rerank(query: str, docs: List[Dict[str, Any]],
           top_k: Optional[int] = None) -> Tuple[List[Dict[str, Any]], bool]:
    """对候选文档精排，返回 (文档列表, 是否实际执行精排)。

    文档需包含 content 或 text 字段；执行精排时写入 rerank_score。
    """
    if not docs:
        return [], False
    limit = max(1, top_k or rerank_k())
    if not enabled():
        return docs[:limit], False
    model = _load_model()
    if model is None:
        return docs[:limit], False

    pairs = []
    for doc in docs:
        text = doc.get("content") or doc.get("text") or ""
        pairs.append((query or "", str(text)))
    if not any(text.strip() for _, text in pairs):
        return docs[:limit], False

    try:
        scores = model.predict(
            pairs,
            batch_size=_env_int("RAG_RERANK_BATCH_SIZE", 8),
            show_progress_bar=False,
        )
        ranked = []
        for doc, score in zip(docs, scores):
            item = dict(doc)
            item["rerank_score"] = round(float(score), 4)
            ranked.append(item)
        ranked.sort(key=lambda item: item["rerank_score"], reverse=True)
        logger.info("rerank 完成: 候选 %d 条，保留 %d 条，最高分 %.4f",
                    len(docs), min(limit, len(ranked)), ranked[0]["rerank_score"])
        return ranked[:limit], True
    except Exception as exc:  # noqa: BLE001 推理异常时退回原排序
        logger.warning("rerank 推理失败，退回原始排序: %s", exc)
        return docs[:limit], False


def status() -> Dict[str, Any]:
    """供 /health 展示，不触发模型加载。"""
    path = model_path()
    return {
        "enabled": enabled(),
        "model": path,
        "model_available": os.path.isdir(path),
        "loaded": _model is not None,
        "recall_k": recall_k(),
        "rerank_k": rerank_k(),
    }
