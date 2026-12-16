-- step9: RAG 知识库文档表与向量块表
-- 说明：Python 服务启动时也会自动建表（CREATE TABLE IF NOT EXISTS），本脚本用于手动初始化与备份。

CREATE TABLE IF NOT EXISTS kb_document (
    id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '文档id',
    title VARCHAR(200) NOT NULL COMMENT '文档标题',
    filename VARCHAR(255) DEFAULT NULL COMMENT '原始文件名',
    file_type VARCHAR(20) DEFAULT NULL COMMENT '文件类型：md/txt/seed',
    file_hash CHAR(64) NOT NULL COMMENT '文件内容sha256，用于去重',
    file_path VARCHAR(500) DEFAULT NULL COMMENT '原始文件存放路径',
    file_size INT DEFAULT 0 COMMENT '文件大小(字节)',
    chunk_count INT DEFAULT 0 COMMENT '切块数量',
    status VARCHAR(20) DEFAULT 'ready' COMMENT '状态：ready/failed',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    UNIQUE KEY uk_hash (file_hash)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='RAG知识库文档';

CREATE TABLE IF NOT EXISTS kb_chunk (
    id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '知识块id',
    document_id BIGINT NOT NULL COMMENT '所属文档id',
    seq INT NOT NULL COMMENT '文档内序号，从0开始',
    title VARCHAR(200) DEFAULT NULL COMMENT '所属小节标题',
    content TEXT NOT NULL COMMENT '知识块正文',
    embedding LONGBLOB DEFAULT NULL COMMENT '向量(float32二进制)',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    KEY idx_doc (document_id),
    UNIQUE KEY uk_doc_seq (document_id, seq)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='RAG知识块与向量';
