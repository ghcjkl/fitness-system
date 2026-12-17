# -*- coding: utf-8 -*-
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from app import qa_metrics  # noqa: E402


class TestQaMetrics(unittest.TestCase):
    def setUp(self):
        qa_metrics.reset()

    def tearDown(self):
        qa_metrics.reset()

    def test_record_and_snapshot(self):
        qa_metrics.record("answers")
        qa_metrics.record("retried", 2)
        snapshot = qa_metrics.snapshot()
        self.assertEqual(snapshot["answers"], 1)
        self.assertEqual(snapshot["retried"], 2)
        self.assertEqual(snapshot["guard_rejected"], 0)

    def test_snapshot_is_copy(self):
        snapshot = qa_metrics.snapshot()
        snapshot["answers"] = 99
        self.assertEqual(qa_metrics.snapshot()["answers"], 0)

    def test_reset(self):
        qa_metrics.record("template_fallback")
        qa_metrics.reset()
        self.assertEqual(qa_metrics.snapshot()["template_fallback"], 0)


if __name__ == "__main__":
    unittest.main(verbosity=2)
