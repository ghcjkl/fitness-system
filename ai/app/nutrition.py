# -*- coding: utf-8 -*-
"""营养目标计算：热量、宏量与四餐拆分。系数及出处见 PARAMETERS。"""
from dataclasses import dataclass
from typing import Any, Dict, List, Optional, Tuple

# Mifflin-St Jeor (1990)
BMR_COEFF: Dict[str, float] = {
    "weight": 10.0,
    "height": 6.25,
    "age": -5.0,
    "offset_male": 5.0,
    "offset_female": -161.0,
}

# ACSM 活动系数，1.375 为轻度活动档
ACTIVITY_FACTOR: float = 1.375

# 相对 TDEE 的目标系数，项目经验值
GOAL_CALORIE_RATIO: Dict[str, float] = {
    "减脂": 0.82,
    "增肌": 1.10,
    "塑形": 0.95,
    "养生": 1.00,
}

# g/kg 参考体重，参考区间 1.6-2.2
PROTEIN_G_PER_KG: Dict[str, float] = {
    "减脂": 1.8,
    "增肌": 2.0,
    "塑形": 1.6,
    "养生": 1.2,
}

# 脂肪供能比，项目经验值
FAT_RATIO: Dict[str, float] = {
    "减脂": 0.25,
    "增肌": 0.25,
    "塑形": 0.27,
    "养生": 0.28,
}

# 四餐热量占比（%）
MEAL_SPLIT: Tuple[Tuple[str, int], ...] = (
    ("早餐", 25),
    ("午餐", 35),
    ("晚餐", 30),
    ("加餐", 10),
)

BMI_UNDERWEIGHT: float = 18.5     # WHO
BMI_OBESE: float = 28.0           # WS/T 428-2013
REF_BMI_CAP: float = 25.0
DEFAULT_REF_WEIGHT: float = 60.0
SIMPLE_BMR_PER_KG: float = 22.0   # 缺身高年龄时的粗算
FALLBACK_BMR: float = 1500.0
BMR_FLOOR: float = 900.0
MIN_CALORIES_FEMALE: int = 1200
MIN_CALORIES_MALE: int = 1500
PROTEIN_FLOOR: int = 60
PROTEIN_CAL_CAP: float = 0.4
FAT_FLOOR: int = 30
FAT_MIN_PER_KG: float = 0.6
CARBS_FLOOR: int = 50
CARBS_PER_KG_GUARD: float = 2.0
FAT_GUARD_PER_KG: float = 8.0
ROUND_STEP: int = 10
KCAL_PER_G_PROTEIN: int = 4
KCAL_PER_G_CARB: int = 4
KCAL_PER_G_FAT: int = 9
GOALS: Tuple[str, ...] = ("减脂", "增肌", "塑形", "养生")


@dataclass(frozen=True)
class Parameter:
    name: str
    value: Any
    source: str
    evidence: str  # literature / guideline / project


PARAMETERS: Tuple[Parameter, ...] = (
    Parameter("BMR_COEFF", BMR_COEFF, "Mifflin-St Jeor (1990)", "literature"),
    Parameter("ACTIVITY_FACTOR", ACTIVITY_FACTOR, "ACSM 活动系数区间，取轻度档", "guideline"),
    Parameter("GOAL_CALORIE_RATIO", GOAL_CALORIE_RATIO, "项目经验值", "project"),
    Parameter("PROTEIN_G_PER_KG", PROTEIN_G_PER_KG, "ISSN 建议区间 1.6-2.2 g/kg", "guideline"),
    Parameter("FAT_RATIO", FAT_RATIO, "脂肪供能 20%-30% 建议", "guideline"),
    Parameter("MEAL_SPLIT", MEAL_SPLIT, "项目经验值", "project"),
    Parameter("BMI_UNDERWEIGHT", BMI_UNDERWEIGHT, "WHO BMI 界值", "literature"),
    Parameter("BMI_OBESE", BMI_OBESE, "WS/T 428-2013", "literature"),
    Parameter("REF_BMI_CAP", REF_BMI_CAP, "项目经验值", "project"),
    Parameter("DEFAULT_REF_WEIGHT", DEFAULT_REF_WEIGHT, "兜底值", "project"),
    Parameter("SIMPLE_BMR_PER_KG", SIMPLE_BMR_PER_KG, "项目经验值", "project"),
    Parameter("FALLBACK_BMR", FALLBACK_BMR, "兜底值", "project"),
    Parameter("BMR_FLOOR", BMR_FLOOR, "保护值", "project"),
    Parameter("MIN_CALORIES_FEMALE", MIN_CALORIES_FEMALE, "保护值", "project"),
    Parameter("MIN_CALORIES_MALE", MIN_CALORIES_MALE, "保护值", "project"),
    Parameter("PROTEIN_FLOOR", PROTEIN_FLOOR, "保护值", "project"),
    Parameter("PROTEIN_CAL_CAP", PROTEIN_CAL_CAP, "保护值", "project"),
    Parameter("FAT_FLOOR", FAT_FLOOR, "保护值", "project"),
    Parameter("FAT_MIN_PER_KG", FAT_MIN_PER_KG, "保护值", "project"),
    Parameter("CARBS_FLOOR", CARBS_FLOOR, "保护值", "project"),
    Parameter("CARBS_PER_KG_GUARD", CARBS_PER_KG_GUARD, "保护值", "project"),
    Parameter("FAT_GUARD_PER_KG", FAT_GUARD_PER_KG, "保护值", "project"),
    Parameter("ROUND_STEP", ROUND_STEP, "取整步长", "project"),
    Parameter("KCAL_PER_G_PROTEIN", KCAL_PER_G_PROTEIN, "Atwater 换算", "literature"),
    Parameter("KCAL_PER_G_CARB", KCAL_PER_G_CARB, "Atwater 换算", "literature"),
    Parameter("KCAL_PER_G_FAT", KCAL_PER_G_FAT, "Atwater 换算", "literature"),
)


