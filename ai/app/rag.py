# -*- coding: utf-8 -*-
"""RAG 引擎：向量检索（bge + numpy 余弦）+ 在线大模型生成。

- /rag/chat：问题向量化召回知识块 → 拼装健康档案、最近几轮对话与资料 → 调用 OpenAI 兼容模型；
- /rag/plan/diet、/rag/plan/sport：先算热量与宏量目标 → 检索知识 → 让模型按前端解析格式输出
  → 结构校验 → 不合格或调用失败时回退本地模板；
- 两条链路对外 JSON 结构保持一致：answer 文本给前端展示，plan 结构给 Java 直接落库。
"""
import logging
import re
from typing import Any, Dict, List, Optional, Tuple

from . import llm, prompt_loader, reranker, vector_store
from .knowledge import KNOWLEDGE

logger = logging.getLogger("fitness_ai.rag")

DAIRY = ("牛奶", "乳糖", "乳制品", "奶制品", "酸奶")
EGG = ("鸡蛋", "蛋类", "蛋清")
SEAFOOD = ("海鲜", "鱼", "虾", "蟹", "贝")
NUT = ("花生", "坚果", "杏仁", "核桃")
SPICY = ("辣",)
VEG = ("素食", "不吃肉", "全素", "纯素")

DEFAULT_IDS = ("kb-013", "kb-001", "kb-008")

# 与 AiPlan.vue 的 parsePlan 保持一致：早餐 25% / 午餐 35% / 晚餐 30% / 加餐 10%
MEAL_SPLIT: Tuple[Tuple[str, int], ...] = (
    ("早餐", 25),
    ("午餐", 35),
    ("晚餐", 30),
    ("加餐", 10),
)

PLAN_LABELS = ("你的健康档案", "每日目标", "执行要点", "针对你的忌口/健康状况", "需要特别注意")
BULLET_SECTIONS = ("执行要点", "针对你的忌口/健康状况", "需要特别注意")
MEAL_LINE_RE = re.compile(
    r"^(早餐|午餐|晚餐|加餐)\s*[（(]\s*约?\s*(\d+)\s*%\s*[，,]\s*约?\s*([\d,]+)\s*kcal\s*[）)]\s*(.*)$"
)
# 每周安排：周一  训练内容
DAY_TEXT_RE = re.compile(r"^(周[一二三四五六日])\s+(.+)$")
DAY_MINUTES_RE = re.compile(r"(?:约\s*)?(\d+)\s*分钟")
DAY_KCAL_RE = re.compile(r"(?:消耗约|约)\s*([\d,]+)\s*kcal")

# 多轮记忆：只带最近 6 条（约 3 轮），单条内容超长时截断，避免撑爆 Prompt
HISTORY_LIMIT = 6
HISTORY_MAX_CHARS = 600


# ---------------------------------------------------------------- 基础工具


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
    h = _num(health, "height")
    w = _num(health, "weight")
    if not h or not w or h <= 0:
        return None
    return round(w / ((h / 100.0) ** 2), 1)


def _bmi_note(bmi: Optional[float]) -> str:
    if bmi is None:
        return ""
    if bmi < 18.5:
        return "偏瘦"
    if bmi < 24:
        return "正常"
    if bmi < 28:
        return "超重"
    return "肥胖"


def _goal(health: Dict[str, Any]) -> str:
    raw = str(health.get("target") or "")
    for goal in ("减脂", "增肌", "塑形", "养生"):
        if goal in raw:
            return goal
    if "减重" in raw or "减肥" in raw:
        return "减脂"
    return "塑形"


def _profile_summary(health: Dict[str, Any]) -> str:
    if not health:
        return "你的健康档案信息较少，以下建议为通用版本。"
    parts = []
    if health.get("age"):
        parts.append("%s岁" % health.get("age"))
    if _gender_text(health):
        parts.append(_gender_text(health))
    h, w = _num(health, "height"), _num(health, "weight")
    if h:
        parts.append("身高%.0fcm" % h)
    if w:
        parts.append("体重%.1fkg" % w)
    bmi = _bmi(health)
    if bmi is not None:
        parts.append("BMI %.1f（%s）" % (bmi, _bmi_note(bmi)))
    if health.get("bodyFat"):
        parts.append("体脂率%s%%" % health.get("bodyFat"))
    if health.get("target"):
        parts.append("目标：%s" % health.get("target"))
    if not parts:
        return "你的健康档案信息较少，以下建议为通用版本。"
    return "你的健康档案：" + "，".join(parts) + "。"


def _context_text(health: Dict[str, Any], extra: str = "") -> str:
    fields = ("target", "disease", "dietAvoid", "allergy", "oldInjury")
    return " ".join([str(health.get(k) or "") for k in fields] + [extra or ""])


def _has(text: str, words) -> bool:
    return any(word in text for word in words)


def _injury_rules(injury: str) -> List[str]:
    rules = []
    if _has(injury, ("膝", "半月板", "髌")):
        rules.append("膝关节：避免跳跃、深蹲跳、长距离跑步和箭步蹲，改用腿举、臀桥、椭圆机、游泳。")
    if _has(injury, ("腰", "腰椎", "间盘")):
        rules.append("腰背：避免硬拉、弯腰划船和负重转体，改用坐姿划船、鸟狗式、臀桥。")
    if _has(injury, ("肩", "肩袖")):
        rules.append("肩部：避免颈后推举和大重量卧推，改用器械推胸和轻重量侧平举，注意肩胛稳定。")
    if _has(injury, ("踝", "脚踝")):
        rules.append("踝关节：避免跳绳和变向跑，改用固定单车和椭圆机。")
    if injury and not rules:
        rules.append("旧伤部位避免高冲击和大幅负重，训练前充分热身，疼痛加重立即停止。")
    return rules


