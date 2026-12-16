USE fitness;

-- AI 方案结构化字段：Python 返回的 plan 结构，采纳时直接按结构写记录，不再解析文本
ALTER TABLE ai_plan
    ADD COLUMN plan_json TEXT NULL COMMENT '结构化方案(JSON)' AFTER content;
