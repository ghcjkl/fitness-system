# -*- coding: utf-8 -*-
"""MySQL 访问层：知识库文档与向量块。

设计：
- kb_document 存文档元数据，kb_chunk 存切块与向量（float32 二进制）；
- 检索时由 vector_store 一次性载入内存建立矩阵，数据库是唯一事实来源；
- 首次启动且表为空时，把 knowledge.py 的 30 条内置知识迁移进库。
"""
import hashlib
import logging
import os
import time
from typing import Any, Dict, List, Optional, Tuple

import pymysql

logger = logging.getLogger("fitness_ai.db")

BASE_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

_DDL = (
    """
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
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='RAG知识库文档'
    """,
    """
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
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='RAG知识块与向量'
    """,
)

_available: Optional[bool] = None
_retry_at = 0.0


def _load_env_file() -> None:
    """读取项目根目录 .env；已存在的环境变量不覆盖（与 llm.py 行为一致）。"""
    path = os.path.join(BASE_DIR, ".env")
    if not os.path.isfile(path):
        return
    try:
        with open(path, "r", encoding="utf-8-sig") as fp:
            for line in fp:
                line = line.strip()
                if not line or line.startswith("#") or "=" not in line:
                    continue
                key, value = line.split("=", 1)
                key = key.strip()
                value = value.strip().strip('"').strip("'")
                if key and key not in os.environ:
                    os.environ[key] = value
    except Exception as exc:  # noqa: BLE001 配置读取失败不影响启动
        logger.warning("读取 .env 失败: %s", exc)


_load_env_file()


def connect():
    return pymysql.connect(
        host=os.getenv("MYSQL_HOST") or "127.0.0.1",
        port=int(os.getenv("MYSQL_PORT") or 3306),
        user=os.getenv("MYSQL_USER") or "root",
        password=os.getenv("MYSQL_PASSWORD") or "123456",
        database=os.getenv("MYSQL_DATABASE") or "fitness",
        charset="utf8mb4",
        cursorclass=pymysql.cursors.DictCursor,
        autocommit=False,
    )


def available() -> bool:
    """MySQL 是否可用；失败后 15 秒内不重复探测，避免拖慢检索。"""
    global _available, _retry_at
    if _available is True:
        return True
    now = time.time()
    if _available is False and now < _retry_at:
        return False
    try:
        conn = connect()
        conn.close()
        _available = True
    except Exception as exc:  # noqa: BLE001 数据库不可用时整体降级
        _available = False
        _retry_at = now + 15
        logger.warning("MySQL 不可用，知识库降级为内置数据: %s", exc)
    return bool(_available)


def init_schema() -> bool:
    if not available():
        return False
    conn = connect()
    try:
        with conn.cursor() as cur:
            for ddl in _DDL:
                cur.execute(ddl)
        conn.commit()
        return True
    except Exception as exc:  # noqa: BLE001 初始化失败按不可用处理
        conn.rollback()
        logger.warning("知识库建表失败: %s", exc)
        return False
    finally:
        conn.close()


def count_documents() -> int:
    if not available():
        return 0
    conn = connect()
    try:
        with conn.cursor() as cur:
            cur.execute("SELECT COUNT(*) AS c FROM kb_document")
            return int(cur.fetchone()["c"])
    except Exception:  # noqa: BLE001
        return 0
    finally:
        conn.close()


def count_chunks() -> int:
    if not available():
        return 0
    conn = connect()
    try:
        with conn.cursor() as cur:
            cur.execute("SELECT COUNT(*) AS c FROM kb_chunk")
            return int(cur.fetchone()["c"])
    except Exception:  # noqa: BLE001
        return 0
    finally:
        conn.close()


def seed_if_empty() -> int:
    """表为空时把 knowledge.py 迁移进数据库，返回迁移条数。"""
    if not available() or count_documents() > 0:
        return 0

    from . import ingest, vector_store
    from .knowledge import KNOWLEDGE

    prepared = []
    for entry in KNOWLEDGE:
        pieces = ingest.split_text(entry["content"]) or [entry["content"].strip()]
        prepared.append((entry, pieces))

    texts = []
    for entry, pieces in prepared:
        for piece in pieces:
            texts.append("%s：%s" % (entry["title"], piece))
    vectors = vector_store.encode_texts(texts)

    created = 0
    index = 0
    for entry, pieces in prepared:
        chunks = []
        for piece in pieces:
            embedding = None
            if vectors is not None:
                embedding = vectors[index].astype("float32").tobytes()
            index += 1
            chunks.append({"title": entry["title"], "content": piece, "embedding": embedding})
        file_hash = hashlib.sha256(("seed:%s:%s" % (entry["id"], entry["title"])).encode("utf-8")).hexdigest()
        if create_document(entry["title"], entry["id"], "seed", file_hash, None, 0, chunks):
            created += 1
    if created:
        logger.info("内置知识迁移完成，共 %d 条", created)
    return created


def find_by_hash(file_hash: str) -> Optional[Dict[str, Any]]:
    if not available():
        return None
    conn = connect()
    try:
        with conn.cursor() as cur:
            cur.execute("SELECT * FROM kb_document WHERE file_hash=%s", (file_hash,))
            return cur.fetchone()
    finally:
        conn.close()


