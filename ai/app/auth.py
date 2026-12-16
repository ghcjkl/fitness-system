# -*- coding: utf-8 -*-
"""接口令牌校验：RAG_API_TOKEN 为空时不校验，便于本机联调。

独立成模块，避免 main.py 与 knowledge_api.py 互相导入；
令牌在请求时才读取环境变量，确保 .env 已由 llm 模块加载完成。
"""
import os
from typing import Optional

from fastapi import Header, HTTPException


def check_rag_token(x_rag_token: Optional[str] = Header(default=None, alias="X-RAG-Token")) -> None:
    expected = (os.getenv("RAG_API_TOKEN") or "").strip()
    if expected and x_rag_token != expected:
        raise HTTPException(status_code=401, detail="RAG 接口令牌无效")