# ---------------------------------------------------------------- 检索


def retrieve(text: str, k: int = 3) -> List[Dict[str, Any]]:
    """轻量关键词检索：标签命中为主，标题二元组为辅（向量不可用时兜底）。"""
    text = text or ""
    scored = []
    for entry in KNOWLEDGE:
        score = 0.0
        if entry["title"] in text:
            score += 4
        for tag in entry["tags"]:
            if tag.lower() in text.lower():
                score += 3
        for i in range(len(text) - 1):
            bigram = text[i:i + 2]
            if len(bigram.strip()) == 2 and bigram in entry["title"]:
                score += 0.4
        scored.append((score, entry))
    scored.sort(key=lambda pair: pair[0], reverse=True)
    picked = [entry for score, entry in scored if score > 0][:k]
    if not picked:
        picked = [entry for entry in KNOWLEDGE if entry["id"] in DEFAULT_IDS][:k]
    return picked


def _retrieve_docs(question: str, health: Dict[str, Any], k: int = 4):
    """优先向量召回，模型不可用或无命中时退回关键词检索，返回 (文档列表, 检索方式)。

    精排开启时先按 RAG_RECALL_K 多召回一批候选，再由 bge-reranker 重新打分截到 k 条；
    模型缺失或推理失败时自动退回原始排序，检索方式仍标记为 bge。
    """
    recall_k = max(k, reranker.recall_k()) if reranker.enabled() else k
    hits = vector_store.search(question, top_k=recall_k)
    if hits:
        docs, seen = [], set()
        for hit in hits:
            if hit["id"] in seen:
                continue
            seen.add(hit["id"])
            docs.append({"id": hit["id"], "title": hit["title"], "content": hit["text"]})
        if docs:
            ranked, done = reranker.rerank(question, docs, top_k=k)
            return ranked, "bge+rerank" if done else "bge"
    query = question + " " + _context_text(health)
    hits = vector_store.keyword_hits(query, top_k=4)
    if hits:
        return [
            {"id": hit["id"], "title": hit["title"], "content": hit["text"]}
            for hit in hits
        ], "keyword"
    entries = retrieve(query, k=3)
    docs = [{"id": e["id"], "title": e["title"], "content": e["content"]} for e in entries]
    return docs, "keyword"


def _sources(entries: List[Dict[str, Any]]) -> List[Dict[str, Any]]:
    return [{"id": e["id"], "title": e["title"]} for e in entries]


def _retrieve_for_plan(health: Dict[str, Any], remark: str, goal: str,
                       plan_type: str, k: int = 4):
    parts = [goal]
    if plan_type == "diet":
        parts += ["饮食", "热量", "蛋白质", "主食", "加餐"]
    else:
        parts += ["训练", "力量", "有氧", "恢复"]
    parts += [str(health.get(key) or "") for key in ("disease", "dietAvoid", "allergy", "oldInjury")]
    parts.append(remark or "")
    return _retrieve_docs(" ".join(p for p in parts if p), health, k=k)


def retrieve_context(question: str, health: Dict[str, Any], k: int = 4) -> Dict[str, Any]:
    """只做检索，返回拼接好的上下文与来源，供 Dify 等外部编排调用。

    与 /rag/chat 使用同一套「向量 → 关键词 → 内置知识」降级逻辑，
    不调用大模型，生成交给调用方（Dify 的 LLM 节点）。
    """
    docs, retrieval = _retrieve_docs(question, health or {}, k=k)
    context = "\n".join("[%s %s] %s" % (d["id"], d["title"], d["content"]) for d in docs)
    return {"context": context, "sources": _sources(docs), "retrieval": retrieval}


# ---------------------------------------------------------------- 问答


SYSTEM_PROMPT = prompt_loader.load("qa_system")

DISCLAIMER = "以上为基于本地知识库的一般性建议，不能替代医生诊断；如有明显不适请及时就医。"


def _health_prompt(health: Dict[str, Any]) -> str:
    if not health:
        return "用户未填写健康档案，请给通用建议。"
    lines = [_profile_summary(health)]
    extra = (("disease", "既往疾病"), ("allergy", "过敏史"), ("oldInjury", "运动旧伤"), ("dietAvoid", "饮食忌口"))
    for key, label in extra:
        value = str(health.get(key) or "").strip()
        if value:
            lines.append("%s：%s" % (label, value))
    return "\n".join(lines)


def _history_messages(history: Optional[List[Dict[str, Any]]]) -> List[Dict[str, str]]:
    """把 Java 传来的当前会话最近几轮问答拼进 Prompt。

    Java 侧已按会话过滤，这里再兜底：只保留 user/assistant、内容非空，
    并限制条数与单条长度，防止历史过长挤掉知识库上下文。
    """
    if not history:
        return []
    messages: List[Dict[str, str]] = []
    for item in history[-HISTORY_LIMIT:]:
        if not isinstance(item, dict):
            continue
        role = str(item.get("role") or "").strip()
        content = str(item.get("content") or "").strip()
        if role not in ("user", "assistant") or not content:
            continue
        if len(content) > HISTORY_MAX_CHARS:
            content = content[:HISTORY_MAX_CHARS] + "…"
        messages.append({"role": role, "content": content})
    return messages


