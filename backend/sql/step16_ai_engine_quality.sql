USE fitness;

-- AI 输出可追溯：记录本次回答/方案由哪个引擎生成，问答额外保存输出验收结果
ALTER TABLE ai_chat
    ADD COLUMN `engine` VARCHAR(32) NULL COMMENT '回答引擎：llm-rag-v1/template-rag-v1/no-evidence/dify-chatflow' AFTER `sources`,
    ADD COLUMN `quality` TEXT NULL COMMENT '输出验收结果(JSON)' AFTER `engine`;

ALTER TABLE ai_plan
    ADD COLUMN `engine` VARCHAR(32) NULL COMMENT '方案引擎：llm-json-v1/template-plan-v1' AFTER `sources`;