def create_document(title: str, filename: Optional[str], file_type: str, file_hash: str,
                    file_path: Optional[str], file_size: int,
                    chunks: List[Dict[str, Any]]) -> Optional[int]:
    """写入文档与切块；hash 已存在时直接返回已有文档 id。"""
    if not available():
        return None
    conn = connect()
    try:
        with conn.cursor() as cur:
            cur.execute("SELECT id FROM kb_document WHERE file_hash=%s", (file_hash,))
            row = cur.fetchone()
            if row:
                return int(row["id"])
            cur.execute(
                "INSERT INTO kb_document (title, filename, file_type, file_hash, file_path, file_size, chunk_count, status) "
                "VALUES (%s, %s, %s, %s, %s, %s, %s, 'ready')",
                (title, filename, file_type, file_hash, file_path, file_size, len(chunks)),
            )
            doc_id = cur.lastrowid
            for seq, chunk in enumerate(chunks):
                cur.execute(
                    "INSERT INTO kb_chunk (document_id, seq, title, content, embedding) VALUES (%s, %s, %s, %s, %s)",
                    (doc_id, seq, chunk.get("title"), chunk["content"], chunk.get("embedding")),
                )
        conn.commit()
        return int(doc_id)
    except Exception:
        conn.rollback()
        raise
    finally:
        conn.close()


def get_file_path(doc_id: int) -> Optional[str]:
    """取文档原始文件路径，供删除文档时同步清理磁盘文件。"""
    if not available():
        return None
    conn = connect()
    try:
        with conn.cursor() as cur:
            cur.execute("SELECT file_path FROM kb_document WHERE id=%s", (doc_id,))
            row = cur.fetchone()
            return row.get("file_path") if row else None
    finally:
        conn.close()


def delete_document(doc_id: int) -> bool:
    if not available():
        return False
    conn = connect()
    try:
        with conn.cursor() as cur:
            cur.execute("DELETE FROM kb_chunk WHERE document_id=%s", (doc_id,))
            cur.execute("DELETE FROM kb_document WHERE id=%s", (doc_id,))
            deleted = cur.rowcount > 0
        conn.commit()
        return deleted
    except Exception:
        conn.rollback()
        raise
    finally:
        conn.close()


def _fmt_row(row: Dict[str, Any]) -> Dict[str, Any]:
    return {
        "id": int(row["id"]),
        "title": row["title"],
        "filename": row.get("filename"),
        "fileType": row.get("file_type"),
        "fileSize": int(row.get("file_size") or 0),
        "chunkCount": int(row.get("chunk_count") or 0),
        "status": row.get("status"),
        "createdAt": row["created_at"].strftime("%Y-%m-%d %H:%M:%S") if row.get("created_at") else None,
        "updatedAt": row["updated_at"].strftime("%Y-%m-%d %H:%M:%S") if row.get("updated_at") else None,
    }


def list_documents(page: int = 1, size: int = 10, keyword: str = "") -> Tuple[int, List[Dict[str, Any]]]:
    if not available():
        return 0, []
    page = max(1, int(page))
    size = min(100, max(1, int(size)))
    offset = (page - 1) * size
    keyword = (keyword or "").strip()
    where = ""
    params: List[Any] = []
    if keyword:
        like = "%" + keyword + "%"
        where = " WHERE title LIKE %s OR filename LIKE %s"
        params = [like, like]
    conn = connect()
    try:
        with conn.cursor() as cur:
            cur.execute("SELECT COUNT(*) AS c FROM kb_document" + where, tuple(params))
            total = int(cur.fetchone()["c"])
            cur.execute(
                "SELECT * FROM kb_document" + where + " ORDER BY id DESC LIMIT %s OFFSET %s",
                tuple(params) + (size, offset),
            )
            return total, [_fmt_row(row) for row in cur.fetchall()]
    finally:
        conn.close()


def get_document(doc_id: int) -> Optional[Dict[str, Any]]:
    if not available():
        return None
    conn = connect()
    try:
        with conn.cursor() as cur:
            cur.execute("SELECT * FROM kb_document WHERE id=%s", (doc_id,))
            row = cur.fetchone()
            return _fmt_row(row) if row else None
    finally:
        conn.close()


def get_document_chunks(doc_id: int) -> List[Dict[str, Any]]:
    if not available():
        return []
    conn = connect()
    try:
        with conn.cursor() as cur:
            cur.execute(
                "SELECT seq, title, content FROM kb_chunk WHERE document_id=%s ORDER BY seq",
                (doc_id,),
            )
            return [
                {"seq": int(row["seq"]), "title": row.get("title"), "content": row["content"]}
                for row in cur.fetchall()
            ]
    finally:
        conn.close()


def all_chunks() -> List[Dict[str, Any]]:
    if not available():
        return []
    conn = connect()
    try:
        with conn.cursor() as cur:
            cur.execute(
                "SELECT c.id, c.document_id, c.seq, c.title, c.content, c.embedding, d.title AS doc_title "
                "FROM kb_chunk c JOIN kb_document d ON d.id = c.document_id "
                "ORDER BY c.document_id, c.seq"
            )
            return list(cur.fetchall())
    finally:
        conn.close()


def update_embeddings(pairs: List[Tuple[bytes, int]]) -> None:
    if not pairs or not available():
        return
    conn = connect()
    try:
        with conn.cursor() as cur:
            cur.executemany("UPDATE kb_chunk SET embedding=%s WHERE id=%s", pairs)
        conn.commit()
    except Exception as exc:  # noqa: BLE001 回写失败不影响内存检索
        conn.rollback()
        logger.warning("向量回写失败: %s", exc)
    finally:
        conn.close()


def stats() -> Dict[str, Any]:
    result = {"available": available(), "documents": 0, "chunks": 0}
    if not result["available"]:
        return result
    conn = connect()
    try:
        with conn.cursor() as cur:
            cur.execute("SELECT COUNT(*) AS c FROM kb_document")
            result["documents"] = int(cur.fetchone()["c"])
            cur.execute("SELECT COUNT(*) AS c FROM kb_chunk")
            result["chunks"] = int(cur.fetchone()["c"])
    except Exception:  # noqa: BLE001 健康检查不抛错
        pass
    finally:
        conn.close()
    return result
