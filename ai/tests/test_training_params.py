# -*- coding: utf-8 -*-
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from app import training_params as tp  # noqa: E402


class TestParameterGovernance(unittest.TestCase):
    def test_every_parameter_has_source(self):
        self.assertTrue(tp.PARAMETERS)
        for param in tp.PARAMETERS:
            with self.subTest(param=param.name):
                self.assertTrue(param.source.strip(), "%s 缺少出处" % param.name)
                self.assertIn(param.evidence, ("literature", "guideline", "project"),
                              "%s 证据等级非法" % param.name)

    def test_met_values_in_reasonable_range(self):
        for name, met in tp.MET_VALUES.items():
            with self.subTest(activity=name):
                self.assertGreaterEqual(met, 2.0)
                self.assertLessEqual(met, 9.0)

    def test_hr_constants(self):
        self.assertEqual(tp.MAX_HR_BASE, 220)
        self.assertEqual(tp.HR_ZONE, (0.60, 0.75))
        self.assertLess(tp.HR_ZONE[0], tp.HR_ZONE[1])


class TestEstimateKcal(unittest.TestCase):
    def test_known_value(self):
        # 5 MET × 3.5 × 60kg ÷ 200 × 60min = 315 kcal
        self.assertEqual(tp.estimate_kcal(5.0, 60, 60), 315)

    def test_rest_day_is_zero(self):
        self.assertEqual(tp.estimate_kcal(8.0, 60, 0), 0)

    def test_invalid_met_is_zero(self):
        self.assertEqual(tp.estimate_kcal(0, 60, 30), 0)


if __name__ == "__main__":
    unittest.main(verbosity=2)
