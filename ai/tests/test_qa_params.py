# -*- coding: utf-8 -*-
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from app import qa_params as qp  # noqa: E402


class TestParameterGovernance(unittest.TestCase):
    def test_every_parameter_has_source(self):
        self.assertTrue(qp.PARAMETERS)
        for param in qp.PARAMETERS:
            with self.subTest(param=param.name):
                self.assertTrue(param.source.strip(), "%s 缺少出处" % param.name)
                self.assertIn(param.evidence, ("literature", "guideline", "project"),
                              "%s 证据等级非法" % param.name)

    def test_values_locked(self):
        self.assertEqual(qp.MAX_ANSWER_CHARS, 700)
        self.assertEqual(qp.REPORT_ANSWER_CHARS, 900)

    def test_length_ratio_matches_prompt(self):
        self.assertEqual(qp.MAX_ANSWER_CHARS / 400, 1.75)
        self.assertEqual(qp.REPORT_ANSWER_CHARS / qp.MAX_ANSWER_CHARS, 900 / 700)


if __name__ == "__main__":
    unittest.main(verbosity=2)