def _num(health: Dict[str, Any], key: str) -> Optional[float]:
    try:
        val = health.get(key)
        if val is None or val == "":
            return None
        return float(val)
    except (TypeError, ValueError):
        return None


def _gender_text(health: Dict[str, Any]) -> str:
    g = health.get("gender")
    if g in (1, "1", "男", "M", "m"):
        return "男"
    if g in (2, "2", "女", "F", "f"):
        return "女"
    return ""


def _bmi(health: Dict[str, Any]) -> Optional[float]:
    h, w = _num(health, "height"), _num(health, "weight")
    if not h or not w or h <= 0:
        return None
    return round(w / ((h / 100.0) ** 2), 1)


def _goal(health: Dict[str, Any]) -> str:
    raw = str(health.get("target") or "")
    for goal in GOALS:
        if goal in raw:
            return goal
    if "减重" in raw or "减肥" in raw:
        return "减脂"
    return "塑形"


def meal_targets(calories: int) -> List[Tuple[str, int, int]]:
    meals: List[Tuple[str, int, int]] = []
    allocated = 0
    for name, pct in MEAL_SPLIT:
        value = int(round(calories * pct / 100.0 / 10) * 10)
        allocated += value
        meals.append((name, pct, value))
    diff = calories - allocated
    if diff:
        name, pct, value = meals[-1]
        meals[-1] = (name, pct, max(0, value + diff))
    return meals


def calculate_targets(health: Dict[str, Any]) -> Dict[str, Any]:
    weight = _num(health, "weight")
    height = _num(health, "height")
    age = _num(health, "age")
    bmi = _bmi(health)
    goal = _goal(health)
    gender = _gender_text(health)

    if weight and height and age:
        offset = BMR_COEFF["offset_male"] if gender == "男" else BMR_COEFF["offset_female"]
        bmr = (BMR_COEFF["weight"] * weight + BMR_COEFF["height"] * height
               + BMR_COEFF["age"] * age + offset)
    elif weight:
        bmr = SIMPLE_BMR_PER_KG * weight
    else:
        bmr = FALLBACK_BMR
    bmr = max(bmr, BMR_FLOOR)
    tdee = bmr * ACTIVITY_FACTOR

    ratio = GOAL_CALORIE_RATIO[goal]
    calories = tdee * ratio
    if bmi is not None and bmi < BMI_UNDERWEIGHT and goal == "减脂":
        calories = tdee
    calories = max(calories, MIN_CALORIES_FEMALE if gender == "女" else MIN_CALORIES_MALE)
    calories = int(round(calories / ROUND_STEP) * ROUND_STEP)

    ref_weight = weight or DEFAULT_REF_WEIGHT
    if bmi is not None and bmi >= BMI_OBESE and height:
        ref_weight = min(ref_weight, (height / 100.0) ** 2 * REF_BMI_CAP)
    protein_ratio = PROTEIN_G_PER_KG[goal]
    protein = max(PROTEIN_FLOOR,
                  min(int(round(ref_weight * protein_ratio)),
                      int(calories * PROTEIN_CAL_CAP / KCAL_PER_G_PROTEIN)))

    fat_ratio = FAT_RATIO[goal]
    fat = max(int(round(calories * fat_ratio / KCAL_PER_G_FAT)),
              int(round((weight or DEFAULT_REF_WEIGHT) * FAT_MIN_PER_KG)))
    rest = calories - protein * KCAL_PER_G_PROTEIN - fat * KCAL_PER_G_FAT
    if rest < (weight or DEFAULT_REF_WEIGHT) * CARBS_PER_KG_GUARD:
        fat = max(FAT_FLOOR, int(round(
            (calories - protein * KCAL_PER_G_PROTEIN
             - (weight or DEFAULT_REF_WEIGHT) * FAT_GUARD_PER_KG) / KCAL_PER_G_FAT)))
        rest = calories - protein * KCAL_PER_G_PROTEIN - fat * KCAL_PER_G_FAT
    carbs = max(int(round(rest / KCAL_PER_G_CARB)), CARBS_FLOOR)

    return {
        "goal": goal,
        "calories": calories,
        "protein": protein,
        "fat": fat,
        "carbs": carbs,
        "bmi": bmi,
        "meals": meal_targets(calories),
    }