def _prompt_messages(question: str, health: Dict[str, Any], docs: List[Dict[str, Any]],
                     history: Optional[List[Dict[str, Any]]] = None):
    refs = "\n".join("[%s %s] %s" % (d["id"], d["title"], d["content"]) for d in docs)
    user = prompt_loader.render(
        "qa_user",
        profile=_health_prompt(health),
        context=refs,
        question=question or "健康咨询",
    )
    messages = [{"role": "system", "content": SYSTEM_PROMPT}]
    messages.extend(_history_messages(history))
    messages.append({"role": "user", "content": user})
    return messages


def _cautions(health: Dict[str, Any], text: str) -> List[str]:
    tips = []
    disease = str(health.get("disease") or "")
    if "尿酸" in disease or "痛风" in disease or "尿酸" in text:
        tips.append("尿酸偏高：限制动物内脏、浓肉汤、海鲜和啤酒，每日饮水 1500-2000ml。")
    if "脂肪肝" in disease:
        tips.append("轻度脂肪肝：控制体重和精制糖，减少酒精，半年复查腹部彩超。")
    if _has(disease, ("血脂", "胆固醇", "甘油三酯")):
        tips.append("血脂偏高：每日烹调油 25-30g，少吃油炸食品，3 个月复查血脂。")
    allergy = str(health.get("allergy") or "").replace("过敏", "")
    if allergy:
        tips.append("已知过敏食材「%s」需完全避开，外出就餐主动告知忌口。" % allergy)
    injury = str(health.get("oldInjury") or "")
    if injury:
        tips.append("运动旧伤「%s」：避免跳跃和大重量冲击，训练前充分热身，疼痛加重立即停止。" % injury)
    return tips


def _template_answer(question: str, health: Dict[str, Any], docs: List[Dict[str, Any]]) -> str:
    lines = []
    summary = _profile_summary(health)
    if summary:
        lines.append(summary)
    lines.append("围绕「%s」，结合本地健康知识库整理如下建议：" % (question or "健康咨询"))
    lines.append("")
    for i, doc in enumerate(docs, 1):
        lines.append("%d. 【%s】%s" % (i, doc["title"], doc["content"]))
    tips = _cautions(health, question + " " + _context_text(health))
    if tips:
        lines.append("")
        lines.append("需要特别注意：")
        for tip in tips:
            lines.append("- " + tip)
    lines.append("")
    lines.append(DISCLAIMER)
    return "\n".join(lines)


def answer_question(question: str, health: Dict[str, Any],
                    history: Optional[List[Dict[str, Any]]] = None) -> Dict[str, Any]:
    health = health or {}
    question = (question or "").strip()
    docs, retrieval = _retrieve_docs(question, health, k=4)

    answer = None
    if llm.is_configured():
        raw = llm.chat(_prompt_messages(question, health, docs, history),
                       temperature=0.5, max_tokens=900)
        if raw:
            answer = _normalize(raw)

    if answer:
        return {
            "answer": answer,
            "sources": _sources(docs),
            "engine": "llm-rag-v1",
            "retrieval": retrieval,
        }
    return {
        "answer": _template_answer(question, health, docs),
        "sources": _sources(docs),
        "engine": "template-rag-v1",
        "retrieval": retrieval,
    }


# ---------------------------------------------------------------- 营养计算


def _meal_targets(calories: int) -> List[Tuple[str, int, int]]:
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


def _targets(health: Dict[str, Any]) -> Dict[str, Any]:
    weight = _num(health, "weight")
    height = _num(health, "height")
    age = _num(health, "age")
    bmi = _bmi(health)
    goal = _goal(health)
    gender = _gender_text(health)

    if weight and height and age:
        offset = 5 if gender == "男" else -161
        bmr = 10 * weight + 6.25 * height - 5 * age + offset
    elif weight:
        bmr = 22 * weight
    else:
        bmr = 1500
    bmr = max(bmr, 900)
    tdee = bmr * 1.375  # 轻度活动，避免高估日常消耗

    ratio = {"减脂": 0.82, "增肌": 1.10, "塑形": 0.95, "养生": 1.0}[goal]
    calories = tdee * ratio
    if bmi is not None and bmi < 18.5 and goal == "减脂":
        calories = tdee  # 偏瘦不做热量缺口
    calories = max(calories, 1200 if gender == "女" else 1500)
    calories = int(round(calories / 10) * 10)

    ref_weight = weight or 60
    if bmi is not None and bmi >= 28 and height:
        ref_weight = min(ref_weight, (height / 100.0) ** 2 * 25)
    protein_ratio = {"减脂": 1.8, "增肌": 2.0, "塑形": 1.6, "养生": 1.2}[goal]
    protein = max(60, min(int(round(ref_weight * protein_ratio)), int(calories * 0.4 / 4)))

    fat_ratio = {"减脂": 0.25, "增肌": 0.25, "塑形": 0.27, "养生": 0.28}[goal]
    fat = max(int(round(calories * fat_ratio / 9)), int(round((weight or 60) * 0.6)))
    rest = calories - protein * 4 - fat * 9
    if rest < (weight or 60) * 2:
        fat = max(30, int(round((calories - protein * 4 - (weight or 60) * 8) / 9)))
        rest = calories - protein * 4 - fat * 9
    carbs = max(int(round(rest / 4)), 50)

    return {
        "goal": goal,
        "calories": calories,
        "protein": protein,
        "fat": fat,
        "carbs": carbs,
        "bmi": bmi,
        "meals": _meal_targets(calories),
    }


