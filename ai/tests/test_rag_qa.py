# -*- coding: utf-8 -*-
import os
import sys
import unittest
from unittest.mock import patch

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from app import qa_metrics, rag, training_params  # noqa: E402

DOC = {"id": "kb-001", "title": "减脂饮食原则", "content": "控制热量缺口，少油炸"}


class TestAnswerQuestionGuard(unittest.TestCase):
    def setUp(self):
        qa_metrics.reset()

    def _run(self, answers, configured=True, **kwargs):
        with patch.object(rag, "_retrieve_docs", return_value=([DOC], "bge")), \
                patch.object(rag.llm, "is_configured", return_value=configured), \
                patch.object(rag.llm, "chat", side_effect=answers) as chat:
            result = rag.answer_question("减脂怎么吃", {}, **kwargs)
        return result, chat

    def test_valid_answer_passes(self):
        result, chat = self._run(["少吃油炸，控制热量 [kb-001]。"])
        self.assertEqual(result["engine"], "llm-rag-v1")
        self.assertTrue(result["quality"]["ok"])
        self.assertFalse(result["quality"]["retried"])
        self.assertEqual(chat.call_count, 1)
        snapshot = qa_metrics.snapshot()
        self.assertEqual(snapshot["llm_ok"], 1)
        self.assertEqual(snapshot["retried"], 0)

    def test_missing_citation_retries_then_passes(self):
        result, chat = self._run(["少吃油炸。", "少吃油炸 [kb-001]。"])
        self.assertEqual(result["engine"], "llm-rag-v1")
        self.assertTrue(result["quality"]["ok"])
        self.assertTrue(result["quality"]["retried"])
        self.assertEqual(chat.call_count, 2)
        snapshot = qa_metrics.snapshot()
        self.assertEqual(snapshot["retried"], 1)
        self.assertEqual(snapshot["retry_ok"], 1)
        self.assertEqual(snapshot["guard_rejected"], 0)

    def test_two_failures_fall_back_to_template(self):
        result, chat = self._run(["少吃油炸。", "还是少吃油炸。"])
        self.assertEqual(result["engine"], "template-rag-v1")
        self.assertFalse(result["quality"]["ok"])
        self.assertEqual(result["quality"]["fallback"], "template")
        self.assertTrue(result["answer"])
        self.assertEqual(chat.call_count, 2)
        snapshot = qa_metrics.snapshot()
        self.assertEqual(snapshot["guard_rejected"], 1)
        self.assertEqual(snapshot["template_fallback"], 1)

    def test_llm_not_configured_marks_template(self):
        result, chat = self._run([], configured=False)
        self.assertEqual(result["engine"], "template-rag-v1")
        self.assertEqual(result["quality"]["reasons"], ["大模型未配置"])
        self.assertEqual(chat.call_count, 0)
        self.assertEqual(qa_metrics.snapshot()["template_fallback"], 1)

    def test_no_docs_returns_no_evidence(self):
        with patch.object(rag, "_retrieve_docs", return_value=([], "none")), \
                patch.object(rag.llm, "is_configured", return_value=True), \
                patch.object(rag.llm, "chat") as chat:
            result = rag.answer_question("今天天气怎么样", {})
        self.assertEqual(result["engine"], "no-evidence")
        self.assertEqual(result["sources"], [])
        self.assertEqual(result["quality"]["fallback"], "no-evidence")
        self.assertFalse(chat.called)
        self.assertEqual(qa_metrics.snapshot()["no_evidence"], 1)

    def test_report_medical_violation_returns_no_answer(self):
        with patch.object(rag, "_retrieve_docs", return_value=([DOC], "bge")), \
                patch.object(rag.llm, "is_configured", return_value=True), \
                patch.object(rag.llm, "chat", side_effect=["诊断为贫血。", "推荐用药治疗。"]):
            result = rag.answer_question("解读报告", {}, report_text="血红蛋白偏低")
        self.assertIsNone(result["answer"])
        self.assertEqual(result["engine"], "template-rag-v1")
        self.assertEqual(result["quality"]["fallback"], "template")


class TestTemplateSportUsesParams(unittest.TestCase):
    def test_kcal_uses_met_table(self):
        targets = {"goal": "减脂", "calories": 1800, "protein": 120, "fat": 60, "carbs": 200}
        struct = rag._template_sport({"weight": 60}, "", targets)
        self.assertEqual(len(struct["days"]), 7)
        monday = struct["days"][0]
        expected = training_params.estimate_kcal(training_params.MET_VALUES["有氧"], 60, 45)
        self.assertEqual(monday["kcal"], expected)
        self.assertTrue(all(day["kcal"] >= 0 for day in struct["days"]))


if __name__ == "__main__":
    unittest.main(verbosity=2)
