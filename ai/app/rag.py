# -*- coding: utf-8 -*-
"""RAG 引擎：向量检索（bge + numpy 余弦）+ 在线大模型生成，检索或校验失败时回退关键词与本地模板。"""
import json
import logging
import re
from typing import Any, Dict, List, Optional

from . import llm, plan_schema, prompt_loader, qa_guard, qa_metrics, reranker, retrieval_params, training_params, vector_store
from .knowledge import KNOWLEDGE
from . import nutrition

logger = logging.getLogger("fitness_ai.rag")

DAIRY = ("牛奶", "乳糖", "乳制品", "奶制品", "酸奶")
EGG = ("鸡蛋", "蛋类", "蛋清")
SEAFOOD = ("海鲜", "鱼", "虾", "蟹", "贝")
NUT = ("花生", "坚果", "杏仁", "核桃")
SPICY = ("辣",)
VEG = ("素食", "不吃肉", "全素", "纯素")

PLAN_LABELS = ("你的健康档案", "每日目标", "执行要点", "针对你的忌口/健康状况", "需要特别注意")
BULLET_SECTIONS = ("执行要点", "针对你的忌口/健康状况", "需要特别注意")
MEAL_LINE_RE = re.compile(
    r"^(早餐|午餐|晚餐|加餐)\s*[（(]\s*约?\s*(\d+)\s*%\s*[，,]\s*约?\s*([\d,]+)\s*kcal\s*[）)]\s*(.*)$"
)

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
            score += retrieval_params.TITLE_MATCH_BONUS
        for tag in entry["tags"]:
            if tag.lower() in text.lower():
                score += retrieval_params.TAG_MATCH_BONUS
        for i in range(len(text) - 1):
            bigram = text[i:i + 2]
            if len(bigram.strip()) == 2 and bigram in entry["title"]:
                score += retrieval_params.BIGRAM_WEIGHT
        scored.append((score, entry))
    scored.sort(key=lambda pair: pair[0], reverse=True)
    return [entry for score, entry in scored if score > 0][:k]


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
    return docs, ("keyword" if docs else "none")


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


def _quality(check: Dict[str, Any], retried: bool) -> Dict[str, Any]:
    return {
        "ok": bool(check.get("ok")),
        "repaired": check.get("repaired") or [],
        "reasons": check.get("reasons") or [],
        "retried": retried,
    }


def answer_question(question: str, health: Dict[str, Any],
                    history: Optional[List[Dict[str, Any]]] = None, *,
                    report_text: Optional[str] = None) -> Dict[str, Any]:
    health = health or {}
    question = (question or "").strip()
    qa_metrics.record("answers")
    docs, retrieval = _retrieve_docs(question, health, k=4)
    doc_ids = [doc["id"] for doc in docs]
    is_report = report_text is not None
    max_chars = qa_guard.REPORT_ANSWER_CHARS if is_report else qa_guard.MAX_ANSWER_CHARS
    if not docs and not is_report:
        qa_metrics.record("no_evidence")
        return {
            "answer": "知识库暂未收录与这个问题相关的内容。可以换一个更具体的问法，或咨询医生获取个体化建议。",
            "sources": [],
            "engine": "no-evidence",
            "retrieval": "none",
            "quality": {"ok": False, "repaired": [], "reasons": ["未检索到相关资料"],
                        "retried": False, "fallback": "no-evidence"},
        }

    answer = None
    quality: Dict[str, Any] = {
        "ok": False, "repaired": [], "reasons": ["大模型未配置"], "retried": False,
    }
    if llm.is_configured():
        prompt_question = question if report_text is None else f"{question}\n\n体检报告正文：\n{report_text}"
        messages = _prompt_messages(prompt_question, health, docs, history)
        # 两次调用合计控制在 Java 端 90 秒超时内
        raw = llm.chat(messages, temperature=0.5, max_tokens=900, timeout=40)
        check = qa_guard.check_answer(_normalize(raw) if raw else "", doc_ids,
                                      max_chars=max_chars, require_citation=not is_report)
        if check["ok"]:
            answer = check["text"]
            quality = _quality(check, retried=False)
            qa_metrics.record("llm_ok")
            if check["repaired"]:
                qa_metrics.record("repaired")
        else:
            qa_metrics.record("retried")
            retry_messages = messages + [
                {"role": "assistant", "content": check["text"] or "（未生成有效内容）"},
                {"role": "user",
                 "content": "上一版回答未通过检查：%s。请严格按系统规则重写，只输出正文。"
                            % "；".join(check["reasons"])},
            ]
            raw_retry = llm.chat(retry_messages, temperature=0.3, max_tokens=900, timeout=35)
            retry_check = qa_guard.check_answer(
                _normalize(raw_retry) if raw_retry else "", doc_ids,
                max_chars=max_chars, require_citation=not is_report)
            quality = _quality(retry_check, retried=True)
            if retry_check["ok"]:
                answer = retry_check["text"]
                qa_metrics.record("retry_ok")
                qa_metrics.record("llm_ok")
                if retry_check["repaired"]:
                    qa_metrics.record("repaired")
            else:
                qa_metrics.record("guard_rejected")
                logger.warning("问答输出未通过验收（%s），回退本地模板",
                               "；".join(retry_check["reasons"]))

    if answer:
        return {
            "answer": answer,
            "sources": _sources(docs),
            "engine": "llm-rag-v1",
            "retrieval": retrieval,
            "quality": quality,
        }
    qa_metrics.record("template_fallback")
    quality = dict(quality)
    quality["fallback"] = "template"
    return {
        "answer": (_template_answer(question, health, docs) if report_text is None
                   else None),
        "sources": _sources(docs),
        "engine": "template-rag-v1",
        "retrieval": retrieval,
        "quality": quality,
    }