def _target_line(targets: Dict[str, Any]) -> str:
    return "每日目标：%d kcal｜蛋白质 %d g｜脂肪 %d g｜碳水 %d g" % (
        targets["calories"], targets["protein"], targets["fat"], targets["carbs"]
    )


# ---------------------------------------------------------------- 输出规整与校验


def _fix_meal_line(line: str) -> str:
    match = MEAL_LINE_RE.match(line)
    if not match:
        return line
    name, pct, kcal, tail = match.groups()
    return "%s（约 %s%%，约 %s kcal）%s" % (name, pct, kcal, tail)


def _normalize(raw: str) -> str:
    """把模型输出改成前端 parsePlan 能识别的格式：去 Markdown、统一全角括号与冒号。"""
    text = (raw or "").replace("\r\n", "\n").replace("\r", "\n")
    text = re.sub(r"```.*?```", "", text, flags=re.S)

    lines: List[str] = []
    in_bullets = False
    for line in text.split("\n"):
        line = line.strip()
        line = re.sub(r"^#{1,6}\s*", "", line)
        line = line.replace("**", "").replace("__", "")
        if line.startswith(("- ", "* ", "+ ")):
            line = "- " + line[2:].strip()
        for label in PLAN_LABELS:
            if line.startswith(label + ":") or line.startswith(label + "："):
                line = label + "：" + line[len(label) + 1:]
                break
        if line.startswith("每日目标"):
            line = line.replace("|", "｜")
        line = _fix_meal_line(line)
        if line.startswith("参考依据"):
            break
        bare = line.rstrip("：:")
        if bare in BULLET_SECTIONS:
            in_bullets = True
            lines.append(bare + "：")
            continue
        if line.startswith("每周安排"):
            in_bullets = False
        elif in_bullets and line and not line.startswith("- "):
            line = re.sub(r"^\d+[.、)）]\s*", "", line)
            line = "- " + line
        lines.append(line)

    cleaned: List[str] = []
    for line in lines:
        if line or (cleaned and cleaned[-1]):
            cleaned.append(line)
    return "\n".join(cleaned).strip()


def _split_tokens(raw: str) -> List[str]:
    return [t.strip() for t in re.split(r"[、,，;；/／\s+和及与]+", raw or "") if t.strip()]


def _allergy_tokens(health: Dict[str, Any]) -> List[str]:
    raw = str(health.get("allergy") or "")
    raw = re.sub(r"(过敏|不耐受|忌口|不能吃|不可以吃)", "", raw)
    tokens = []
    for token in _split_tokens(raw):
        token = re.sub(r"^(对|吃|喝)", "", token)
        if token:
            tokens.append(token)
    return tokens


def _avoid_tokens(health: Dict[str, Any]) -> List[str]:
    raw = str(health.get("dietAvoid") or "")
    tokens = []
    for token in _split_tokens(raw):
        token = re.sub(r"^(不吃|不吃|少|忌|禁|无)", "", token)
        if len(token) >= 2:
            tokens.append(token)
    return tokens


def _food_section(text: str) -> str:
    lines = text.split("\n")
    start = None
    for i, line in enumerate(lines):
        if re.match(r"^(早餐|午餐|晚餐|加餐)（", line.strip()):
            start = i
            break
    if start is None:
        return text
    out = []
    for line in lines[start:]:
        if line.startswith(("执行要点", "针对你的忌口", "需要特别注意")):
            break
        out.append(line)
    return "\n".join(out)


def _parse_target_line(text: str) -> Optional[Dict[str, int]]:
    line = next((ln for ln in text.split("\n") if ln.startswith("每日目标：")), "")
    if not line:
        return None
    kcal = re.search(r"([\d,]+)\s*kcal", line)
    if not kcal:
        return None
    result = {"calories": int(kcal.group(1).replace(",", ""))}
    for key, label in (("protein", "蛋白质"), ("fat", "脂肪"), ("carbs", "碳水")):
        match = re.search(label + r"\s*(\d+)\s*g", line)
        if not match:
            return None
        result[key] = int(match.group(1))
    return result


def _validate_diet(text: str, targets: Dict[str, Any], health: Dict[str, Any]) -> Tuple[bool, str]:
    lines = [ln for ln in text.split("\n") if ln.strip()]
    if len(lines) < 10:
        return False, "行数不足"
    if not lines[0] or len(lines[0]) > 30 or lines[0].startswith(("-", "每日目标")):
        return False, "标题不合法"
    if not any(ln.startswith("你的健康档案") for ln in lines[:4]):
        return False, "缺少健康档案行"

    parsed = _parse_target_line(text)
    if not parsed:
        return False, "每日目标缺失或格式错误"
    if abs(parsed["calories"] - targets["calories"]) > targets["calories"] * 0.05:
        return False, "每日热量与计算值偏差过大"
    for key, label in (("protein", "蛋白质"), ("fat", "脂肪"), ("carbs", "碳水")):
        if abs(parsed[key] - targets[key]) > 12:
            return False, "%s与计算值偏差过大" % label

    meal_sum = 0
    for name, _, kcal in targets["meals"]:
        pattern = "^" + name + r"（约\s*(\d+)%，约\s*([\d,]+)\s*kcal）"
        match = re.search(pattern, text, re.M)
        if not match:
            return False, "缺少%s分区" % name
        value = int(match.group(2).replace(",", ""))
        if abs(value - kcal) > max(30, kcal * 0.15):
            return False, "%s热量偏差过大" % name
        meal_sum += value
    if abs(meal_sum - targets["calories"]) > targets["calories"] * 0.12:
        return False, "四餐热量之和与每日目标不符"

    if len(re.findall(r"^- ", _food_section(text), re.M)) < 4:
        return False, "餐次内容过少"
    if "执行要点：" not in text:
        return False, "缺少执行要点"

    food_section = _food_section(text)
    for token in _allergy_tokens(health) + _avoid_tokens(health):
        if token in food_section:
            return False, "包含需避开的食材：%s" % token
    return True, ""


