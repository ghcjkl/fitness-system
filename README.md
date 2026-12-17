# 健身健康管理系统（Fitness System）

一个前后端分离的健身健康管理平台：用户可以管理健康档案与运动饮食记录、上传体检报告并获取 AI 解读、通过 RAG + 大模型获得个性化训练方案与健康问答，同时提供数据统计、社区交流、好友私聊与资讯浏览。

## 技术栈

| 模块 | 技术 | 目录 |
|---|---|---|
| 后端 | Spring Boot 3.3.4 · Java 17 · MyBatis-Plus 3.5.6 · JWT · RabbitMQ · WebClient | `backend/` |
| 前端 | Vue 3 · Vite 5 · Element Plus · ECharts · Vue Router | `frontend/` |
| AI 服务 | Python · FastAPI · bge-small-zh-v1.5 · bge-reranker-base · RapidOCR · MySQL 知识库 · DeepSeek / Dify | `ai/` |

## 功能概览

### 用户与健康

- 注册登录、JWT 鉴权、管理后台权限隔离
- 健康档案（年龄、身高、体重、体脂、疾病、忌口、过敏、旧伤）
- 健康数据趋势图、运动记录、饮食记录、食物库检索
- 数据统计看板（体重体脂趋势、热量收支、三大营养素）

### AI 能力

- AI 饮食 / 运动方案生成，支持一键采纳为当日记录
- 方案历史：按类型分页查看历史方案，可打开完整内容并采纳
- 方案生成链路：热量与三大营养素计算 → 检索知识 → LLM 生成 → 格式规整与结构校验 → 不合格回退本地模板
- 健康问答：提交 RabbitMQ 异步任务后前端轮询取结果（未启动 RabbitMQ 时自动降级同步执行，失败自动进入死信队列），支持按会话查看与清空问答历史；回答返回前做引用标注、长度与医疗边界校验，不合规自动重试一次，仍不合规则回退本地模板并标记 engine；engine 与验收结果 quality 一并落库，并在前端消息角标展示
- RAG 检索链路：MySQL 向量召回（`RAG_RECALL_K`）→ bge-reranker 精排（`RAG_RERANK_K`）→ 拼 Prompt → LLM 生成
- 体检报告上传（仅 JPG / PNG，≤10MB）、OCR 识别、AI 解读与解读历史留档；报告存放在独立目录，不支持静态直链
- 多轮会话（Dify Chatflow 可选，调用失败自动回退本地 RAG）
- 知识库管理：文档上传、自动切块、向量入库、切块查看与删除（删除时同步清理原始文件）；空库首次启动自动灌入内置知识
- Prompt 外置在 `ai/app/prompts/*.txt`，调整话术不需要改代码

### 社区与社交

- 发帖、多图上传、评论、点赞
- 好友申请、好友列表、私聊、未读角标
- 新闻资讯浏览与后台管理

### 管理与运维

- 后台管理：用户、操作日志、食物库、新闻、知识库
- 统一异常处理与 `@Valid` 参数校验
- 分页参数、健康档案数值、文本长度边界校验

## 目录结构

