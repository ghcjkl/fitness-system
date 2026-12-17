# -*- coding: utf-8 -*-
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from app import retrieval_params as rp  # noqa: E402
from app import vector_store as vs  # noqa: E402


class TestKeywordScore(unittest.TestCase):
    def test_single_common_gram_rejected(self):
        self.assertEqual(vs.keyword_score({"怎么", "饮食"}, "怎么吃", "标题", "饮食建议"), 0.0)

    def test_two_grams_pass(self):
        score = vs.keyword_score({"饮食", "建议"}, "怎么吃", "标题", "饮食建议")
        self.assertAlmostEqual(score, 2 * rp.KEYWORD_GRAM_WEIGHT)

    def test_title_match_passes_with_one_gram(self):
        score = vs.keyword_score({"饮食"}, "减脂饮食原则", "减脂饮食原则", "饮食建议")
        self.assertAlmostEqual(score, rp.KEYWORD_GRAM_WEIGHT + rp.KEYWORD_TITLE_BONUS)

    def test_duplicate_grams_counted_once(self):
        score = vs.keyword_score({"饮食", "饮食"}, "怎么吃", "标题", "饮食建议")
        self.assertEqual(score, 0.0)


if __name__ == "__main__":
    unittest.main(verbosity=2)