def _validate_sport(text: str, targets: Dict[str, Any], health: Dict[str, Any]) -> Tuple[bool, str]:
    lines = [ln for ln in text.split("\n") if ln.strip()]
    if len(lines) < 8:
        return False, "行数不足"
    if not lines[0] or len(lines[0]) > 30:
        return False, "标题不合法"
    if not any(ln.startswith("你的健康档案") for ln in lines[:4]):
        return False, "缺少健康档案行"
    if not any(ln.startswith("每日目标") for ln in lines):
        return False, "缺少每日目标"
    parsed = _parse_target_line(text)
    if not parsed or abs(parsed["calories"] - targets["calories"]) > targets["calories"] * 0.05:
        return False, "每日热量与计算值偏差过大"
    if not any(ln.startswith("每周安排") for ln in lines):
        return False, "缺少每周安排"
    days = [ln for ln in lines if DAY_TEXT_RE.match(ln)]
    if len(days) < 4:
        return False, "每周训练天数不足"
    if "执行要点：" not in text:
        return False, "缺少执行要点"
    return True, ""


def _insert_bullets(text: str, title: str, bullets: List[str]) -> str:
    """模型已经写了该板块就不再追加，只在板块缺失或为空时补安全提示。"""
    lines = text.split("\n")
    if title in lines:
        index = lines.index(title)
        following = [ln for ln in lines[index + 1:] if ln.strip()]
        if following and following[0].startswith("- "):
            return text
        lines[index + 1:index + 1] = ["- " + b for b in bullets if b]
        return "\n".join(lines)
    bullets = [b for b in bullets if b]
    if not bullets:
        return text
    return text.rstrip() + "\n" + title + "\n" + "\n".join("- " + b for b in bullets)


def _append_sources(answer: str, docs: List[Dict[str, Any]]) -> str:
    """在方案末尾追加参考依据，前端 parsePlan 会把它渲染成来源列表。

    模型输出里的参考依据已在 _normalize 中截掉，这里统一用真实检索结果回填，避免编造来源。
    """
    if not docs:
        return answer
    lines = [answer.rstrip(), "", "参考依据："]
    for doc in docs:
        lines.append("- %s %s" % (doc["id"], doc["title"]))
    return "\n".join(lines)


# ---------------------------------------------------------------- 方案生成


def _meals(health: Dict[str, Any], remark: str):
    """模板兜底菜单：按过敏/忌口替换食材。"""
    text = _context_text(health, remark)
    dairy = _has(text, DAIRY)
    egg = _has(text, EGG)
    seafood = _has(text, SEAFOOD)
    nut = _has(text, NUT)
    veg = _has(text, VEG)

    breakfast = ["燕麦 50g", "无糖豆浆 300ml" if dairy else "低脂牛奶 250ml",
                 "豆腐 100g" if egg else "水煮蛋 2 个", "苹果 1 个"]
    lunch = ["糙米饭 150g", "北豆腐 200g" if veg else "鸡胸肉 150g", "西兰花 200g", "橄榄油 5g"]
    dinner_protein = "北豆腐 200g" if veg else ("鸡胸肉 150g" if seafood else "清蒸鲈鱼 150g")
    dinner = ["红薯 150g", dinner_protein, "凉拌菠菜 200g"]
    snack = ["无糖豆浆 300ml" if dairy else "无糖酸奶 150g", "蓝莓 100g" if nut else "杏仁 10g"]

    notes = []
    if dairy:
        notes.append("牛奶/乳制品替换为无糖豆浆或豆腐。")
    if egg:
        notes.append("鸡蛋替换为豆腐或鸡胸肉。")
    if seafood:
        notes.append("鱼虾贝类替换为鸡胸肉或北豆腐。")
    if nut:
        notes.append("坚果替换为蓝莓等低敏水果。")
    if veg:
        notes.append("蛋白质以豆制品为主，注意补充维生素 B12。")
    if _has(text, SPICY):
        notes.append("所有菜品不放辣椒，以清蒸、水煮、凉拌为主。")

    return breakfast, lunch, dinner, snack, notes


DIET_SYSTEM_PROMPT = prompt_loader.load("diet_system")


def _allergy_advice(allergy: str) -> List[str]:
    """把常见过敏原展开成更严格的避让条件，避免模型只避开字面词。"""
    tips = []
    if "花生" in allergy:
        tips.append("花生过敏需同时避开混合坚果、花生油和含花生酱的调味品")
    if _has(allergy, ("牛奶", "乳糖", "乳制品")):
        tips.append("乳制品过敏/不耐受需避开牛奶、酸奶、芝士和含乳酱料")
    if _has(allergy, ("海鲜", "虾", "蟹", "贝")):
        tips.append("海鲜过敏需避开鱼虾蟹贝及蚝油、鱼露等调味品")
    if _has(allergy, ("蛋",)):
        tips.append("蛋类过敏需避开鸡蛋、蛋黄酱和含蛋烘焙食品")
    if _has(allergy, ("麸质", "小麦", "面筋")):
        tips.append("麸质过敏需避开小麦制品，主食改用米饭、红薯、玉米")
    return tips


