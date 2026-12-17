# -*- coding: utf-8 -*-
import os
import sys
import unittest

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, ROOT)
sys.path.insert(0, os.path.join(ROOT, "tests"))

from app import rag  # noqa: E402
from retrieval_cases import CASES, HIT_RATE_MIN, matches  # noqa: E402


class TestKeywordRetrievalEval(unittest.TestCase):
    def test_hit_rate_meets_baseline(self):
        hits = 0
        misses = []
        for case in CASES:
            docs = rag.retrieve(case["query"], k=4)
            if matches(case, docs):
                hits += 1
            else:
                misses.append((case["query"], [doc["id"] for doc in docs], case["ids"]))
        rate = hits / len(CASES)
        self.assertGreaterEqual(
            rate, HIT_RATE_MIN,
            "Top-4 命中率 %.0f%%，未命中：%s" % (rate * 100, misses))

    def test_unknown_question_returns_nothing(self):
        self.assertEqual(rag.retrieve("今天天气怎么样", k=4), [])


if __name__ == "__main__":
    unittest.main(verbosity=2)
