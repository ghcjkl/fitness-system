# -*- coding: utf-8 -*-
"""知识库管理接口：上传文档、查看文档与切块、删除、检索调试。"""
import hashlib
import logging
import os
from typing import Any, Dict

from fastapi import APIRouter, Depends, File, Form, HTTPException, Query, UploadFile

from . import db, ingest, vector_store
from .auth import check_rag_token

logger = logging.getLogger("fitness_ai.knowledge")

# 知识库属于管理操作，整个路由统一要求令牌
router = APIRouter(prefix="/knowledge", tags=["knowledge"],
                   dependencies=[Depends(check_rag_token)])

MAX_FILE_BYTES = 20 * 1024 * 1024

BASE_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
STORE_DIR = os.getenv("KB_FILE_DIR") or os.path.join(BASE_DIR, "data", "knowledge")


def _require_db() -> None:
    if not db.available():
        raise HTTPException(status_code=503, detail="知识库数据库暂不可用，请检查 MySQL")


@router.post("/upload")
async def upload(file: UploadFile = File(...), title: str = Form("")):
    _require_db()
    filename = file.filename or "未命名.txt"
    data = await file.read()
    if len(data) > MAX_FILE_BYTES:
        raise HTTPException(status_code=413, detail="知识文档不能超过 20MB")
    try:
        ftype = ingest.file_type(filename)
        doc_title, chunks = ingest.parse(filename, data)
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc))

    file_hash = hashlib.sha256(data).hexdigest()
    existing = db.find_by_hash(file_hash)
    if existing:
        return {
            "id": int(existing["id"]),
            "title": existing["title"],
            "chunkCount": int(existing.get("chunk_count") or 0),
            "duplicated": True,
        }

    if title and title.strip():
        doc_title = title.strip()[:200]
    texts = ["%s：%s" % (chunk["title"], chunk["content"]) for chunk in chunks]
    vectors = vector_store.encode_texts(texts)

    prepared = []
    for i, chunk in enumerate(chunks):
        embedding = vectors[i].astype("float32").tobytes() if vectors is not None else None
        prepared.append({
            "title": chunk["title"],
            "content": chunk["content"],
            "embedding": embedding,
        })

    os.makedirs(STORE_DIR, exist_ok=True)
    file_path = os.path.join(STORE_DIR, file_hash + ingest.extension(filename))
    try:
        with open(file_path, "wb") as fp:
            fp.write(data)
    except OSError as exc:
        logger.warning("原始文件保存失败（不影响入库）: %s", exc)
        file_path = None

    doc_id = db.create_document(
        doc_title, filename, ftype, file_hash,
        file_path, len(data), prepared,
    )
    vector_store.invalidate()
    return {
        "id": doc_id,
        "title": doc_title,
        "chunkCount": len(prepared),
        "duplicated": False,
    }


@router.get("/documents")
def list_documents(pageNum: int = Query(1, ge=1), pageSize: int = Query(10, ge=1, le=100),
                   keyword: str = Query("", max_length=100)):
    _require_db()
    total, records = db.list_documents(pageNum, pageSize, keyword)
    return {
        "total": total,
        "documentTotal": db.count_documents(),
        "chunkTotal": db.count_chunks(),
        "pageNum": pageNum,
        "pageSize": pageSize,
        "records": records,
    }


@router.get("/documents/{doc_id}/chunks")
def document_chunks(doc_id: int):
    _require_db()
    doc = db.get_document(doc_id)
    if not doc:
        raise HTTPException(status_code=404, detail="文档不存在")
    return {"document": doc, "chunks": db.get_document_chunks(doc_id)}


@router.delete("/documents/{doc_id}")
def delete_document(doc_id: int):
    _require_db()
    if not db.get_document(doc_id):
        raise HTTPException(status_code=404, detail="文档不存在")
    file_path = db.get_file_path(doc_id)
    deleted = db.delete_document(doc_id)
    vector_store.invalidate()
    # 删库成功后尽力清理原始文件，文件已不存在时只记日志
    if deleted and file_path:
        try:
            os.remove(file_path)
        except OSError as exc:
            logger.warning("原始文件删除失败（不影响文档删除）: %s", exc)
    return {"deleted": deleted, "id": doc_id}


@router.get("/search")
def search(q: str = Query(..., min_length=1), topK: int = Query(4, ge=1, le=20)) -> Dict[str, Any]:
    _require_db()
    hits = vector_store.search(q, top_k=topK)
    engine = "bge"
    if not hits:
        hits = vector_store.keyword_hits(q, top_k=topK)
        engine = "keyword"
    return {"engine": engine if hits else "none", "hits": hits or []}