def _diet_messages(health: Dict[str, Any], remark: str, targets: Dict[str, Any],
                   docs: List[Dict[str, Any]]) -> List[Dict[str, str]]:
    meals = "；".join("%s %d%%（约 %d kcal）" % item for item in targets["meals"])
    refs = "\n".join("[%s %s] %s" % (d["id"], d["title"], d["content"]) for d in docs)
    banned = []
    if health.get("allergy"):
        banned.append("过敏：" + str(health.get("allergy")))
        banned.extend(_allergy_advice(str(health.get("allergy"))))
    if health.get("dietAvoid"):
        banned.append("忌口：" + str(health.get("dietAvoid")))
    if health.get("disease"):
        banned.append("疾病：" + str(health.get("disease")))
    user = prompt_loader.render(
        "diet_user",
        profile=_profile_summary(health),
        target=_target_line(targets),
        meals=meals,
        banned="；".join(banned) or "无",
        refs=refs,
        remark=remark or "无",
    )
    return [{"role": "system", "content": DIET_SYSTEM_PROMPT}, {"role": "user", "content": user}]


def _template_diet(health: Dict[str, Any], remark: str, targets: Dict[str, Any]) -> str:
    breakfast, lunch, dinner, snack, notes = _meals(health, remark)
    foods = (breakfast, lunch, dinner, snack)
    lines = [
        "%s期饮食方案" % targets["goal"],
        _profile_summary(health),
        _target_line(targets),
    ]
    for (name, pct, kcal), items in zip(targets["meals"], foods):
        lines.append("%s（约 %d%%，约 %d kcal）" % (name, pct, kcal))
        lines.append("- " + " + ".join(items))
    lines.append("执行要点：")
    lines.append("- 每餐先吃蔬菜和蛋白质，再吃主食，有助于控制血糖和食欲。")
    lines.append("- 烹饪少油少盐，全天饮水 1500-2000ml。")
    lines.append("- 每周固定同一时间称重，按每周 0.5-1kg 的节奏微调热量。")
    if remark:
        lines.append("- 补充要求：%s（已尽量在上面的搭配中避开）" % remark)
    notes = notes + [tip for tip in _cautions(health, "") if tip not in notes]
    if notes:
        lines.append("针对你的忌口/健康状况：")
        for note in notes:
            lines.append("- " + note)
    return "\n".join(lines)


# ---------------------------------------------------------------- 结构化输出


def _plan_view(answer: str) -> Dict[str, Any]:
    """把方案文本拆成前端可直接渲染的区块，前端不再维护第二套格式正则。"""
    view: Dict[str, Any] = {"title": "", "profile": "", "macros": [], "parts": []}
    parts = view["parts"]
    current: Optional[Dict[str, Any]] = None
    for index, raw in enumerate(answer.split("\n")):
        text = raw.strip()
        if not text:
            continue
        if index == 0:
            view["title"] = text
            continue
        if not view["profile"] and text.startswith("你的健康档案"):
            view["profile"] = text
            continue
        if text.startswith("每日目标："):
            for seg in text.replace("每日目标：", "").split("｜"):
                seg = seg.strip()
                kcal = re.search(r"([\d,]+)\s*kcal", seg)
                if kcal:
                    view["macros"].append({"label": "热量", "value": kcal.group(1) + " kcal"})
                    continue
                macro = re.match(r"^(蛋白质|脂肪|碳水)\s*(\d+)\s*g$", seg)
                if macro:
                    view["macros"].append({"label": macro.group(1), "value": macro.group(2) + " g"})
            continue
        meal = MEAL_LINE_RE.match(text)
        if meal:
            current = {
                "type": "meal",
                "label": meal.group(1),
                "meta": "约 %s%% · %s kcal" % (meal.group(2), meal.group(3)),
                "items": [],
            }
            parts.append(current)
            tail = meal.group(4).strip().lstrip("-").strip()
            if tail:
                current["items"].append(tail)
            continue
        day = DAY_TEXT_RE.match(text)
        if day:
            parts.append({"type": "day", "day": day.group(1), "text": day.group(2).strip()})
            current = None
            continue
        if text in ("执行要点：", "针对你的忌口/健康状况：", "需要特别注意：") or text.startswith("每周安排"):
            current = {"type": "section", "title": text, "items": []}
            parts.append(current)
            continue
        if text.startswith("- "):
            item = text[2:]
            if current is not None and current["type"] in ("meal", "section"):
                current["items"].append(item)
            else:
                current = {"type": "section", "title": "", "items": [item]}
                parts.append(current)
            continue
        if current is not None and current["type"] == "meal":
            current["items"].append(text)
            continue
        parts.append({"type": "text", "text": text})
    return view


def _plan_targets(targets: Dict[str, Any], text: str) -> Dict[str, int]:
    """目标值优先取方案文本（已校验与计算值偏差不大），缺失时用计算结果。"""
    return _parse_target_line(text) or {
        "calories": targets["calories"],
        "protein": targets["protein"],
        "fat": targets["fat"],
        "carbs": targets["carbs"],
    }