```
fitness-system/
├── backend/                       # Spring Boot 后端（端口 8080，context-path /api）
│   ├── src/main/java/com/fitness/fitness/
│   │   ├── config/                # WebConfig、CorsConfig、WebClientConfig、RabbitMQConfig
│   │   ├── controller/            # 接口层
│   │   ├── dto/                   # 请求参数对象（含校验注解）
│   │   ├── entity/                # 实体
│   │   ├── exception/             # 统一异常处理
│   │   ├── interceptor/           # JWT / 管理端 / 日志拦截器
│   │   ├── mapper/                # MyBatis-Plus Mapper
│   │   ├── mq/                    # RabbitMQ 消费者
│   │   ├── service/ serviceimpl/  # 业务实现
│   │   ├── util/                  # AiHttpUtil、DifyClient、JwtUtil、ExcelExportUtil 等
│   │   └── vo/                    # 响应对象
│   ├── src/main/resources/application.yml
│   └── sql/                       # 数据库脚本（step1 ~ step16）
├── frontend/                      # Vue 3 前端（开发端口 5173）
│   └── src/
│       ├── api/                   # 接口封装
│       ├── components/            # 健康问答、方案侧栏等业务组件
│       ├── layout/                # 主框架布局
│       ├── router/
│       ├── utils/                 # request、时间格式化、引擎角标等
│       └── views/                 # 页面
├── scripts/                       # 辅助脚本（sync-ai.ps1 同步 AI 源码）
└── ai/                            # Python AI 服务（端口 8000）
    ├── app/
    │   ├── main.py                # FastAPI 入口与路由
    │   ├── rag.py                 # 检索编排、方案与问答生成
    │   ├── vector_store.py        # bge 向量化与余弦召回（索引带缓存）
    │   ├── reranker.py            # bge-reranker 精排，模型缺失自动跳过
    │   ├── knowledge.py           # 内置静态知识（MySQL 不可用时兜底）
    │   ├── knowledge_api.py       # 知识库上传 / 列表 / 切块 / 删除 / 检索
    │   ├── ingest.py              # md / txt / docx 解析与切块
    │   ├── ocr.py                 # RapidOCR 图片文字识别
    │   ├── prompt_loader.py       # 读取 prompts 下的模板
    │   ├── prompts/               # 问答与方案 Prompt 模板（6 个 txt）
    │   ├── llm.py                 # OpenAI 兼容接口调用
    │   ├── db.py                  # MySQL 知识库读写与建表
    │   ├── auth.py                # RAG 接口令牌校验
    │   ├── qa_guard.py            # 问答输出验收：长度、引用、医疗边界
    │   ├── qa_params.py           # 问答字数与出处倍率参数表
    │   ├── qa_metrics.py          # 问答链路计数（GET /metrics/qa）
    │   ├── retrieval_params.py    # 召回权重、关键词门槛、最低分
    │   ├── training_params.py     # MET、热量估算与训练参数
    │   ├── nutrition.py           # 热量与三大营养素计算
    │   └── plan_schema.py         # 方案 JSON 结构校验
    ├── tests/                     # 单元测试与在线检索评测
    ├── data/
    │   ├── vector_index.*         # 本地向量索引缓存（自动重建，不入库）
    │   └── knowledge/             # 上传的原始文档（不入库）
    └── models/                    # 本地模型（不入库，见下方说明）
```

## 环境要求

- JDK 17（`pom.xml` 中 `java.version=17`）
- Maven 3.8+（或直接使用项目自带的 `mvnw`）
- MySQL 8.0
- Node.js 16+
- Python 3.8+（依赖含 OCR 所需的 onnxruntime，已在 3.8.6 与 3.12 验证）
- RabbitMQ 3.x（可选，未启动时异步接口自动降级为同步执行）

## 快速启动

### 1. 初始化数据库

新建数据库 `fitness`，按顺序执行 `backend/sql/` 下的脚本：

```
step1_schema.sql
step2_schema.sql
step3_ai_plan.sql
step4_admin.sql
step5_food.sql
step6_comment.sql
step7_report.sql
step8_community_multi_img.sql
step9_knowledge.sql
step10_community_like.sql
step11_ai_plan_adopt.sql
step12_news.sql
step13_ai_plan_struct.sql  -- AI 方案结构化字段 plan_json
step14_friend_report.sql   -- 好友关系、好友申请、私聊消息、报告解读历史
step15_ai_task.sql         -- AI 异步问答任务表
step16_ai_engine_quality.sql -- 问答引擎/验收结果与方案引擎字段
```

### 2. 启动后端

修改 `backend/src/main/resources/application.yml` 中的数据源账号密码，然后在 `backend/` 目录执行：

```bash
mvn spring-boot:run
```

启动后接口地址为 `http://127.0.0.1:8080/api`。

需要启用 Dify 时，先设置环境变量（不设置则只走本地 RAG）：

```bash
set DIFY_API_KEY=app-xxxxxxxx
```

### 3. 启动 AI 服务

```bash
cd ai
python -m venv .venv
.venv\Scripts\activate
pip install -r requirements.txt
copy .env.example .env          # 填入 LLM_API_KEY、MySQL 密码，以及与后端一致的 RAG_API_TOKEN
python -m uvicorn app.main:app --host 127.0.0.1 --port 8000
```

