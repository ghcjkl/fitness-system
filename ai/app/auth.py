# -*- coding: utf-8 -*-
"""校验 Java、Dify 等服务调用方使用的共享令牌。"""
import os
from secrets import compare_digest
from typing import Optional

from fastapi import Header, HTTPException


def check_rag_token(x_rag_token: Optional[str] = Header(default=None, alias="X-RAG-Token")) -> None:
    expected = (os.getenv("RAG_API_TOKEN") or "").strip()
    if not expected:
        raise HTTPException(status_code=503, detail="RAG 服务令牌未配置")
    if not x_rag_token or not compare_digest(x_rag_token.encode(), expected.encode()):
        raise HTTPException(status_code=401, detail="RAG 接口令牌无效")