def _plan_meals(text: str) -> List[Dict[str, Any]]:
    """把餐次标题与搭配拆成结构，Java 采纳时直接按结构写饮食记录。"""
    meals: List[Dict[str, Any]] = []
    current: Optional[Dict[str, Any]] = None
    for raw in text.split("\n"):
        line = raw.strip()
        match = MEAL_LINE_RE.match(line)
        if match:
            name, pct, kcal, tail = match.groups()
            current = {
                "name": name,
                "pct": int(pct),
                "kcal": int(kcal.replace(",", "")),
                "items": [],
            }
            meals.append(current)
            tail = tail.strip().lstrip("-").strip()
            if tail:
                current["items"].append(tail)
            continue
        if line.startswith(BULLET_SECTIONS + ("参考依据",)):
            current = None
            continue
        if current is not None and line.startswith("- "):
            for part in re.split(r"\s*\+\s*", line[2:]):
                if part.strip():
                    current["items"].append(part.strip())
    return [meal for meal in meals if meal["items"]]


def _plan_days(text: str) -> List[Dict[str, Any]]:
    """每周安排的结构化版本：分钟数与消耗热量在这里算好，Java 端不再解析文本。"""
    days: List[Dict[str, Any]] = []
    for raw in text.split("\n"):
        match = DAY_TEXT_RE.match(raw.strip())
        if not match:
            continue
        content = match.group(2).strip()
        # 间歇训练会写「快 1 分钟 / 慢 2 分钟，约 30 分钟」，总时长取最后出现的分钟数
        minutes = DAY_MINUTES_RE.findall(content)
        kcal = DAY_KCAL_RE.search(content)
        days.append({
            "day": match.group(1),
            "text": content,
            "minutes": int(minutes[-1]) if minutes else 0,
            "kcal": int(kcal.group(1).replace(",", "")) if kcal else 0,
        })
    return days


def _diet_plan_struct(answer: str, targets: Dict[str, Any]) -> Dict[str, Any]:
    return {
        "type": "diet",
        "goal": targets["goal"],
        "targets": _plan_targets(targets, answer),
        "meals": _plan_meals(answer),
        "display": _plan_view(answer),
    }


def _sport_plan_struct(answer: str, targets: Dict[str, Any]) -> Dict[str, Any]:
    return {
        "type": "sport",
        "goal": targets["goal"],
        "targets": _plan_targets(targets, answer),
        "days": _plan_days(answer),
        "display": _plan_view(answer),
    }


def build_diet_plan(health: Dict[str, Any], remark: str = "") -> Dict[str, Any]:
    health = health or {}
    targets = _targets(health)
    docs, retrieval = _retrieve_for_plan(health, remark, targets["goal"], "diet", k=4)

    answer, engine = None, "template-plan-v1"
    if llm.is_configured():
        raw = llm.chat(_diet_messages(health, remark, targets, docs),
                       temperature=0.5, max_tokens=1600, timeout=70)
        if raw:
            candidate = _normalize(raw)
            ok, reason = _validate_diet(candidate, targets, health)
            if ok:
                answer, engine = candidate, "llm-plan-v1"
            else:
                logger.warning("饮食方案校验未通过（%s），回退模板", reason)

    if answer is None:
        answer = _template_diet(health, remark, targets)
    answer = _insert_bullets(answer, "针对你的忌口/健康状况：", _cautions(health, answer))
    answer = _append_sources(answer, docs)
    return {
        "answer": answer,
        "sources": _sources(docs),
        "plan": _diet_plan_struct(answer, targets),
        "engine": engine,
        "retrieval": retrieval,
    }


SPORT_SYSTEM_PROMPT = prompt_loader.load("sport_system")


def _sport_messages(health: Dict[str, Any], remark: str, targets: Dict[str, Any],
                    docs: List[Dict[str, Any]]) -> List[Dict[str, str]]:
    goal = targets["goal"]
    weekly = {
        "减脂": "每周 4 次力量 + 2 次有氧，留 1 天恢复",
        "增肌": "每周 4 次力量（上下肢或推拉腿分化），1 次低强度有氧",
        "塑形": "每周 3 次力量 + 2 次有氧，1 天拉伸恢复",
        "养生": "每周 3 次低强度有氧 + 2 次轻阻力训练",
    }[goal]
    refs = "\n".join("[%s %s] %s" % (d["id"], d["title"], d["content"]) for d in docs)
    injury = str(health.get("oldInjury") or "")
    rules = _injury_rules(injury)
    user = prompt_loader.render(
        "sport_user",
        profile=_profile_summary(health),
        target=_target_line(targets),
        goal=goal,
        weekly=weekly,
        injury="；".join(rules) or "无",
        refs=refs,
        remark=remark or "无",
    )
    return [{"role": "system", "content": SPORT_SYSTEM_PROMPT}, {"role": "user", "content": user}]


