# -*- coding: utf-8 -*-
"""问答输出长度阈值：集中管理并由 tests/test_qa_params.py 锁值。"""
from dataclasses import dataclass
from typing import Tuple


@dataclass(frozen=True)
class Parameter:
    name: str
    value: float
    source: str
    evidence: str


MAX_ANSWER_CHARS = 700
REPORT_ANSWER_CHARS = 900

PARAMETERS: Tuple[Parameter, ...] = (
    Parameter("MAX_ANSWER_CHARS", MAX_ANSWER_CHARS,
              "提示词要求 400 字，预留引用标注与标点余量，取 1.75 倍", "project"),
    Parameter("REPORT_ANSWER_CHARS", REPORT_ANSWER_CHARS,
              "报告解读内容更长，取普通问答的约 1.3 倍", "project"),
)
