# -*- coding: utf-8 -*-
"""向量检索：知识块载入 + 本地 bge 编码 + numpy 余弦相似度；模型不可用时 search() 返回 None，由 rag.py 降级为关键词检索。"""
import hashlib
import json
import logging
import os
import threading
from typing import Any, Dict, Iterable, List, Optional

from . import db, retrieval_params
from .ingest import split_text
from .knowledge import KNOWLEDGE

logger = logging.getLogger("fitness_ai.vector")

BASE_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MODEL_DIR = os.getenv("EMBED_MODEL_PATH") or os.path.join(BASE_DIR, "models", "bge-small-zh-v1.5")
INDEX_DIR = os.getenv("RAG_INDEX_DIR") or os.path.join(BASE_DIR, "data")
MIN_SCORE = float(os.getenv("RAG_MIN_SCORE") or retrieval_params.DEFAULT_MIN_SCORE)

_model = None
_model_failed = False
_model_lock = threading.Lock()
_index_lock = threading.Lock()
_matrix = None
_chunks: List[Dict[str, Any]] = []
_index_signature = ""


def _knowledge_chunks() -> List[Dict[str, Any]]:
    chunks: List[Dict[str, Any]] = []
    for entry in KNOWLEDGE:
        pieces = split_text(entry["content"]) or [entry["content"].strip()]
        for piece in pieces:
            chunks.append({
                "id": entry["id"],
                "title": entry["title"],
                "text": piece,
                "embed_text": "%s：%s" % (entry["title"], piece),
                "embedding": None,
            })
    return chunks


def _db_chunks() -> List[Dict[str, Any]]:
    if not db.available():
        return []
    try:
        rows = db.all_chunks()
    except Exception as exc:  # noqa: BLE001 数据库异常时退回内置知识
        logger.warning("读取知识块失败，退回内置知识: %s", exc)
        return []
    chunks: List[Dict[str, Any]] = []
    for row in rows:
        title = row.get("title") or row.get("doc_title") or ""
        chunks.append({
            "id": "doc-%d#%d" % (row["document_id"], row["seq"]),
            "title": title,
            "text": row["content"],
            "embed_text": "%s：%s" % (title, row["content"]),
            "embedding": row.get("embedding"),
            "db_id": row.get("id"),
        })
    return chunks


def _build_chunks() -> List[Dict[str, Any]]:
    chunks = _db_chunks()
    return chunks or _knowledge_chunks()


def _signature(chunks: List[Dict[str, Any]]) -> str:
    raw = "|".join(
        "%s:%s" % (c["id"], hashlib.md5(c["text"].encode("utf-8")).hexdigest())
        for c in chunks
    )
    raw += "|" + os.path.basename(MODEL_DIR)
    return hashlib.md5(raw.encode("utf-8")).hexdigest()


def _load_model():
    """懒加载本地模型；加载失败只记录一次日志并永久返回 None。"""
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
        if not os.path.isdir(MODEL_DIR):
            logger.warning("向量模型目录不存在，降级为关键词检索: %s", MODEL_DIR)
            _model_failed = True
            return None
        try:
            from sentence_transformers import SentenceTransformer

            _model = SentenceTransformer(MODEL_DIR, device=os.getenv("EMBED_DEVICE") or "cpu")
            logger.info("向量模型加载完成: %s", MODEL_DIR)
        except Exception as exc:  # noqa: BLE001 依赖缺失时整体降级
            logger.warning("向量模型加载失败，降级为关键词检索: %s", exc)
            _model_failed = True
            _model = None
    return _model


def encode_texts(texts: List[str]):
    """批量编码并归一化；模型不可用时返回 None。"""
    model = _load_model()
    if model is None or not texts:
        return None
    try:
        return model.encode(texts, normalize_embeddings=True)
    except Exception as exc:  # noqa: BLE001
        logger.warning("文本编码失败: %s", exc)
        return None


def _load_index_files():
    """尝试读取磁盘索引，返回 (matrix, chunks) 或 (None, None)。"""
    npz_path = os.path.join(INDEX_DIR, "vector_index.npy")
    meta_path = os.path.join(INDEX_DIR, "vector_index.json")
    if not (os.path.isfile(npz_path) and os.path.isfile(meta_path)):
        return None, None
    try:
        import numpy as np

        with open(meta_path, "r", encoding="utf-8") as fp:
            meta = json.load(fp)
        matrix = np.load(npz_path)
        if matrix.shape[0] != len(meta.get("chunks", [])):
            return None, None
        return matrix, meta["chunks"]
    except Exception as exc:  # noqa: BLE001 索引损坏时重建
        logger.warning("向量索引读取失败，将重建: %s", exc)
        return None, None


def _save_index(matrix, chunks: List[Dict[str, Any]], signature: str) -> None:
    try:
        import numpy as np

        meta_chunks = [
            {key: value for key, value in chunk.items() if key not in ("embedding", "db_id")}
            for chunk in chunks
        ]
        os.makedirs(INDEX_DIR, exist_ok=True)
        np.save(os.path.join(INDEX_DIR, "vector_index.npy"), matrix)
        with open(os.path.join(INDEX_DIR, "vector_index.json"), "w", encoding="utf-8") as fp:
            json.dump({
                "model": MODEL_DIR,
                "signature": signature,
                "chunks": meta_chunks,
            }, fp, ensure_ascii=False)
    except Exception as exc:  # noqa: BLE001 落盘失败不影响在线检索
        logger.warning("向量索引写入失败（不影响本次检索）: %s", exc)


