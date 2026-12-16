USE fitness;

-- 社区点赞记录表：同一用户对同一条动态只能点赞一次，取消点赞即删除记录
CREATE TABLE IF NOT EXISTS community_like (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    dynamic_id BIGINT NOT NULL COMMENT '动态ID',
    user_id BIGINT NOT NULL COMMENT '点赞用户ID',
    create_time DATETIME NOT NULL COMMENT '点赞时间',
    UNIQUE KEY uk_dynamic_user (dynamic_id, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='社区点赞记录';
