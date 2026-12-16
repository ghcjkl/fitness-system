# -*- coding: utf-8 -*-
"""本地 OCR：把体检报告图片识别成文字。

- 使用 rapidocr-onnxruntime（纯 onnx 推理，不需要额外安装系统组件）；
- 引擎懒加载，未安装依赖或加载失败时给出明确提示，不影响问答等主流程；
- 结果按行返回，同时拼成 text 供 Java 端写入 medical_report.ocr_text。
"""
import importlib.util
import logging
import os
import tempfile
import threading
from typing import Any, Dict, List, Optional

logger = logging.getLogger("fitness_ai.ocr")

# 当前只处理图片；PDF 请先转成图片再上传
ALLOWED_EXT = {".png", ".jpg", ".jpeg", ".bmp", ".webp", ".tif", ".tiff"}

_engine = None
_engine_failed = False
_engine_error = ""
_lock = threading.Lock()


def _load_engine():
    """懒加载 RapidOCR 引擎，失败只提示一次并永久降级。"""
    global _engine, _engine_failed, _engine_error
    if _engine is not None:
        return _engine
    if _engine_failed:
        return None
    with _lock:
        if _engine is not None:
            return _engine
        if _engine_failed:
            return None
        try:
            from rapidocr_onnxruntime import RapidOCR

            _engine = RapidOCR()
            logger.info("OCR 引擎加载完成")
        except Exception as exc:  # noqa: BLE001 依赖缺失或模型损坏时降级
            logger.warning("OCR 引擎加载失败: %s", exc)
            _engine_error = str(exc)
            _engine_failed = True
            _engine = None
    return _engine


def status() -> Dict[str, Any]:
    """供 /health 展示，不触发引擎加载。

    available 表示依赖是否就绪（未加载但依赖已装也算可用），loaded 表示引擎是否已在内存中。
    """
    if _engine_failed:
        available = False
    elif _engine is not None:
        available = True
    else:
        try:
            available = importlib.util.find_spec("rapidocr_onnxruntime") is not None
        except (ImportError, ValueError):
            available = False
    return {
        "available": available,
        "loaded": _engine is not None,
        "formats": sorted(ALLOWED_EXT),
        "error": _engine_error,
    }


def recognize(data: bytes, filename: str) -> Dict[str, Any]:
    """识别单张图片，返回 text（按行拼接）、lines（逐行文字与置信度）。"""
    ext = os.path.splitext(filename or "")[1].lower()
    if ext not in ALLOWED_EXT:
        raise ValueError("暂不支持的图片格式：%s（当前支持 %s）"
                         % (ext or "未知", " / ".join(sorted(ALLOWED_EXT))))
    if not data:
        raise ValueError("文件内容为空，无法识别")

    engine = _load_engine()
    if engine is None:
        detail = _engine_error or "未安装 OCR 依赖"
        raise RuntimeError("OCR 不可用：%s（请执行 pip install rapidocr-onnxruntime）" % detail)

    # RapidOCR 只接受路径或 ndarray，这里先落临时文件，识别完立即删除
    path: Optional[str] = None
    try:
        with tempfile.NamedTemporaryFile(suffix=ext, delete=False) as fp:
            fp.write(data)
            path = fp.name
        raw, _elapse = engine(path)
    finally:
        if path and os.path.exists(path):
            try:
                os.remove(path)
            except OSError as exc:
                logger.warning("临时文件删除失败: %s", exc)

    lines: List[Dict[str, Any]] = []
    for item in raw or []:
        # RapidOCR 每条结果是 [四点多边形, 文本, 置信度]
        if not isinstance(item, (list, tuple)) or len(item) < 2:
            continue
        text = str(item[1]).strip()
        if not text:
            continue
        try:
            score = round(float(item[2]), 4) if len(item) > 2 else 0.0
        except (TypeError, ValueError):
            score = 0.0
        lines.append({"text": text, "score": score})

    return {
        "text": "\n".join(line["text"] for line in lines),
        "lines": lines,
        "lineCount": len(lines),
    }
