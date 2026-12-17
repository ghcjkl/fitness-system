# -*- coding: utf-8 -*-
"""方案 JSON 契约：校验、规整、渲染。"""
import re
from dataclasses import dataclass
from typing import Any, Dict, List, Tuple

MEAL_NAMES: Tuple[str, ...] = ("早餐", "午餐", "晚餐", "加餐")
WEEKDAYS: Tuple[str, ...] = ("周一", "周二", "周三", "周四", "周五", "周六", "周日")
MACRO_KEYS: Tuple[str, ...] = ("protein", "fat", "carbs")


@dataclass(frozen=True)
class Tolerance:
    """校验容差：由 tests/test_plan_schema.py 锁值。"""
    name: str
    value: float
    source: str
    evidence: str  # literature / guideline / project


TOL_CALORIES = Tolerance("TOL_CALORIES", 0.05, "每日热量允许偏离计算值 5%", "project")
TOL_MACRO = Tolerance("TOL_MACRO", 12.0, "单个宏量营养素允许偏离计算值 12g", "project")
TOL_MEAL_RATIO = Tolerance("TOL_MEAL_RATIO", 0.15, "单餐热量允许偏离目标 15%", "project")
TOL_MEAL_MIN = Tolerance("TOL_MEAL_MIN", 30.0, "单餐热量最小容差 30 kcal，避免小餐次误判", "project")
TOL_MEAL_TOTAL = Tolerance("TOL_MEAL_TOTAL", 0.12, "四餐热量之和允许偏离每日目标 12%", "project")
TOLERANCES: Tuple[Tolerance, ...] = (
    TOL_CALORIES, TOL_MACRO, TOL_MEAL_RATIO, TOL_MEAL_MIN, TOL_MEAL_TOTAL,
)

_TOKEN_SPLIT = re.compile(r"[、,，;；/／\s+和及与]+")


def _pos_int(value: Any) -> bool:
    return isinstance(value, int) and not isinstance(value, bool) and value >= 0


def _nonempty_str(value: Any) -> bool:
    return isinstance(value, str) and bool(value.strip())


def _target_fields(data: Dict[str, Any], reason: List[str]) -> None:
    targets = data.get("targets")
    if not isinstance(targets, dict):
        reason.append("缺少 targets 对象")
        return
    for key in ("calories",) + MACRO_KEYS:
        if not _pos_int(targets.get(key)):
            reason.append("targets.%s 必须是非负整数" % key)


def _split_tokens(raw: str) -> List[str]:
    return [t.strip() for t in _TOKEN_SPLIT.split(raw or "") if t.strip()]


def _token_hits(text: str, health: Dict[str, Any]) -> List[str]:
    allergy = re.sub(r"(过敏|不耐受|忌口|不能吃|不可以吃)", "", str(health.get("allergy") or ""))
    tokens = []
    for token in _split_tokens(allergy):
        token = re.sub(r"^(对|吃|喝)", "", token)
        if token:
            tokens.append(token)
    for token in _split_tokens(str(health.get("dietAvoid") or "")):
        token = re.sub(r"^(不吃|少|忌|禁|无)", "", token)
        if len(token) >= 2:
            tokens.append(token)
    return [token for token in tokens if token in text]


def validate_diet(data: Dict[str, Any], targets: Dict[str, Any],
                  health: Dict[str, Any]) -> Tuple[bool, str]:
    if not isinstance(data, dict):
        return False, "顶层不是 JSON 对象"
    reason: List[str] = []
    if not _nonempty_str(data.get("title")):
        reason.append("缺少 title")
    if not _nonempty_str(data.get("profile")):
        reason.append("缺少 profile")

    _target_fields(data, reason)
    given = data.get("targets") or {}
    if isinstance(given, dict) and _pos_int(given.get("calories")):
        if abs(given["calories"] - targets["calories"]) > targets["calories"] * TOL_CALORIES.value:
            reason.append("每日热量与计算值偏差过大")
        for key in MACRO_KEYS:
            if _pos_int(given.get(key)) and abs(given[key] - targets[key]) > TOL_MACRO.value:
                reason.append("%s与计算值偏差过大" % key)

    meals = data.get("meals")
    if not isinstance(meals, list) or len(meals) != len(MEAL_NAMES):
        reason.append("meals 必须包含四餐")
    else:
        total = 0
        for index, meal in enumerate(meals):
            if not isinstance(meal, dict):
                reason.append("第 %d 餐不是对象" % (index + 1))
                continue
            name = MEAL_NAMES[index]
            if meal.get("name") != name:
                reason.append("第 %d 餐名称应为 %s" % (index + 1, name))
            if not _pos_int(meal.get("pct")) or not _pos_int(meal.get("kcal")):
                reason.append("%s 的 pct/kcal 非法" % name)
            else:
                total += meal["kcal"]
                expected = targets["meals"][index][2]
                if abs(meal["kcal"] - expected) > max(TOL_MEAL_MIN.value, expected * TOL_MEAL_RATIO.value):
                    reason.append("%s 热量偏差过大" % name)
            items = meal.get("items")
            if not isinstance(items, list) or len(items) < 1 or not all(_nonempty_str(i) for i in items):
                reason.append("%s 缺少食材条目" % name)
        if abs(total - targets["calories"]) > targets["calories"] * TOL_MEAL_TOTAL.value:
            reason.append("四餐热量之和与每日目标不符")

    for key in ("tips", "avoid"):
        value = data.get(key)
        if not isinstance(value, list) or len(value) < 1 or not all(_nonempty_str(i) for i in value):
            reason.append("%s 必须是非空字符串数组" % key)

    food_text = " ".join(
        str(item)
        for meal in (data.get("meals") or []) if isinstance(meal, dict)
        for item in (meal.get("items") or []) if isinstance(item, str)
    )
    hits = _token_hits(food_text, health)
    if hits:
        reason.append("包含需避开的食材：%s" % "、".join(hits))

    return (not reason), "；".join(reason)


