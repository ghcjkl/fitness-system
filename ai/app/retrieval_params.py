# -*- coding: utf-8 -*-
"""检索打分参数：经验权重集中管理，由 tests/test_retrieval_params.py 锁值。"""
from dataclasses import dataclass
from typing import Tuple


@dataclass(frozen=True)
class Parameter:
    name: str
    value: float
    source: str
    evidence: str  # literature / guideline / project


TITLE_MATCH_BONUS = 4.0
TAG_MATCH_BONUS = 3.0
BIGRAM_WEIGHT = 0.4
KEYWORD_GRAM_WEIGHT = 0.5
KEYWORD_TITLE_BONUS = 3.0
KEYWORD_MIN_GRAMS = 2
DEFAULT_MIN_SCORE = 0.30

PARAMETERS: Tuple[Parameter, ...] = (
    Parameter("TITLE_MATCH_BONUS", TITLE_MATCH_BONUS, "标题整串命中查询，权重最高", "project"),
    Parameter("TAG_MATCH_BONUS", TAG_MATCH_BONUS, "标签命中，弱于标题整串命中", "project"),
    Parameter("BIGRAM_WEIGHT", BIGRAM_WEIGHT, "标题二元组覆盖，用于兜底细粒度匹配", "project"),
    Parameter("KEYWORD_GRAM_WEIGHT", KEYWORD_GRAM_WEIGHT, "切块关键词兜底：每个查询二元组的分值", "project"),
    Parameter("KEYWORD_TITLE_BONUS", KEYWORD_TITLE_BONUS, "切块标题命中查询的额外加分", "project"),
    Parameter("KEYWORD_MIN_GRAMS", KEYWORD_MIN_GRAMS, "关键词兜底至少命中的查询二元组数", "project"),
    Parameter("DEFAULT_MIN_SCORE", DEFAULT_MIN_SCORE, "bge 余弦相似度经验下限", "project"),
)