# ---------------------------------------------------------------- 营养计算


def _targets(health: Dict[str, Any]) -> Dict[str, Any]:
    return nutrition.calculate_targets(health)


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
    """清理模型输出的 Markdown 标记，统一全角括号与冒号。"""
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


def _parse_llm_json(raw: Optional[str]) -> Optional[Dict[str, Any]]:
    if not raw:
        return None
    text = raw.strip()
    text = re.sub(r"^```(?:json)?\s*|\s*```$", "", text, flags=re.I).strip()
    start, end = text.find("{"), text.rfind("}")
    if start < 0 or end <= start:
        return None
    try:
        obj = json.loads(text[start:end + 1])
    except (ValueError, TypeError):
        return None
    return obj if isinstance(obj, dict) else None


def _template_diet_struct(health: Dict[str, Any], remark: str,
                          targets: Dict[str, Any]) -> Dict[str, Any]:
    breakfast, lunch, dinner, snack, notes = _meals(health, remark)
    foods = (breakfast, lunch, dinner, snack)
    struct = {
        "title": "%s期饮食方案" % targets["goal"],
        "profile": _profile_summary(health),
        "targets": {k: targets[k] for k in ("calories", "protein", "fat", "carbs")},
        "meals": [
            {"name": name, "pct": pct, "kcal": kcal, "items": [" + ".join(items)]}
            for (name, pct, kcal), items in zip(targets["meals"], foods)
        ],
        "tips": [
            "每餐先吃蔬菜和蛋白质，再吃主食，有助于控制血糖和食欲。",
            "烹饪少油少盐，全天饮水 1500-2000ml。",
            "每周固定同一时间称重，按每周 0.5-1kg 的节奏微调热量。",
        ],
        "avoid": notes[:],
        "sources": [],
    }
    if remark:
        struct["tips"].append("补充要求：%s（已尽量在上面的搭配中避开）" % remark)
    food_text = " ".join(m["items"][0] for m in struct["meals"])
    plan_schema.merge_tips(struct, "avoid", _cautions(health, food_text))
    return struct


