USE fitness;

-- AI 方案采纳记录：同一方案同一天只能采纳一次
CREATE TABLE IF NOT EXISTS ai_plan_adopt (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    plan_id BIGINT NOT NULL COMMENT 'AI方案ID',
    user_id BIGINT NOT NULL COMMENT '采纳用户ID',
    record_date DATE NOT NULL COMMENT '采纳日期',
    create_time DATETIME NOT NULL COMMENT '采纳时间',
    UNIQUE KEY uk_plan_date (plan_id, record_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI方案采纳记录';
