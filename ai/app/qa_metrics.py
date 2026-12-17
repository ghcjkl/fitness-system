# -*- coding: utf-8 -*-
"""问答验收统计：进程内累计，GET /metrics/qa 查询，重启清零。"""
import threading
from typing import Dict

_LOCK = threading.Lock()
_COUNTERS: Dict[str, int] = {
    "answers": 0,
    "no_evidence": 0,
    "llm_ok": 0,
    "repaired": 0,
    "retried": 0,
    "retry_ok": 0,
    "guard_rejected": 0,
    "template_fallback": 0,
}


def record(event: str, count: int = 1) -> None:
    with _LOCK:
        _COUNTERS[event] = _COUNTERS.get(event, 0) + count


def snapshot() -> Dict[str, int]:
    with _LOCK:
        return dict(_COUNTERS)


def reset() -> None:
    with _LOCK:
        for key in _COUNTERS:
            _COUNTERS[key] = 0