def _template_sport(health: Dict[str, Any], remark: str, targets: Dict[str, Any]) -> str:
    weight = _num(health, "weight") or 60
    goal = targets["goal"]
    injury = str(health.get("oldInjury") or "")
    knee = _has(injury, ("膝", "半月板", "髌"))
    waist = _has(injury, ("腰", "腰椎", "间盘"))
    shoulder = _has(injury, ("肩", "肩袖"))

    cardio = "游泳或椭圆机" if knee else "快走或慢跑"
    cardio_alt = "椭圆机" if knee else "骑行"
    lower_body = "臀桥、腿举，避开深蹲、跳跃和箭步蹲" if (knee or waist) else "深蹲、臀桥、箭步蹲"
    upper_body = "高位下拉、轻重量划船，避开推举" if shoulder else "俯卧撑、哑铃划船、肩推"

    if goal == "增肌":
        week = [
            ("周一", "力量：胸 + 三头（卧推、俯卧撑、臂屈伸）", 60, 5.0),
            ("周二", "力量：背 + 二头（划船、下拉、弯举）", 60, 5.0),
            ("周三", "休息 / 拉伸", 20, 2.5),
            ("周四", "力量：腿 + 肩 - %s" % lower_body, 60, 5.0),
            ("周五", "低强度有氧：%s" % cardio, 30, 4.5),
            ("周六", "力量：全身循环 - %s" % upper_body, 50, 5.0),
            ("周日", "完全休息", 0, 0),
        ]
    elif goal == "塑形":
        week = [
            ("周一", "有氧：%s" % cardio, 40, 6.0),
            ("周二", "力量：臀腿 + 核心 - %s" % lower_body, 45, 5.0),
            ("周三", "休息 / 拉伸", 20, 2.5),
            ("周四", "力量：上肢 - %s" % upper_body, 40, 5.0),
            ("周五", "有氧：%s" % cardio_alt, 40, 6.0),
            ("周六", "全身循环：自重训练 + 核心", 30, 5.0),
            ("周日", "完全休息", 0, 0),
        ]
    elif goal == "养生":
        week = [
            ("周一", "快走 30 分钟", 30, 3.5),
            ("周二", "太极或八段锦", 30, 3.0),
            ("周三", "轻阻力训练 - %s" % upper_body, 30, 4.0),
            ("周四", "快走 + 拉伸", 30, 3.5),
            ("周五", "轻阻力训练 - %s" % lower_body, 30, 4.0),
            ("周六", "低强度有氧：%s" % cardio_alt, 40, 5.5),
            ("周日", "完全休息", 0, 0),
        ]
    else:
        week = [
            ("周一", "有氧：%s" % cardio, 45, 6.0),
            ("周二", "力量：上肢 - %s" % upper_body, 40, 5.0),
            ("周三", "主动恢复：快走 + 拉伸", 30, 3.5),
            ("周四", "有氧：%s" % cardio_alt, 40, 6.5),
            ("周五", "力量：下肢 - %s" % lower_body, 40, 5.0),
            ("周六", "间歇训练：%s（快 1 分钟 / 慢 2 分钟）" % cardio, 30, 8.0),
            ("周日", "完全休息", 0, 0),
        ]

    lines = [
        "%s期运动方案" % goal,
        _profile_summary(health),
        _target_line(targets),
        "每周安排（力量与有氧交替，至少保留 1-2 天恢复）：",
    ]
    for day, activity, minutes, met in week:
        if minutes:
            kcal = int(round(met * 3.5 * weight / 200 * minutes))
            lines.append("%s  %s，约 %d 分钟，消耗约 %d kcal" % (day, activity, minutes, kcal))
        else:
            lines.append("%s  %s" % (day, activity))

    lines.append("执行要点：")
    lines.append("- 训练前动态热身 10 分钟，训练后拉伸 10 分钟。")
    lines.append("- 有氧心率控制在最大心率（220 减年龄）的 60%-75%。")
    lines.append("- 力量训练动作质量优先，出现关节疼痛立即停止。")
    lines.append("- 同一肌群间隔 48 小时，保证 7-8 小时睡眠。")
    if remark:
        lines.append("- 补充要求：%s" % remark)
    return "\n".join(lines)


def _sport_cautions(health: Dict[str, Any]) -> List[str]:
    tips = []
    injury = str(health.get("oldInjury") or "")
    if injury:
        rules = _injury_rules(injury)
        tips.append("旧伤「%s」：%s疼痛加重立即停止并就医。" % (injury, "".join(rules)))
    disease = str(health.get("disease") or "")
    if _has(disease, ("高血压", "血压")):
        tips.append("血压偏高：训练中避免憋气和大重量，组间充分休息，头晕胸闷立即停止。")
    if _has(disease, ("糖尿病", "血糖")):
        tips.append("血糖异常：不要空腹训练，随身携带糖果，出现心慌出汗立即补充糖分。")
    return tips


def build_sport_plan(health: Dict[str, Any], remark: str = "") -> Dict[str, Any]:
    health = health or {}
    targets = _targets(health)
    docs, retrieval = _retrieve_for_plan(health, remark, targets["goal"], "sport", k=4)

    answer, engine = None, "template-plan-v1"
    if llm.is_configured():
        raw = llm.chat(_sport_messages(health, remark, targets, docs),
                       temperature=0.5, max_tokens=1600, timeout=70)
        if raw:
            candidate = _normalize(raw)
            ok, reason = _validate_sport(candidate, targets, health)
            if ok:
                answer, engine = candidate, "llm-plan-v1"
            else:
                logger.warning("运动方案校验未通过（%s），回退模板", reason)

    if answer is None:
        answer = _template_sport(health, remark, targets)
    answer = _insert_bullets(answer, "需要特别注意：", _sport_cautions(health))
    answer = _append_sources(answer, docs)
    return {
        "answer": answer,
        "sources": _sources(docs),
        "plan": _sport_plan_struct(answer, targets),
        "engine": engine,
        "retrieval": retrieval,
    }
