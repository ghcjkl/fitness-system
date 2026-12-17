# -*- coding: utf-8 -*-
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from app import qa_guard  # noqa: E402


class TestCitation(unittest.TestCase):
    def test_answer_with_id_passes(self):
        result = qa_guard.check_answer("早餐建议燕麦 50g [kb-001]。", ["kb-001"])
        self.assertTrue(result["ok"], result["reasons"])

    def test_title_after_id_passes(self):
        result = qa_guard.check_answer("建议燕麦 50g [kb-001 减脂饮食原则]。", ["kb-001"])
        self.assertTrue(result["ok"], result["reasons"])

    def test_numeric_reference_in_range_passes(self):
        result = qa_guard.check_answer("建议燕麦 50g [2]。", ["kb-001", "kb-008"])
        self.assertTrue(result["ok"], result["reasons"])

    def test_full_width_bracket_supported(self):
        result = qa_guard.check_answer("建议燕麦 50g 【kb-001】。", ["kb-001"])
        self.assertTrue(result["ok"], result["reasons"])

    def test_missing_citation_rejected(self):
        result = qa_guard.check_answer("每天少吃一点。", ["kb-001"])
        self.assertFalse(result["ok"])
        self.assertIn("引用", "".join(result["reasons"]))

    def test_unknown_citation_rejected(self):
        result = qa_guard.check_answer("建议燕麦 50g [kb-999]。", ["kb-001"])
        self.assertFalse(result["ok"])
        self.assertIn("kb-999", "".join(result["reasons"]))

    def test_numeric_reference_out_of_range_rejected(self):
        result = qa_guard.check_answer("建议燕麦 50g [3]。", ["kb-001", "kb-008"])
        self.assertFalse(result["ok"])

    def test_refusal_without_citation_passes(self):
        result = qa_guard.check_answer("知识库暂无相关内容，建议咨询医生。", ["kb-001"])
        self.assertTrue(result["ok"], result["reasons"])

    def test_plain_bracket_word_is_not_citation(self):
        result = qa_guard.check_answer("注意 [饮水] 要充足。", ["kb-001"])
        self.assertFalse(result["ok"])


class TestLength(unittest.TestCase):
    def test_long_answer_truncated_at_sentence(self):
        text = "第一句建议。[kb-001]" + "补充说明。" * 200
        result = qa_guard.check_answer(text, ["kb-001"], max_chars=60)
        self.assertTrue(result["ok"], result["reasons"])
        self.assertTrue(result["repaired"])
        self.assertLessEqual(len(result["text"]), 60)
        self.assertTrue(result["text"].endswith("。"))

    def test_short_answer_untouched(self):
        result = qa_guard.check_answer("建议燕麦 50g。[kb-001]", ["kb-001"])
        self.assertEqual(result["repaired"], [])


class TestMedicalBoundary(unittest.TestCase):
    def test_diagnosis_phrase_rejected(self):
        result = qa_guard.check_answer("你这个情况诊断为贫血。[kb-001]", ["kb-001"])
        self.assertFalse(result["ok"])
        self.assertIn("诊断", "".join(result["reasons"]))

    def test_negated_advice_allowed(self):
        result = qa_guard.check_answer("不建议服用来路不明的补剂。[kb-001]", ["kb-001"])
        self.assertTrue(result["ok"], result["reasons"])

    def test_medication_advice_rejected(self):
        result = qa_guard.check_answer("推荐用药两周。[kb-001]", ["kb-001"])
        self.assertFalse(result["ok"])
        self.assertIn("用药", "".join(result["reasons"]))


class TestEmpty(unittest.TestCase):
    def test_empty_rejected(self):
        result = qa_guard.check_answer("   ", ["kb-001"])
        self.assertFalse(result["ok"])
        self.assertEqual(result["text"], "")


if __name__ == "__main__":
    unittest.main(verbosity=2)
