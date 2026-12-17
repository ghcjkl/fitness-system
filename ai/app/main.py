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

from typing import Any, Dict, List, Literal, Optional
from contextlib import asynccontextmanager

# Annotated 在 Python 3.9+ 才进入 typing，3.8 环境回退到 typing_extensions
try:
    from typing import Annotated
except ImportError:  # pragma: no cover - 兼容 Python 3.8
    from typing_extensions import Annotated

import uvicorn
from fastapi import Depends, FastAPI, File, HTTPException, UploadFile
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field, StringConstraints

from . import db, knowledge_api, llm, ocr, qa_metrics, reranker, vector_store
from .auth import check_rag_token
from .rag import (
    HISTORY_LIMIT, HISTORY_MAX_CHARS, answer_question, build_diet_plan, build_sport_plan, retrieve_context,
)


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


class HistoryMessage(BaseModel):
    role: Literal["user", "assistant"]
    content: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=HISTORY_MAX_CHARS)]


class ChatRequest(BaseModel):
    question: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=2000)]
    health: Optional[Dict[str, Any]] = None
    history: Optional[List[HistoryMessage]] = Field(default=None, max_length=HISTORY_LIMIT)


class PlanRequest(BaseModel):
    health: Dict[str, Any]
    remark: Optional[str] = ""


class ReportAnalysisRequest(BaseModel):
    reportText: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=65536)]
    health: Optional[Dict[str, Any]] = None


class RetrieveRequest(BaseModel):
    question: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=2000)]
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


@app.get("/health")
def health() -> Dict[str, Any]:
    vector = vector_store.status()
    knowledge = vector["database"]
    return {
        "status": "ok" if knowledge["available"] else "degraded",
        "service": "fitness-ai",
        "version": "0.4.0",
        "llm_configured": llm.is_configured(),
        "llm_model": llm.model_name(),
        "vector": vector,
        "rerank": reranker.status(),
        "ocr": ocr.status(),
        "knowledge": knowledge,
    }


@app.get("/metrics/qa")
def qa_metrics_view() -> Dict[str, int]:
    return qa_metrics.snapshot()


@app.post("/rag/chat")
def rag_chat(req: ChatRequest, _: None = Depends(check_rag_token)) -> Dict[str, Any]:
    history = [message.model_dump() for message in req.history or []]
    return answer_question(req.question, req.health or {}, history)


@app.post("/rag/report/analyze")
def analyze_report(req: ReportAnalysisRequest, _: None = Depends(check_rag_token)) -> Dict[str, Any]:
    question = "请解读体检报告，指出需要关注的指标，并结合健康档案给出生活建议。"
    result = answer_question(question, req.health or {}, report_text=req.reportText)
    if not result["answer"]:
        raise HTTPException(status_code=503, detail="报告解读暂不可用，请稍后重试")
    return result


@app.post("/rag/retrieve")
def rag_retrieve(req: RetrieveRequest, _: None = Depends(check_rag_token)) -> Dict[str, Any]:
    """只检索不生成，供 Dify 工作流的 HTTP 节点调用。"""
    return retrieve_context(req.question, _normalize_health(req.health))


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
    raw = await file.read(MAX_OCR_BYTES + 1)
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
