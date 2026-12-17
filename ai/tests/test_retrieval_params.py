# -*- coding: utf-8 -*-
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from app import retrieval_params as rp  # noqa: E402


class TestParameterGovernance(unittest.TestCase):
    def test_every_parameter_has_source(self):
        self.assertTrue(rp.PARAMETERS)
        for param in rp.PARAMETERS:
            with self.subTest(param=param.name):
                self.assertTrue(param.source.strip(), "%s 缺少出处" % param.name)
                self.assertIn(param.evidence, ("literature", "guideline", "project"),
                              "%s 证据等级非法" % param.name)

    def test_values_locked(self):
        self.assertEqual(rp.TITLE_MATCH_BONUS, 4.0)
        self.assertEqual(rp.TAG_MATCH_BONUS, 3.0)
        self.assertEqual(rp.BIGRAM_WEIGHT, 0.4)
        self.assertEqual(rp.KEYWORD_GRAM_WEIGHT, 0.5)
        self.assertEqual(rp.KEYWORD_TITLE_BONUS, 3.0)
        self.assertEqual(rp.KEYWORD_MIN_GRAMS, 2)
        self.assertEqual(rp.DEFAULT_MIN_SCORE, 0.30)

    def test_weight_ordering(self):
        self.assertGreater(rp.TITLE_MATCH_BONUS, rp.TAG_MATCH_BONUS)
        self.assertGreater(rp.TAG_MATCH_BONUS, rp.BIGRAM_WEIGHT)
        self.assertGreater(rp.KEYWORD_TITLE_BONUS, rp.KEYWORD_GRAM_WEIGHT)
        self.assertTrue(0 < rp.DEFAULT_MIN_SCORE < 1)


if __name__ == "__main__":
    unittest.main(verbosity=2)
