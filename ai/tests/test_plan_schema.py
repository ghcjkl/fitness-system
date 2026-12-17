# -*- coding: utf-8 -*-
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from app import plan_schema as ps  # noqa: E402


def sample_targets():
    return {
        "goal": "减脂", "calories": 1800, "protein": 120, "fat": 55, "carbs": 200,
        "bmi": 22.0,
        "meals": [("早餐", 25, 450), ("午餐", 35, 630), ("晚餐", 30, 540), ("加餐", 10, 180)],
    }


def sample_diet():
    return {
        "title": "减脂期饮食方案",
        "profile": "你的健康档案：30岁男",
        "targets": {"calories": 1800, "protein": 120, "fat": 55, "carbs": 200},
        "meals": [
            {"name": "早餐", "pct": 25, "kcal": 450, "items": ["燕麦50g", "水煮蛋2个"]},
            {"name": "午餐", "pct": 35, "kcal": 630, "items": ["糙米饭150g", "鸡胸肉150g"]},
            {"name": "晚餐", "pct": 30, "kcal": 540, "items": ["红薯150g", "清蒸鱼150g"]},
            {"name": "加餐", "pct": 10, "kcal": 180, "items": ["无糖酸奶150g"]},
        ],
        "tips": ["先吃蔬菜和蛋白质", "全天饮水1500ml"],
        "avoid": ["海鲜过敏，鱼虾蟹贝全部避开"],
    }


def sample_sport():
    days = []
    names = ("周一", "周二", "周三", "周四", "周五", "周六", "周日")
    for i, name in enumerate(names):
        days.append({"day": name, "text": "完全休息" if i == 6 else "有氧：快走",
                     "minutes": 0 if i == 6 else 45, "kcal": 0 if i == 6 else 300})
    return {
        "title": "减脂期运动方案",
        "profile": "你的健康档案：30岁男",
        "targets": {"calories": 1800, "protein": 120, "fat": 55, "carbs": 200},
        "days": days,
        "tips": ["训练前热身", "动作质量优先"],
        "caution": ["膝关节旧伤避开跳跃"],
    }


class TestDietValidation(unittest.TestCase):
    def test_valid_passes(self):
        ok, reason = ps.validate_diet(sample_diet(), sample_targets(), {})
        self.assertTrue(ok, reason)

    def test_wrong_calories_rejected(self):
        data = sample_diet()
        data["targets"]["calories"] = 2600
        ok, reason = ps.validate_diet(data, sample_targets(), {})
        self.assertFalse(ok)
        self.assertIn("热量", reason)

    def test_wrong_meal_name_rejected(self):
        data = sample_diet()
        data["meals"][1]["name"] = "中餐"
        ok, reason = ps.validate_diet(data, sample_targets(), {})
        self.assertFalse(ok)
        self.assertIn("名称", reason)

    def test_allergy_ingredient_rejected(self):
        data = sample_diet()
        data["meals"][0]["items"] = ["虾仁滑蛋100g"]
        ok, reason = ps.validate_diet(data, sample_targets(), {"allergy": "海鲜、虾过敏"})
        self.assertFalse(ok)
        self.assertIn("避开", reason)

    def test_meal_sum_rejected(self):
        data = sample_diet()
        data["meals"][3]["kcal"] = 20
        ok, reason = ps.validate_diet(data, sample_targets(), {})
        self.assertFalse(ok)


class TestSportValidation(unittest.TestCase):
    def test_valid_passes(self):
        ok, reason = ps.validate_sport(sample_sport(), sample_targets(), {})
        self.assertTrue(ok, reason)

    def test_seven_days_required(self):
        data = sample_sport()
        data["days"] = data["days"][:5]
        ok, reason = ps.validate_sport(data, sample_targets(), {})
        self.assertFalse(ok)
        self.assertIn("七天", reason)

    def test_day_order_rejected(self):
        data = sample_sport()
        data["days"][0]["day"] = "周二"
        ok, reason = ps.validate_sport(data, sample_targets(), {})
        self.assertFalse(ok)


