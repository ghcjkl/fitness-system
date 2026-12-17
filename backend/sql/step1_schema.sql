USE fitness;

ALTER TABLE `user`
    ADD COLUMN `role` VARCHAR(20) NOT NULL DEFAULT 'USER' COMMENT '角色：USER/ADMIN';

ALTER TABLE `user`
    MODIFY COLUMN `password` VARCHAR(100) NOT NULL COMMENT '密码（BCrypt 加密）';

ALTER TABLE `health_record`
    ADD COLUMN `body_fat` DOUBLE NULL COMMENT '体脂率(%)',
    ADD COLUMN `allergy` VARCHAR(255) NULL COMMENT '过敏食材',
    ADD COLUMN `old_injury` VARCHAR(255) NULL COMMENT '运动旧伤';

ALTER TABLE `ai_chat`
    ADD COLUMN `sources` TEXT NULL COMMENT 'RAG 溯源引用 JSON';