> **检索令牌**：`.env` 中的 `RAG_API_TOKEN` 必须与后端 `fitness.ai.rag-token` 完全相同。
> 两边都留空时 `/rag/retrieve`、`/ocr/recognize` 不做校验；只配一边会导致 401，并触发前端“知识库暂时不可用”的降级提示。

启动后可访问 `http://127.0.0.1:8000/health` 查看向量模型、精排模型、OCR 与知识库的加载状态。

> **模型说明**：`bge-small-zh-v1.5`（向量，512 维）与 `bge-reranker-base`（精排）体积较大，未纳入版本库。
> 请从 HuggingFace 下载后分别放到 `ai/models/bge-small-zh-v1.5/` 和 `ai/models/bge-reranker-base/`。
> 缺少向量模型时 AI 计划与问答接口不可用；缺少精排模型会自动跳过 rerank，不影响主流程。
> OCR 使用 `rapidocr-onnxruntime`，识别模型随 pip 包提供，无需额外下载；当前只识别图片，PDF 报告需先转成图片。

> **代码同步**：`ai/` 是本地 AI 开发目录的代码副本。改完 AI 代码后在仓库根目录执行
> `powershell -ExecutionPolicy Bypass -File scripts\sync-ai.ps1` 同步 `app/`、`tests/` 与 `requirements.txt`，
> 避免手工复制导致两份代码不一致；`.env`、`data/`、`models/`、`__pycache__` 不会被同步。

### 4. 启动前端

```bash
cd frontend
npm install
npm run dev
```

浏览器访问 `http://127.0.0.1:5173`。

## 配置说明

| 配置项 | 位置 | 说明 |
|---|---|---|
| 数据库连接 | `backend/src/main/resources/application.yml` | 本地开发默认 `root/123456`，可用 `DB_USERNAME` / `DB_PASSWORD` 环境变量覆盖 |
| JWT 密钥与有效期 | `backend/src/main/resources/application.yml` | `jwt.secret` 支持 `JWT_SECRET` 环境变量，**部署时必须覆盖默认值** |
| AI 服务地址 | `backend/src/main/resources/application.yml` | `ai.server.url`，默认 `http://127.0.0.1:8000` |
| Dify API Key | 环境变量 `DIFY_API_KEY` | 留空则只用本地 RAG |
| RabbitMQ | `backend/src/main/resources/application.yml` | 可用 `RABBITMQ_HOST` / `RABBITMQ_USERNAME` / `RABBITMQ_PASSWORD` 覆盖；未启动时异步问答降级为同步执行 |
| 上传目录 | `fitness.upload-dir` | 默认 `D:/fitness_upload/`，可用环境变量 `FITNESS_UPLOAD_DIR` 覆盖 |
| 报告目录 | `fitness.report-dir` | 默认 `D:/fitness_report/`，体检报告单独存放、不映射静态资源，可用 `FITNESS_REPORT_DIR` 覆盖 |
| 跨域白名单 | `fitness.cors.origins` | 默认 `http://localhost:5173,http://127.0.0.1:5173`，可用 `FITNESS_CORS_ORIGINS` 覆盖 |
| LLM 密钥 | `ai/.env` | `LLM_API_KEY`，**不要提交到仓库** |
| AI 数据库 | `ai/.env` | `MYSQL_HOST` / `MYSQL_PORT` / `MYSQL_USER` / `MYSQL_PASSWORD` / `MYSQL_DATABASE` |
| 检索接口令牌 | `ai/.env` 与后端 `application.yml` | `RAG_API_TOKEN` 与 `fitness.ai.rag-token` 必须一致；两边都留空则不校验 |
| 召回与精排条数 | `ai/.env` | `RAG_RECALL_K=10`、`RAG_RERANK_K=5`，`RAG_RERANK_ENABLED` 可整体关闭精排 |
| 知识库切块参数 | `ai/.env` | `RAG_CHUNK_SIZE=320`、`RAG_CHUNK_OVERLAP=40` |
| 召回最低分 | `ai/.env` | `RAG_MIN_SCORE=0.30` |
| 向量模型路径 | `ai/.env` | `EMBED_MODEL_PATH`，默认 `ai/models/bge-small-zh-v1.5` |
| 精排模型路径 | `ai/.env` | `RAG_RERANK_MODEL`，默认 `ai/models/bge-reranker-base` |

## 降级策略