def validate_sport(data: Dict[str, Any], targets: Dict[str, Any],
                   health: Dict[str, Any]) -> Tuple[bool, str]:
    if not isinstance(data, dict):
        return False, "顶层不是 JSON 对象"
    reason: List[str] = []
    if not _nonempty_str(data.get("title")):
        reason.append("缺少 title")
    if not _nonempty_str(data.get("profile")):
        reason.append("缺少 profile")

    _target_fields(data, reason)
    given = data.get("targets") or {}
    if isinstance(given, dict) and _pos_int(given.get("calories")):
        if abs(given["calories"] - targets["calories"]) > targets["calories"] * TOL_CALORIES.value:
            reason.append("每日热量与计算值偏差过大")

    days = data.get("days")
    if not isinstance(days, list) or len(days) != len(WEEKDAYS):
        reason.append("days 必须包含周一到周日七天")
    else:
        for index, day in enumerate(days):
            if not isinstance(day, dict):
                reason.append("第 %d 天不是对象" % (index + 1))
                continue
            if day.get("day") != WEEKDAYS[index]:
                reason.append("第 %d 天应为 %s" % (index + 1, WEEKDAYS[index]))
            if not _nonempty_str(day.get("text")):
                reason.append("%s 缺少训练内容" % WEEKDAYS[index])
            if not _pos_int(day.get("minutes")) or not _pos_int(day.get("kcal")):
                reason.append("%s 的 minutes/kcal 非法" % WEEKDAYS[index])

    for key in ("tips", "caution"):
        value = data.get(key)
        if not isinstance(value, list) or len(value) < 1 or not all(_nonempty_str(i) for i in value):
            reason.append("%s 必须是非空字符串数组" % key)

    return (not reason), "；".join(reason)


def normalize_diet(data: Dict[str, Any], targets: Dict[str, Any]) -> Dict[str, Any]:
    return {
        "title": data["title"].strip(),
        "profile": data["profile"].strip(),
        "targets": {key: targets[key] for key in ("calories",) + MACRO_KEYS},
        "meals": [
            {
                "name": MEAL_NAMES[i],
                "pct": targets["meals"][i][1],
                "kcal": targets["meals"][i][2],
                "items": [str(item).strip() for item in meal["items"]],
            }
            for i, meal in enumerate(data["meals"])
        ],
        "tips": [str(t).strip() for t in data["tips"]],
        "avoid": [str(t).strip() for t in data["avoid"]],
        "sources": [],
    }


def normalize_sport(data: Dict[str, Any], targets: Dict[str, Any]) -> Dict[str, Any]:
    days = []
    for day in data["days"]:
        minutes = int(day["minutes"])
        days.append({
            "day": day["day"],
            "text": str(day["text"]).strip(),
            "minutes": minutes,
            "kcal": 0 if minutes <= 0 else int(day["kcal"]),
        })
    return {
        "title": data["title"].strip(),
        "profile": data["profile"].strip(),
        "targets": {key: targets[key] for key in ("calories",) + MACRO_KEYS},
        "days": days,
        "tips": [str(t).strip() for t in data["tips"]],
        "caution": [str(t).strip() for t in data["caution"]],
        "sources": [],
    }


def _macros(targets: Dict[str, Any]) -> List[Dict[str, str]]:
    return [
        {"label": "热量", "value": "%d kcal" % targets["calories"]},
        {"label": "蛋白质", "value": "%d g" % targets["protein"]},
        {"label": "脂肪", "value": "%d g" % targets["fat"]},
        {"label": "碳水", "value": "%d g" % targets["carbs"]},
    ]