class TestNormalize(unittest.TestCase):
    def test_model_cannot_tamper_targets(self):
        data = sample_diet()
        data["targets"]["calories"] = 1805  # 容差内放行，但规整回计算值
        norm = ps.normalize_diet(data, sample_targets())
        self.assertEqual(norm["targets"]["calories"], 1800)
        self.assertEqual(norm["targets"]["protein"], 120)

    def test_sport_rest_day_zeroed(self):
        data = sample_sport()
        data["days"][6]["minutes"] = 0
        data["days"][6]["kcal"] = 999  # 休息日热量归零
        norm = ps.normalize_sport(data, sample_targets())
        self.assertEqual(norm["days"][6]["kcal"], 0)


class TestRenderAndPlan(unittest.TestCase):
    def test_diet_display(self):
        struct = ps.normalize_diet(sample_diet(), sample_targets())
        ps.attach_sources(struct, [{"id": "kb-001", "title": "均衡饮食"}])
        display = ps.diet_display(struct)
        self.assertEqual(display["title"], "减脂期饮食方案")
        self.assertEqual(len(display["macros"]), 4)
        self.assertEqual(sum(1 for p in display["parts"] if p["type"] == "meal"), 4)
        self.assertEqual(display["parts"][-1]["title"], "参考依据：")

    def test_render_answer_contains_all_meals(self):
        struct = ps.normalize_diet(sample_diet(), sample_targets())
        answer = ps.render_diet_answer(struct)
        for meal in ("早餐", "午餐", "晚餐", "加餐"):
            self.assertIn(meal, answer)
        self.assertIn("每日目标：1800 kcal", answer)

    def test_diet_plan_shape(self):
        struct = ps.normalize_diet(sample_diet(), sample_targets())
        struct["goal"] = "减脂"
        plan = ps.diet_plan(struct)
        self.assertEqual(plan["type"], "diet")
        self.assertEqual(plan["goal"], "减脂")
        self.assertEqual(plan["meals"][0]["name"], "早餐")
        self.assertIn("items", plan["meals"][0])
        self.assertIn("display", plan)


class TestToleranceGovernance(unittest.TestCase):
    def test_every_tolerance_has_source(self):
        self.assertTrue(ps.TOLERANCES)
        for tolerance in ps.TOLERANCES:
            with self.subTest(tolerance=tolerance.name):
                self.assertTrue(tolerance.source.strip(), "%s 缺少出处" % tolerance.name)
                self.assertIn(tolerance.evidence, ("literature", "guideline", "project"),
                              "%s 证据等级非法" % tolerance.name)

    def test_tolerance_values_locked(self):
        self.assertEqual(ps.TOL_CALORIES.value, 0.05)
        self.assertEqual(ps.TOL_MACRO.value, 12.0)
        self.assertEqual(ps.TOL_MEAL_RATIO.value, 0.15)
        self.assertEqual(ps.TOL_MEAL_MIN.value, 30.0)
        self.assertEqual(ps.TOL_MEAL_TOTAL.value, 0.12)


class TestToleranceBoundary(unittest.TestCase):
    def test_calorie_tolerance_boundary(self):
        data = sample_diet()
        data["targets"]["calories"] = 1890  # 1800 × 1.05，恰好在上限内
        ok, reason = ps.validate_diet(data, sample_targets(), {})
        self.assertTrue(ok, reason)
        data["targets"]["calories"] = 1891
        ok, _ = ps.validate_diet(data, sample_targets(), {})
        self.assertFalse(ok)

    def test_macro_tolerance_boundary(self):
        data = sample_diet()
        data["targets"]["protein"] = 132  # 120 + 12g，恰好在上限内
        ok, reason = ps.validate_diet(data, sample_targets(), {})
        self.assertTrue(ok, reason)
        data["targets"]["protein"] = 133
        ok, _ = ps.validate_diet(data, sample_targets(), {})
        self.assertFalse(ok)

    def test_meal_tolerance_boundary(self):
        data = sample_diet()
        data["meals"][0]["kcal"] = 517  # 目标 450，容差 max(30, 67.5)
        ok, reason = ps.validate_diet(data, sample_targets(), {})
        self.assertTrue(ok, reason)
        data["meals"][0]["kcal"] = 518
        ok, _ = ps.validate_diet(data, sample_targets(), {})
        self.assertFalse(ok)


if __name__ == "__main__":
    unittest.main(verbosity=2)
