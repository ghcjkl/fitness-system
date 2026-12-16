# -*- coding: utf-8 -*-
"""FitnessAI RAG 服务。

对外接口（与 Java 后端 AiHttpUtil 保持一致）：
- GET  /health                          健康检查（含 MySQL、向量模型、rerank 状态）
- POST /rag/chat                        健康问答   body: {question, health}
- POST /rag/retrieve                    只检索不生成，供 Dify 前置检索
- POST /rag/plan/diet                   饮食方案
- POST /rag/plan/sport                  运动方案
- POST /knowledge/upload                上传知识文档，解析切块并写入 MySQL
- GET  /knowledge/documents             分页查询知识文档
- GET  /knowledge/documents/{id}/chunks 查看文档切块
- DELETE /knowledge/documents/{id}      删除文档及其切块
"""
import logging
import os
import sys

# 兼容直接运行本文件（python app/main.py）：补齐包上下文，使相对导入生效
if __name__ == "__main__" and not __package__:
    sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
    __package__ = "app"

from typing import Any, Dict, Optional

import uvicorn
from fastapi import FastAPI, File, Form, HTTPException, UploadFile
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel

from . import db, knowledge_store, llm, reranker, vector_store
from .rag import answer_question, build_diet_plan, build_sport_plan, retrieve_context

logger = logging.getLogger("fitness_ai.main")

app = FastAPI(
    title="FitnessAI RAG Service",
    version="0.4.0",
    description="MySQL 知识库 + 向量检索 + rerank 精排 + 在线大模型问答与方案生成",
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["*"],
    allow_headers=["*"],
)


class ChatRequest(BaseModel):
    question: str
    health: Optional[Dict[str, Any]] = None


class PlanRequest(BaseModel):
    health: Dict[str, Any]
    planType: Optional[str] = None
    remark: Optional[str] = ""


class RetrieveRequest(BaseModel):
    question: str


@app.on_event("startup")
def startup() -> None:
    try:
        db.ensure_schema()
    except Exception as exc:  # noqa: BLE001 MySQL 未启动时不阻断服务
        logger.warning("MySQL 初始化失败，知识库接口暂不可用: %s", exc)


@app.get("/health")
def health() -> Dict[str, Any]:
    return {
        "status": "ok",
        "service": "fitness-ai",
        "version": "0.4.0",
        "llm_configured": llm.is_configured(),
        "llm_model": llm.model_name(),
        "vector": vector_store.status(),
        "rerank": reranker.status(),
        "knowledge": knowledge_store.status(),
    }


@app.post("/rag/chat")
def rag_chat(req: ChatRequest) -> Dict[str, Any]:
    return answer_question(req.question, req.health or {})


@app.post("/rag/retrieve")
def rag_retrieve(req: RetrieveRequest) -> Dict[str, Any]:
    return retrieve_context(req.question)


@app.post("/rag/plan/diet")
def rag_plan_diet(req: PlanRequest) -> Dict[str, Any]:
    return build_diet_plan(req.health or {}, req.remark or "")


@app.post("/rag/plan/sport")
def rag_plan_sport(req: PlanRequest) -> Dict[str, Any]:
    return build_sport_plan(req.health or {}, req.remark or "")


@app.post("/knowledge/upload")
async def knowledge_upload(file: UploadFile = File(...), title: Optional[str] = Form(None)) -> Dict[str, Any]:
    raw = await file.read()
    try:
        return knowledge_store.upload_document(file.filename or "未命名.txt", raw, title)
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc))
    except Exception as exc:  # noqa: BLE001 统一返回可读错误
        logger.exception("知识文档上传失败")
        raise HTTPException(status_code=500, detail="知识文档上传失败: %s" % exc)


@app.get("/knowledge/documents")
def knowledge_documents(pageNum: int = 1, pageSize: int = 10, keyword: Optional[str] = None) -> Dict[str, Any]:
    try:
        return knowledge_store.list_documents(pageNum, pageSize, keyword)
    except Exception as exc:  # noqa: BLE001
        raise HTTPException(status_code=500, detail="查询知识库失败: %s" % exc)


@app.get("/knowledge/documents/{document_id}/chunks")
def knowledge_chunks(document_id: int) -> Dict[str, Any]:
    try:
        return knowledge_store.get_chunks(document_id)
    except ValueError as exc:
        raise HTTPException(status_code=404, detail=str(exc))
    except Exception as exc:  # noqa: BLE001
        raise HTTPException(status_code=500, detail="查询切块失败: %s" % exc)


@app.delete("/knowledge/documents/{document_id}")
def knowledge_delete(document_id: int) -> Dict[str, Any]:
    try:
        return knowledge_store.delete_document(document_id)
    except ValueError as exc:
        raise HTTPException(status_code=404, detail=str(exc))
    except Exception as exc:  # noqa: BLE001
        raise HTTPException(status_code=500, detail="删除文档失败: %s" % exc)


if __name__ == "__main__":
    uvicorn.run(app, host="127.0.0.1", port=8000, reload=False)
