-- AI 异步问答任务表（配合 RabbitMQ 使用）
CREATE TABLE IF NOT EXISTS `ai_task` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL COMMENT '用户ID',
  `question` varchar(2000) NOT NULL COMMENT '提问内容',
  `conversation_id` varchar(64) DEFAULT NULL COMMENT '会话ID（前端带入）',
  `new_session` tinyint NOT NULL DEFAULT '0' COMMENT '是否开启新会话',
  `status` varchar(20) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/PROCESSING/DONE/FAILED',
  `result_json` longtext COMMENT 'AI返回结果JSON',
  `error` varchar(1000) DEFAULT NULL COMMENT '失败原因',
  `retry_count` int NOT NULL DEFAULT '0' COMMENT '已尝试次数',
  `create_time` datetime NOT NULL,
  `update_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_ai_task_user` (`user_id`,`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI异步问答任务';
