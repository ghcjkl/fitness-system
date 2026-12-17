# -*- coding: utf-8 -*-
"""在线检索评测：内置用例必跑，用户文档用例按库中是否存在跳过，结果追加历史。"""
import json
import os
import sys
from datetime import datetime

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, ROOT)
sys.path.insert(0, os.path.join(ROOT, "tests"))

from app import db, rag  # noqa: E402
from retrieval_cases import CASES, EXTRA_CASES, HIT_RATE_MIN, covered, matches  # noqa: E402

HISTORY_FILE = os.path.join(ROOT, "tests", "retrieval_history.jsonl")


def run_case(case) -> dict:
    docs, retrieval = rag._retrieve_docs(case["query"], {}, k=4)
    return {
        "query": case["query"],
        "ok": matches(case, docs),
        "mode": retrieval,
        "docs": [doc.get("id") for doc in docs],
    }


def library_titles():
    """读取库内全部文档标题；数据库不可用时返回空列表，用户文档用例全部跳过。"""
    try:
        _, docs = db.list_documents(1, 200)
        return [doc.get("title") or "" for doc in docs]
    except Exception as e:  # noqa: BLE001
        print("读取知识库文档失败，跳过用户文档用例：%s" % e)
        return []


def main() -> int:
    titles = library_titles()

    results = [run_case(case) for case in CASES]
    skipped = []
    for case in EXTRA_CASES:
        if not covered(case, titles):
            skipped.append(case["query"])
            continue
        results.append(run_case(case))

    for r in results:
        print("%s [%s] %s -> %s"
              % ("PASS" if r["ok"] else "FAIL", r["mode"], r["query"], r["docs"]))
    for query in skipped:
        print("SKIP %s（库中缺少对应文档）" % query)

    hits = sum(1 for r in results if r["ok"])
    total = len(results)
    rate = hits / total if total else 0.0
    print("Top-4 命中率 %.1f%%（%d/%d），阈值 %.0f%%"
          % (rate * 100, hits, total, HIT_RATE_MIN * 100))

    record = {
        "time": datetime.now().isoformat(timespec="seconds"),
        "cases": total,
        "hits": hits,
        "hit_rate": round(rate, 4),
        "threshold": HIT_RATE_MIN,
        "skipped": skipped,
        "modes": {mode: sum(1 for r in results if r["mode"] == mode)
                  for mode in sorted({r["mode"] for r in results})},
    }
    with open(HISTORY_FILE, "a", encoding="utf-8") as f:
        f.write(json.dumps(record, ensure_ascii=False) + "\n")
    print("已追加评测历史：%s" % HISTORY_FILE)
    return 0 if rate >= HIT_RATE_MIN else 1


if __name__ == "__main__":
    sys.exit(main())
