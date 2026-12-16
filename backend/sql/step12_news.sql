-- 资讯表
CREATE TABLE IF NOT EXISTS news (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    title VARCHAR(120) NOT NULL COMMENT '标题',
    summary VARCHAR(255) DEFAULT '' COMMENT '列表摘要',
    content TEXT NOT NULL COMMENT '正文',
    cover VARCHAR(255) DEFAULT '' COMMENT '封面图相对路径',
    source VARCHAR(60) DEFAULT '' COMMENT '来源',
    status TINYINT NOT NULL DEFAULT 1 COMMENT '1已发布 0已下架',
    publish_time DATETIME NOT NULL COMMENT '发布时间',
    create_time DATETIME NOT NULL COMMENT '创建时间',
    update_time DATETIME NOT NULL COMMENT '更新时间',
    KEY idx_status_publish (status, publish_time)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '健康资讯';
