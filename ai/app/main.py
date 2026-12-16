# -*- coding: utf-8 -*-
"""FitnessAI RAG 服务。

对外接口（与 Java 后端 AiHttpUtil 保持一致）：
- GET  /health            健康检查（含向量索引与大模型配置状态）
- POST /rag/chat          健康问答   body: {question, health}
- POST /rag/plan/diet     饮食方案   body: {health, remark}
- POST /rag/plan/sport    运动方案   body: {health, remark}
返回统一包含 answer(string)、sources(list) 与方案结构 plan(dict)，Java 侧按需读取。
"""
import json
import os
import sys

# 兼容直接运行本文件（python app/main.py）：补齐包上下文，使相对导入生效
if __name__ == "__main__" and not __package__:
    sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
    __package__ = "app"

from typing import Any, Dict, List, Optional
from contextlib import asynccontextmanager

import uvicorn
from fastapi import Depends, FastAPI, File, Form, HTTPException, UploadFile
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel

from . import db, knowledge_api, llm, ocr, reranker, vector_store
from .auth import check_rag_token
from .rag import answer_question, build_diet_plan, build_sport_plan, retrieve_context


@asynccontextmanager
async def lifespan(_app: FastAPI):
    """建表并在空库时迁移内置知识，失败不影响问答主流程。"""
    if db.init_schema():
        try:
            db.seed_if_empty()
        except Exception as exc:  # noqa: BLE001 迁移失败仍可启动
            print("内置知识迁移失败:", exc)
    yield


app = FastAPI(title="FitnessAI RAG Service", version="0.4.0", description="本地健康知识库向量检索 + 在线大模型问答与方案生成", lifespan=lifespan)

app.include_router(knowledge_api.router)


def _cors_origins() -> List[str]:
    """跨域白名单：默认只放行本地 Vite，部署时用 RAG_CORS_ORIGINS 覆盖。"""
    raw = os.getenv("RAG_CORS_ORIGINS") or "http://localhost:5173,http://127.0.0.1:5173"
    return [item.strip() for item in raw.split(",") if item.strip()]


app.add_middleware(
    CORSMiddleware,
    allow_origins=_cors_origins(),
    allow_methods=["*"],
    allow_headers=["*"],
)


class ChatRequest(BaseModel):
    question: str
    health: Optional[Dict[str, Any]] = None
    # 多轮记忆：Java 侧传入当前会话最近几轮问答 [{role, content}]
    history: Optional[List[Dict[str, Any]]] = None


class PlanRequest(BaseModel):
    health: Dict[str, Any]
    remark: Optional[str] = ""


class RetrieveRequest(BaseModel):
    question: str
    # Dify 的变量可能是 JSON 字符串，这里同时兼容对象和字符串
    health: Optional[Any] = None


def _normalize_health(value: Any) -> Dict[str, Any]:
    if isinstance(value, str):
        try:
            value = json.loads(value)
        except ValueError:
            return {}
    return value if isinstance(value, dict) else {}


# 上传大小上限：Java 侧已有 10MB 限制，这里防止绕过 Java 直连时打爆内存
MAX_OCR_BYTES = 10 * 1024 * 1024


def _knowledge_status() -> Dict[str, Any]:
    """知识库统计，MySQL 不可用时只报错不阻断健康检查。"""
    try:
        return {"documents": db.count_documents(), "chunks": db.count_chunks()}
    except Exception as exc:  # noqa: BLE001
        return {"documents": 0, "chunks": 0, "error": str(exc)}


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
        "ocr": ocr.status(),
        "knowledge": _knowledge_status(),
    }


@app.post("/rag/chat")
def rag_chat(req: ChatRequest, _: None = Depends(check_rag_token)) -> Dict[str, Any]:
    return answer_question(req.question, req.health or {}, req.history)


@app.post("/rag/retrieve")
def rag_retrieve(req: RetrieveRequest, _: None = Depends(check_rag_token)) -> Dict[str, Any]:
    """只检索不生成，供 Dify 工作流的 HTTP 节点调用。"""
    return retrieve_context(req.question, _normalize_health(req.health))


@app.post("/rag/retrieve/form")
def rag_retrieve_form(question: str = Form(...), _: None = Depends(check_rag_token)) -> Dict[str, Any]:
    """form-data 版本，方便 Dify 直接选择变量，避免手动拼 JSON。"""
    return retrieve_context(question, {})


@app.post("/rag/retrieve/query")
def rag_retrieve_query(question: str, _: None = Depends(check_rag_token)) -> Dict[str, Any]:
    """查询参数版本，供 HTTP 节点把变量放在 URL 参数里。"""
    return retrieve_context(question, {})


@app.post("/rag/plan/diet")
def rag_plan_diet(req: PlanRequest, _: None = Depends(check_rag_token)) -> Dict[str, Any]:
    return build_diet_plan(req.health or {}, req.remark or "")


@app.post("/rag/plan/sport")
def rag_plan_sport(req: PlanRequest, _: None = Depends(check_rag_token)) -> Dict[str, Any]:
    return build_sport_plan(req.health or {}, req.remark or "")


@app.post("/ocr/recognize")
async def ocr_recognize(file: UploadFile = File(...),
                        _: None = Depends(check_rag_token)) -> Dict[str, Any]:
    """体检报告图片识别，供 Java 端 ReportServiceImpl 调用。"""
    raw = await file.read()
    if len(raw) > MAX_OCR_BYTES:
        raise HTTPException(status_code=413, detail="图片不能超过 10MB")
    try:
        return ocr.recognize(raw, file.filename or "report.png")
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc))
    except RuntimeError as exc:
        raise HTTPException(status_code=503, detail=str(exc))
    except Exception as exc:  # noqa: BLE001 统一返回可读错误
        raise HTTPException(status_code=500, detail="OCR 识别失败: %s" % exc)


if __name__ == "__main__":
    uvicorn.run(app, host="127.0.0.1", port=8000, reload=False)
