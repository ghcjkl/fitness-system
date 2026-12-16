# -*- coding: utf-8 -*-
"""MySQL 连接与知识库建表。

知识文档、切块和向量统一以 MySQL 为准；Python 侧只做检索缓存和编码。
连接参数读取环境变量，未设置时回退到项目根目录 .env。
"""
import logging
import os
from contextlib import contextmanager
from typing import Dict, Iterator

import pymysql
from pymysql.cursors import DictCursor

logger = logging.getLogger("fitness_ai.db")

BASE_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
_ENV_CACHE = None


def _load_env() -> Dict[str, str]:
    global _ENV_CACHE
    if _ENV_CACHE is not None:
        return _ENV_CACHE
    _ENV_CACHE = {}
    path = os.path.join(BASE_DIR, ".env")
    if not os.path.isfile(path):
        return _ENV_CACHE
    try:
        with open(path, "r", encoding="utf-8-sig") as fp:
            for line in fp:
                line = line.strip()
                if not line or line.startswith("#") or "=" not in line:
                    continue
                key, value = line.split("=", 1)
                _ENV_CACHE[key.strip()] = value.strip().strip('"').strip("'")
    except OSError as exc:
        logger.warning("读取 .env 失败: %s", exc)
    return _ENV_CACHE


def _env(key: str, default: str) -> str:
    value = os.getenv(key)
    if value is None or value == "":
        value = _load_env().get(key, default)
    return str(value)


def env(key: str, default: str) -> str:
    """供其他模块读取配置，兼容环境变量与 .env。"""
    return _env(key, default)


def config() -> Dict[str, object]:
    return {
        "host": _env("MYSQL_HOST", "127.0.0.1"),
        "port": int(_env("MYSQL_PORT", "3306")),
        "user": _env("MYSQL_USER", "root"),
        "password": _env("MYSQL_PASSWORD", "123456"),
        "database": _env("MYSQL_DATABASE", "fitness"),
        "charset": "utf8mb4",
        "cursorclass": DictCursor,
        "autocommit": False,
    }


@contextmanager
def connect() -> Iterator[pymysql.connections.Connection]:
    conn = pymysql.connect(**config())
    try:
        yield conn
    finally:
        conn.close()


SCHEMA_SQL = [
    """
    CREATE TABLE IF NOT EXISTS kb_document (
        id BIGINT PRIMARY KEY AUTO_INCREMENT,
        title VARCHAR(200) NOT NULL,
        filename VARCHAR(255) DEFAULT NULL,
        file_type VARCHAR(20) DEFAULT NULL,
        file_hash CHAR(64) NOT NULL,
        file_path VARCHAR(500) DEFAULT NULL,
        file_size INT DEFAULT 0,
        chunk_count INT DEFAULT 0,
        status VARCHAR(20) DEFAULT 'ready',
        created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
        updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
        UNIQUE KEY uk_hash (file_hash)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
    """,
    """
    CREATE TABLE IF NOT EXISTS kb_chunk (
        id BIGINT PRIMARY KEY AUTO_INCREMENT,
        document_id BIGINT NOT NULL,
        seq INT NOT NULL,
        title VARCHAR(200) DEFAULT NULL,
        content TEXT NOT NULL,
        embedding LONGBLOB DEFAULT NULL,
        created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
        KEY idx_doc (document_id),
        UNIQUE KEY uk_doc_seq (document_id, seq)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
    """,
]


def ensure_schema() -> None:
    with connect() as conn:
        with conn.cursor() as cur:
            for sql in SCHEMA_SQL:
                cur.execute(sql)
        conn.commit()
    logger.info("知识库表检查完成")
