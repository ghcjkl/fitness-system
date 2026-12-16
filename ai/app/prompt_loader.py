# -*- coding: utf-8 -*-
"""Prompt 模板加载。

模板统一放在 app/prompts/*.txt，业务代码只负责填充变量，
改文案不用动 Python 代码；模板不缓存，改完直接生效。
"""
import os

PROMPT_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "prompts")


def load(name: str) -> str:
    """读取模板文件，name 不带 .txt 后缀。"""
    path = os.path.join(PROMPT_DIR, name + ".txt")
    with open(path, "r", encoding="utf-8") as fp:
        return fp.read().strip()


def render(name: str, **kwargs) -> str:
    """读取模板并替换 {变量}；用 replace 而不是 format，避免正文里的花括号冲突。"""
    text = load(name)
    for key, value in kwargs.items():
        text = text.replace("{" + key + "}", "" if value is None else str(value))
    return text