def build_diet_plan(health: Dict[str, Any], remark: str = "") -> Dict[str, Any]:
    health = health or {}
    targets = _targets(health)
    docs, retrieval = _retrieve_for_plan(health, remark, targets["goal"], "diet", k=4)

    struct, engine = None, "template-plan-v1"
    if llm.is_configured():
        raw = llm.chat(_diet_messages(health, remark, targets, docs),
                       temperature=0.3, max_tokens=1600, timeout=70, json_mode=True)
        obj = _parse_llm_json(raw)
        if obj:
            obj["profile"] = _profile_summary(health)
            ok, reason = plan_schema.validate_diet(obj, targets, health)
            if ok:
                struct = plan_schema.normalize_diet(obj, targets)
                engine = "llm-json-v1"
            else:
                logger.warning("饮食方案 JSON 校验未通过（%s），回退模板", reason)

    if struct is None:
        struct = _template_diet_struct(health, remark, targets)
    plan_schema.merge_tips(struct, "avoid", _cautions(health, " ".join(
        item for meal in struct["meals"] for item in meal["items"])))
    plan_schema.attach_sources(struct, docs)
    struct["goal"] = targets["goal"]
    return {
        "answer": plan_schema.render_diet_answer(struct),
        "sources": _sources(docs),
        "plan": plan_schema.diet_plan(struct),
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


def _template_sport(health: Dict[str, Any], remark: str,
                    targets: Dict[str, Any]) -> Dict[str, Any]:
    weight = _num(health, "weight") or 60
    goal = targets["goal"]
    injury = str(health.get("oldInjury") or "")
    met_values = training_params.MET_VALUES
    knee = _has(injury, ("膝", "半月板", "髌"))
    waist = _has(injury, ("腰", "腰椎", "间盘"))
    shoulder = _has(injury, ("肩", "肩袖"))

    cardio = "游泳或椭圆机" if knee else "快走或慢跑"
    cardio_alt = "椭圆机" if knee else "骑行"
    lower_body = "臀桥、腿举，避开深蹲、跳跃和箭步蹲" if (knee or waist) else "深蹲、臀桥、箭步蹲"
    upper_body = "高位下拉、轻重量划船，避开推举" if shoulder else "俯卧撑、哑铃划船、肩推"

    if goal == "增肌":
        week = [
            ("周一", "力量：胸 + 三头（卧推、俯卧撑、臂屈伸）", 60, met_values["力量训练"]),
            ("周二", "力量：背 + 二头（划船、下拉、弯举）", 60, met_values["力量训练"]),
            ("周三", "休息 / 拉伸", 20, met_values["拉伸恢复"]),
            ("周四", "力量：腿 + 肩 - %s" % lower_body, 60, met_values["力量训练"]),
            ("周五", "低强度有氧：%s" % cardio, 30, met_values["低强度有氧"]),
            ("周六", "力量：全身循环 - %s" % upper_body, 50, met_values["力量训练"]),
            ("周日", "完全休息", 0, 0.0),
        ]
    elif goal == "塑形":
        week = [
            ("周一", "有氧：%s" % cardio, 40, met_values["有氧"]),
            ("周二", "力量：臀腿 + 核心 - %s" % lower_body, 45, met_values["力量训练"]),
            ("周三", "休息 / 拉伸", 20, met_values["拉伸恢复"]),
            ("周四", "力量：上肢 - %s" % upper_body, 40, met_values["力量训练"]),
            ("周五", "有氧：%s" % cardio_alt, 40, met_values["有氧"]),
            ("周六", "全身循环：自重训练 + 核心", 30, met_values["力量训练"]),
            ("周日", "完全休息", 0, 0.0),
        ]
    elif goal == "养生":
        week = [
            ("周一", "快走 30 分钟", 30, met_values["快走"]),
            ("周二", "太极或八段锦", 30, met_values["太极"]),
            ("周三", "轻阻力训练 - %s" % upper_body, 30, met_values["轻阻力"]),
            ("周四", "快走 + 拉伸", 30, met_values["快走"]),
            ("周五", "轻阻力训练 - %s" % lower_body, 30, met_values["轻阻力"]),
            ("周六", "低强度有氧：%s" % cardio_alt, 40, met_values["长时低强度"]),
            ("周日", "完全休息", 0, 0.0),
        ]
    else:
        week = [
            ("周一", "有氧：%s" % cardio, 45, met_values["有氧"]),
            ("周二", "力量：上肢 - %s" % upper_body, 40, met_values["力量训练"]),
            ("周三", "主动恢复：快走 + 拉伸", 30, met_values["快走"]),
            ("周四", "有氧：%s" % cardio_alt, 40, met_values["有氧加强"]),
            ("周五", "力量：下肢 - %s" % lower_body, 40, met_values["力量训练"]),
            ("周六", "间歇训练：%s（快 1 分钟 / 慢 2 分钟）" % cardio, 30, met_values["间歇训练"]),
            ("周日", "完全休息", 0, 0.0),
        ]

    days = []
    for day, activity, minutes, met in week:
        kcal = training_params.estimate_kcal(met, weight, minutes)
        days.append({"day": day, "text": activity, "minutes": minutes, "kcal": kcal})
    struct = {
        "title": "%s期运动方案" % goal,
        "profile": _profile_summary(health),
        "targets": {k: targets[k] for k in ("calories", "protein", "fat", "carbs")},
        "days": days,
        "tips": [
            "训练前动态热身 10 分钟，训练后拉伸 10 分钟。",
            "有氧心率控制在最大心率（%d 减年龄）的 %d%%-%d%%。" % (
                training_params.MAX_HR_BASE,
                round(training_params.HR_ZONE[0] * 100),
                round(training_params.HR_ZONE[1] * 100),
            ),
            "力量训练动作质量优先，出现关节疼痛立即停止。",
            "同一肌群间隔 48 小时，保证 7-8 小时睡眠。",
        ],
        "caution": [],
        "sources": [],
    }
    if remark:
        struct["tips"].append("补充要求：%s" % remark)
    plan_schema.merge_tips(struct, "caution", _sport_cautions(health))
    return struct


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

    struct, engine = None, "template-plan-v1"
    if llm.is_configured():
        raw = llm.chat(_sport_messages(health, remark, targets, docs),
                       temperature=0.3, max_tokens=1600, timeout=70, json_mode=True)
        obj = _parse_llm_json(raw)
        if obj:
            obj["profile"] = _profile_summary(health)
            ok, reason = plan_schema.validate_sport(obj, targets, health)
            if ok:
                struct = plan_schema.normalize_sport(obj, targets)
                engine = "llm-json-v1"
            else:
                logger.warning("运动方案 JSON 校验未通过（%s），回退模板", reason)

    if struct is None:
        struct = _template_sport(health, remark, targets)
    plan_schema.merge_tips(struct, "caution", _sport_cautions(health))
    plan_schema.attach_sources(struct, docs)
    struct["goal"] = targets["goal"]
    return {
        "answer": plan_schema.render_sport_answer(struct),
        "sources": _sources(docs),
        "plan": plan_schema.sport_plan(struct),
        "engine": engine,
        "retrieval": retrieval,
    }
