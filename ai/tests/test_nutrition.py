# -*- coding: utf-8 -*-
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from app import nutrition  # noqa: E402


class TestParameterGovernance(unittest.TestCase):
    def test_every_parameter_has_source(self):
        for param in nutrition.PARAMETERS:
            with self.subTest(param=param.name):
                self.assertTrue(param.source.strip(), "%s 缺少出处" % param.name)
                self.assertIn(param.evidence, ("literature", "guideline", "project"),
                              "%s 证据等级非法" % param.name)

    def test_heuristic_coefficients_are_marked(self):
        heuristic = {"GOAL_CALORIE_RATIO", "MEAL_SPLIT", "REF_BMI_CAP"}
        marked = {p.name for p in nutrition.PARAMETERS if p.evidence == "project"}
        self.assertTrue(heuristic.issubset(marked))

    def test_meal_split_sums_to_100(self):
        self.assertEqual(sum(pct for _, pct in nutrition.MEAL_SPLIT), 100)


class TestMealTargets(unittest.TestCase):
    def test_sum_equals_calories(self):
        for kcal in (1200, 1500, 1800, 2001, 2500, 3300):
            with self.subTest(kcal=kcal):
                meals = nutrition.meal_targets(kcal)
                self.assertEqual(sum(v for _, _, v in meals), kcal)

    def test_pct_preserved(self):
        meals = nutrition.meal_targets(1800)
        self.assertEqual([pct for _, pct, _ in meals], [25, 35, 30, 10])


class TestCalculateTargets(unittest.TestCase):
    def test_complete_profile(self):
        t = nutrition.calculate_targets({
            "gender": "男", "age": 30, "height": 175, "weight": 70, "target": "减脂"
        })
        # Mifflin: 10*70+6.25*175-5*30+5 = 1648.75；×1.375 = 2267.03；×0.82 ≈ 1859 → 1860
        self.assertEqual(t["calories"], 1860)
        self.assertEqual(t["protein"], 126)
        self.assertEqual(t["bmi"], 22.9)
        self.assertEqual(sum(v for _, _, v in t["meals"]), t["calories"])

    def test_min_calorie_floor_for_woman(self):
        t = nutrition.calculate_targets({
            "gender": "女", "age": 25, "height": 160, "weight": 45, "target": "减脂"
        })
        self.assertGreaterEqual(t["calories"], nutrition.MIN_CALORIES_FEMALE)
        bmr = 10 * 45 + 6.25 * 160 - 5 * 25 - 161
        self.assertEqual(t["calories"], int(round(bmr * 1.375 / 10) * 10))

    def test_male_min_floor(self):
        t = nutrition.calculate_targets({
            "gender": "男", "age": 20, "height": 150, "weight": 40, "target": "减脂"
        })
        self.assertGreaterEqual(t["calories"], nutrition.MIN_CALORIES_MALE)

    def test_missing_height_weight_uses_fallback(self):
        t = nutrition.calculate_targets({"age": 30, "target": "养生"})
        self.assertIsNone(t["bmi"])
        self.assertGreaterEqual(t["calories"], 1000)

    def test_obese_reference_weight_capped(self):
        t = nutrition.calculate_targets({
            "gender": "男", "age": 40, "height": 170, "weight": 120, "target": "增肌"
        })
        expected_protein = min(int(round(72.25 * 2.0)), int(t["calories"] * 0.4 / 4))
        self.assertEqual(t["protein"], max(60, expected_protein))

    def test_goal_alias_and_default(self):
        self.assertEqual(nutrition._goal({"target": "我要减重10斤"}), "减脂")
        self.assertEqual(nutrition._goal({"target": "随便练练"}), "塑形")

    def test_no_negative_macros(self):
        for profile in (
            {}, {"weight": 30}, {"gender": "女", "age": 18, "height": 140, "weight": 35, "target": "减脂"},
            {"gender": "男", "age": 70, "height": 200, "weight": 150, "target": "增肌"},
        ):
            with self.subTest(profile=profile):
                t = nutrition.calculate_targets(profile)
                for key in ("calories", "protein", "fat", "carbs"):
                    self.assertGreaterEqual(t[key], 0, "%s 出现负值" % key)


if __name__ == "__main__":
    unittest.main(verbosity=2)