| 依赖 | 不可用时的行为 |
|---|---|
| MySQL 知识库 | 向量不可用时回退关键词检索；关键词兜底需标题命中或至少 2 个查询二元组，仍无命中返回空来源并标记 `no-evidence` |
| bge-reranker | 跳过精排，保留原始召回顺序 |
| 大模型（LLM） | 使用模板生成回答，返回 `engine=template-rag-v1` |
| RabbitMQ | 异步问答接口降级为同步执行 |
| Dify | 回退本地 RAG |
| OCR 依赖或引擎 | 报告仍可归档，状态标记为 `FAILED`，可稍后重试识别；OCR 仅支持图片，PDF 在上传阶段即被拒绝，需先转成图片 |

> 问答验收计数：`GET /metrics/qa` 返回 answers / llm_ok / retried / retry_ok / guard_rejected / template_fallback / no_evidence，进程内累计，重启清零。

## 计算口径与参数来源

代码里的公式和阈值，取值与出处记在这里。

### 热量与营养素（`DietServiceImpl`）

| 项目 | 取值 | 出处 |
|---|---|---|
| 基础代谢 | `10×体重 + 6.25×身高 − 5×年龄 + (男 5 / 女 −161)` | Mifflin-St Jeor |
| 日常消耗 | BMR × 1.375 | 轻度活动系数，1.2 / 1.375 / 1.55 / 1.725 |
| 目标热量 | 减脂 −400、增肌 +300、维持 0 kcal/天 | 经验，对应每周约 0.3–0.4 kg |
| 热量下限 | 1200 kcal | 经验 |
| 蛋白质 | 1.8 / 2.0 / 1.5 g/kg（减脂 / 增肌 / 维持） | 运动营养常见区间 1.6–2.2 g/kg |
| 脂肪 | 目标热量 × 25% ÷ 9 | Atwater 系数：脂肪 9、蛋白与碳水 4 kcal/g |
| 碳水 | 剩余热量 ÷ 4 | 同上 |
| 无健康档案 | 2000 kcal、蛋白 75 g、碳水 250 g、脂肪 56 g | 通用成人参考值 |
| 摄入提示 | 热量、脂肪、碳水超目标；蛋白低于目标 60% | 经验 |
| 推荐容差 | 单餐热量上限 1.15 倍、下限 0.8 倍 | 经验 |

### 运动消耗（`SportServiceImpl`）

按 `kcal = MET × 3.5 × 体重(kg) ÷ 200 × 分钟` 计算，其中 1 MET = 3.5 ml O₂/(kg·min)（ACSM）。MET 表 16 项取自 Compendium of Physical Activities 的对应强度代表值，例如快走 3.8、慢跑 7.0、跑步 8.3、跳绳 11.0。健康档案没填体重时按 60 kg 算，返回说明里会提示是估算值。

### 检索与问答（`ai/app/*_params.py`）

这些参数都在 `*_params.py` 里，每项带 `source` 和 `evidence`（literature / guideline / project），`test_*_params.py` 锁值，改了测试会失败。

| 参数 | 取值 |
|---|---|
| `RAG_RECALL_K` / `RAG_RERANK_K` | 10 / 5 |
| `RAG_MIN_SCORE` | 0.30（bge 余弦相似度） |
| `RAG_CHUNK_SIZE` / `RAG_CHUNK_OVERLAP` | 320 / 40 字 |
| 关键词兜底 | 标题命中，或至少 2 个查询二元组 |
| 回答长度 | 问答 700 字，报告解读 900 字 |
| 心率区间 | (220 − 年龄) × 60%–75% |

### 上传与文本限制

- 体检报告：JPG / PNG，≤10 MB，PDF 需先转图片
- 其他图片：jpg / jpeg / png / webp / gif / bmp，≤20 MB
- 报告解读文本：≤65536 字

## 测试与评测

```bash
# 后端单元测试
cd backend && mvnw.cmd test

# AI 服务单元测试
python -m unittest discover -s ai/tests

# 在线检索评测（需 MySQL 与向量模型可用），结果追加到 ai/tests/retrieval_history.jsonl
python ai/tests/eval_retrieval.py

# 前端构建
cd frontend && npm run build
```

## 说明

本项目为毕业设计作品，仅供学习交流使用。
