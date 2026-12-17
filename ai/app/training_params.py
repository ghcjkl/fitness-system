# -*- coding: utf-8 -*-
"""运动模板参数：MET 强度、热量估算与心率区间。"""
from dataclasses import dataclass
from typing import Dict, Tuple


@dataclass(frozen=True)
class Parameter:
    name: str
    value: float
    source: str
    evidence: str


MET_VALUES: Dict[str, float] = {
    "力量训练": 5.0,
    "拉伸恢复": 2.5,
    "低强度有氧": 4.5,
    "有氧": 6.0,
    "有氧加强": 6.5,
    "间歇训练": 8.0,
    "快走": 3.5,
    "太极": 3.0,
    "轻阻力": 4.0,
    "长时低强度": 5.5,
}

# kcal = MET × 3.5 × 体重kg ÷ 200 × 分钟
MET_O2_ML_PER_KG_MIN = 3.5
KCAL_DENOMINATOR = 200.0

MAX_HR_BASE = 220
HR_ZONE: Tuple[float, float] = (0.60, 0.75)

PARAMETERS: Tuple[Parameter, ...] = (
    Parameter("MET_O2_ML_PER_KG_MIN", MET_O2_ML_PER_KG_MIN, "1 MET = 3.5 ml O2/kg/min（ACSM）", "literature"),
    Parameter("KCAL_DENOMINATOR", KCAL_DENOMINATOR, "MET 换算 kcal/min 的经验除数", "guideline"),
    Parameter("MAX_HR_BASE", MAX_HR_BASE, "最大心率粗算 220-年龄", "guideline"),
    Parameter("HR_ZONE_LOW", HR_ZONE[0], "有氧心率区间下限 60%", "guideline"),
    Parameter("HR_ZONE_HIGH", HR_ZONE[1], "有氧心率区间上限 75%", "guideline"),
) + tuple(
    Parameter("MET_" + name, value, "ACSM 代谢当量常见区间代表值", "project")
    for name, value in MET_VALUES.items()
)


def estimate_kcal(met: float, weight_kg: float, minutes: int) -> int:
    if minutes <= 0 or met <= 0:
        return 0
    return int(round(met * MET_O2_ML_PER_KG_MIN * weight_kg / KCAL_DENOMINATOR * minutes))