def _matrix_from_db(chunks: List[Dict[str, Any]]):
    """数据库里向量齐全时直接解码，避免重复编码。"""
    import numpy as np

    values = []
    for chunk in chunks:
        embedding = chunk.get("embedding")
        if embedding is None:
            return None
        values.append(np.frombuffer(bytes(embedding), dtype=np.float32))
    try:
        return np.vstack(values)
    except ValueError:
        return None


def _persist_embeddings(chunks: List[Dict[str, Any]], matrix) -> None:
    pairs = []
    for i, chunk in enumerate(chunks):
        if chunk.get("embedding") is None and chunk.get("db_id"):
            pairs.append((matrix[i].astype("float32").tobytes(), chunk["db_id"]))
    if pairs:
        db.update_embeddings(pairs)


def _ensure_index(model):
    """确保内存索引可用：优先复用磁盘索引，签名不一致时重新编码。"""
    global _matrix, _chunks, _index_signature
    with _index_lock:
        chunks = _build_chunks()
        if not chunks:
            return None, []
        signature = _signature(chunks)
        if _matrix is not None and _index_signature == signature:
            return _matrix, _chunks

        matrix, cached_chunks = _load_index_files()
        if matrix is not None and _signature(cached_chunks) == signature:
            _matrix, _chunks, _index_signature = matrix, cached_chunks, signature
            return _matrix, _chunks

        matrix = _matrix_from_db(chunks)
        if matrix is None:
            vectors = model.encode([c["embed_text"] for c in chunks], normalize_embeddings=True)
            matrix = _as_float32(vectors)
            _persist_embeddings(chunks, matrix)

        _matrix, _chunks, _index_signature = matrix, chunks, signature
        _save_index(matrix, chunks, signature)
        logger.info("向量索引重建完成，共 %d 个知识块", len(chunks))
        return _matrix, _chunks


def _as_float32(vectors):
    import numpy as np

    return np.asarray(vectors, dtype=np.float32)


def invalidate() -> None:
    """知识库变更后调用，下次检索自动重建。"""
    global _matrix, _chunks, _index_signature
    with _index_lock:
        _matrix = None
        _chunks = []
        _index_signature = ""


def _hits_from_index(chunks, scores, top_k: int) -> List[Dict[str, Any]]:
    import numpy as np

    order = np.argsort(-scores)[:max(1, top_k)]
    hits = []
    for i in order:
        score = float(scores[i])
        if score < MIN_SCORE:
            continue
        chunk = {
            key: value
            for key, value in dict(chunks[int(i)]).items()
            if key not in ("embedding", "db_id", "embed_text")
        }
        chunk["score"] = round(score, 4)
        hits.append(chunk)
    return hits


def search(query: str, top_k: int = 4) -> Optional[List[Dict[str, Any]]]:
    """向量检索；模型不可用或无有效命中时返回 None。"""
    query = (query or "").strip()
    if not query:
        return None
    model = _load_model()
    if model is None:
        return None
    try:
        matrix, chunks = _ensure_index(model)
        if matrix is None or len(chunks) == 0:
            return None
        vector = model.encode([query], normalize_embeddings=True)[0]
        scores = matrix @ vector
        return _hits_from_index(chunks, scores, top_k) or None
    except Exception as exc:  # noqa: BLE001 检索失败交给上层降级
        logger.warning("向量检索失败，降级为关键词检索: %s", exc)
        return None


def keyword_score(grams: Iterable[str], query: str, title: str, body: str) -> float:
    matched = {gram for gram in grams if gram in body}
    title_match = bool(title) and title in query
    if len(matched) < retrieval_params.KEYWORD_MIN_GRAMS and not title_match:
        return 0.0
    score = len(matched) * retrieval_params.KEYWORD_GRAM_WEIGHT
    if title_match:
        score += retrieval_params.KEYWORD_TITLE_BONUS
    return score


def keyword_hits(text: str, top_k: int = 4) -> Optional[List[Dict[str, Any]]]:
    """关键词兜底：标题命中，或至少命中 KEYWORD_MIN_GRAMS 个查询二元组。"""
    query = (text or "").strip().lower()
    if not query:
        return None
    chunks = _build_chunks()
    if not chunks:
        return None
    grams = {
        query[i:i + 2]
        for i in range(len(query) - 1)
        if len(query[i:i + 2].strip()) == 2
    }
    scored = []
    for chunk in chunks:
        title = (chunk.get("title") or "").lower()
        body = title + chunk["text"].lower()
        score = keyword_score(grams, query, title, body)
        if score > 0:
            scored.append((score, chunk))
    if not scored:
        return None
    scored.sort(key=lambda pair: -pair[0])

    hits, seen = [], set()
    for score, chunk in scored:
        if chunk["id"] in seen:
            continue
        seen.add(chunk["id"])
        hits.append({
            "id": chunk["id"],
            "title": chunk["title"],
            "text": chunk["text"],
            "score": round(score, 2),
        })
        if len(hits) >= top_k:
            break
    return hits or None


def status() -> Dict[str, Any]:
    """供 /health 展示，不触发模型加载。"""
    database = db.stats()
    return {
        "embedding_model": os.path.basename(MODEL_DIR),
        "model_available": os.path.isdir(MODEL_DIR),
        "index_ready": os.path.isfile(os.path.join(INDEX_DIR, "vector_index.npy")),
        "loaded": _matrix is not None,
        "chunks_in_memory": len(_chunks),
        "database": database,
    }