def _target_line(targets: Dict[str, Any]) -> str:
    return "每日目标：%d kcal｜蛋白质 %d g｜脂肪 %d g｜碳水 %d g" % (
        targets["calories"], targets["protein"], targets["fat"], targets["carbs"]
    )


def _source_items(struct: Dict[str, Any]) -> List[str]:
    return ["%s %s" % (source["id"], source["title"]) for source in struct.get("sources", [])]


def attach_sources(struct: Dict[str, Any], sources: List[Dict[str, Any]]) -> None:
    struct["sources"] = [{"id": s["id"], "title": s["title"]} for s in sources]


def merge_tips(struct: Dict[str, Any], key: str, extra: List[str]) -> None:
    existing = struct.get(key) or []
    seen = set(existing)
    for tip in extra:
        if tip and tip not in seen:
            existing.append(tip)
            seen.add(tip)
    struct[key] = existing


def diet_display(struct: Dict[str, Any]) -> Dict[str, Any]:
    parts: List[Dict[str, Any]] = []
    for meal in struct["meals"]:
        parts.append({
            "type": "meal",
            "label": meal["name"],
            "meta": "约 %d%% · %d kcal" % (meal["pct"], meal["kcal"]),
            "items": list(meal["items"]),
        })
    parts.append({"type": "section", "title": "执行要点：", "items": list(struct["tips"])})
    if struct.get("avoid"):
        parts.append({"type": "section", "title": "针对你的忌口/健康状况：", "items": list(struct["avoid"])})
    if struct.get("sources"):
        parts.append({"type": "section", "title": "参考依据：", "items": _source_items(struct)})
    return {
        "title": struct["title"],
        "profile": struct["profile"],
        "macros": _macros(struct["targets"]),
        "parts": parts,
    }


def sport_display(struct: Dict[str, Any]) -> Dict[str, Any]:
    parts: List[Dict[str, Any]] = []
    for day in struct["days"]:
        parts.append({"type": "day", "day": day["day"], "text": day["text"]})
    parts.append({"type": "section", "title": "执行要点：", "items": list(struct["tips"])})
    if struct.get("caution"):
        parts.append({"type": "section", "title": "需要特别注意：", "items": list(struct["caution"])})
    if struct.get("sources"):
        parts.append({"type": "section", "title": "参考依据：", "items": _source_items(struct)})
    return {
        "title": struct["title"],
        "profile": struct["profile"],
        "macros": _macros(struct["targets"]),
        "parts": parts,
    }


def render_diet_answer(struct: Dict[str, Any]) -> str:
    lines = [struct["title"], struct["profile"], _target_line(struct["targets"])]
    for meal in struct["meals"]:
        lines.append("%s（约 %d%%，约 %d kcal）" % (meal["name"], meal["pct"], meal["kcal"]))
        lines.append("- " + " + ".join(meal["items"]))
    lines.append("执行要点：")
    lines.extend("- " + tip for tip in struct["tips"])
    if struct.get("avoid"):
        lines.append("针对你的忌口/健康状况：")
        lines.extend("- " + tip for tip in struct["avoid"])
    if struct.get("sources"):
        lines.append("参考依据：")
        lines.extend("- " + item for item in _source_items(struct))
    return "\n".join(lines)


def render_sport_answer(struct: Dict[str, Any]) -> str:
    lines = [
        struct["title"], struct["profile"], _target_line(struct["targets"]),
        "每周安排（力量与有氧交替，至少保留 1-2 天恢复）：",
    ]
    for day in struct["days"]:
        if day["minutes"] > 0:
            lines.append("%s  %s，约 %d 分钟，消耗约 %d kcal" % (
                day["day"], day["text"], day["minutes"], day["kcal"]))
        else:
            lines.append("%s  %s" % (day["day"], day["text"]))
    lines.append("执行要点：")
    lines.extend("- " + tip for tip in struct["tips"])
    if struct.get("caution"):
        lines.append("需要特别注意：")
        lines.extend("- " + tip for tip in struct["caution"])
    if struct.get("sources"):
        lines.append("参考依据：")
        lines.extend("- " + item for item in _source_items(struct))
    return "\n".join(lines)


def diet_plan(struct: Dict[str, Any]) -> Dict[str, Any]:
    return {
        "type": "diet",
        "goal": struct.get("goal", ""),
        "targets": dict(struct["targets"]),
        "meals": [
            {"name": m["name"], "pct": m["pct"], "kcal": m["kcal"], "items": list(m["items"])}
            for m in struct["meals"]
        ],
        "display": diet_display(struct),
    }


def sport_plan(struct: Dict[str, Any]) -> Dict[str, Any]:
    return {
        "type": "sport",
        "goal": struct.get("goal", ""),
        "targets": dict(struct["targets"]),
        "days": [
            {"day": d["day"], "text": d["text"], "minutes": d["minutes"], "kcal": d["kcal"]}
            for d in struct["days"]
        ],
        "display": sport_display(struct),
    }
