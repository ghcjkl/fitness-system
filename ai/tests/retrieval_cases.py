# -*- coding: utf-8 -*-
"""检索评测集：每个问题标注期望命中的知识条目，用于计算 Top-4 命中率。"""

CASES = (
    {"query": "减脂期怎么制造热量缺口", "ids": ("kb-001",), "titles": ("减脂饮食原则",)},
    {"query": "增肌每天要吃多少蛋白质", "ids": ("kb-002", "kb-003"),
     "titles": ("增肌饮食原则", "蛋白质来源与分配")},
    {"query": "鸡胸肉和鸡蛋怎么分配到三餐", "ids": ("kb-003", "kb-016"),
     "titles": ("蛋白质来源与分配", "三餐分配与加餐")},
    {"query": "尿酸高还能喝啤酒吗", "ids": ("kb-006",), "titles": ("高尿酸饮食",)},
    {"query": "脂肪肝怎么通过运动改善", "ids": ("kb-007",), "titles": ("脂肪肝改善",)},
    {"query": "跑步时心率控制在多少", "ids": ("kb-008",), "titles": ("有氧运动安排",)},
    {"query": "深蹲卧推一周练几次", "ids": ("kb-009", "kb-022"),
     "titles": ("力量训练安排", "增肌训练分化")},
    {"query": "膝盖有旧伤还能跳绳吗", "ids": ("kb-011",), "titles": ("旧伤与运动防护",)},
    {"query": "乳糖不耐受喝什么奶", "ids": ("kb-012",), "titles": ("食物过敏与忌口",)},
    {"query": "BMI 多少算超重", "ids": ("kb-013",), "titles": ("体重与 BMI",)},
    {"query": "每天应该喝多少水", "ids": ("kb-014", "kb-020"),
     "titles": ("饮水与作息", "饮水与补水")},
    {"query": "外卖怎么点比较健康", "ids": ("kb-017",), "titles": ("外食与外卖选择",)},
    {"query": "每天吃多少盐和油", "ids": ("kb-018",), "titles": ("烹饪方式与油盐",)},
    {"query": "便秘多吃什么蔬菜", "ids": ("kb-019",), "titles": ("膳食纤维与蔬菜",)},
    {"query": "糖尿病主食怎么选", "ids": ("kb-021", "kb-030"),
     "titles": ("血糖生成指数与主食", "高血压与糖尿病运动注意")},
    {"query": "增肌训练怎么分化", "ids": ("kb-022",), "titles": ("增肌训练分化",)},
    {"query": "训练前怎么热身", "ids": ("kb-023",), "titles": ("训练前热身与激活",)},
    {"query": "练完腿酸痛怎么恢复", "ids": ("kb-024", "kb-027"),
     "titles": ("拉伸与训练后恢复", "睡眠与恢复")},
    {"query": "HIIT 一周做几次", "ids": ("kb-025",), "titles": ("HIIT 与间歇训练",)},
    {"query": "居家没器械怎么练", "ids": ("kb-026",), "titles": ("居家自重训练",)},
    {"query": "熬夜会影响增肌吗", "ids": ("kb-027", "kb-010"),
     "titles": ("睡眠与恢复", "训练频率与恢复")},
    {"query": "生理期还能练臀腿吗", "ids": ("kb-028",), "titles": ("女性塑形要点",)},
    {"query": "体重卡在平台期怎么办", "ids": ("kb-029",), "titles": ("平台期与体重反弹",)},
    {"query": "高血压运动要注意什么", "ids": ("kb-030",), "titles": ("高血压与糖尿病运动注意",)},
)

HIT_RATE_MIN = 0.90

# 用户上传文档用例：库中缺少对应标题时评测脚本跳过，不计入分母
EXTRA_CASES = (
    {"query": "中医九种体质分别有什么特征", "ids": (),
     "titles": ("中医九种体质",)},
    {"query": "阳虚体质平时怎么养生", "ids": (),
     "titles": ("中医九种体质",)},
    {"query": "中医养生保健素养 42 条包括哪些内容", "ids": (),
     "titles": ("中医养生保健素养",)},
    {"query": "中医体质怎么分类和判定", "ids": (),
     "titles": ("中医体质分类与判定", "中医九种体质")},
)


def matches(case, docs) -> bool:
    """同时兼容知识库 ID（kb-001）与向量切块 ID（doc-1#0），按标题兜底判定。"""
    ids = {doc.get("id") for doc in docs}
    if ids & set(case["ids"]):
        return True
    return any(title in (doc.get("title") or "") for doc in docs for title in case["titles"])


def covered(case, titles) -> bool:
    """用例期望的文档是否在库中：期望标题是某个库内标题的子串即算存在。"""
    return any(title in doc_title for title in case["titles"] for doc_title in titles)

