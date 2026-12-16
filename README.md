# 健身健康管理系统（Fitness System）

一个前后端分离的健身健康管理平台：用户可以管理健康档案与运动饮食记录、上传体检报告并获取 AI 解读、通过 RAG + 大模型获得个性化训练方案与健康问答，同时提供数据统计、社区交流、好友私聊与资讯浏览。

## 技术栈

| 模块 | 技术 | 目录 |
|---|---|---|
| 后端 | Spring Boot 3.3.4 · Java 17 · MyBatis-Plus 3.5.6 · JWT · RabbitMQ · WebClient | `backend/` |
| 前端 | Vue 3 · Vite 5 · Element Plus · ECharts · Vue Router | `frontend/` |
| AI 服务 | Python · FastAPI · bge-small-zh-v1.5 · bge-reranker-base · MySQL 知识库 · DeepSeek / Dify | `ai/` |

## 功能概览

### 用户与健康

- 注册登录、JWT 鉴权、管理后台权限隔离
- 健康档案（年龄、身高、体重、体脂、疾病、忌口、过敏、旧伤）
- 健康数据趋势图、运动记录、饮食记录、食物库检索
- 数据统计看板（体重体脂趋势、热量收支、三大营养素）

### AI 能力

- AI 饮食 / 运动方案生成，支持一键采纳为当日记录
- 健康问答：同步接口 + RabbitMQ 异步任务（失败自动进入死信队列）
- RAG 检索链路：MySQL 向量召回 → bge-reranker 精排 → 拼 Prompt → LLM 生成
- 体检报告上传、OCR 识别、AI 解读与解读历史留档
- 多轮会话（Dify Chatflow 可选，调用失败自动回退本地 RAG）
- 知识库管理：文档上传、自动切块、向量入库、切块查看与删除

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
│   └── sql/                       # 数据库脚本（step1 ~ step12）
├── frontend/                      # Vue 3 前端（开发端口 5173）
│   └── src/
│       ├── api/                   # 接口封装
│       ├── layout/                # 主框架布局
│       ├── router/
│       ├── utils/                 # request、时间格式化等
│       └── views/                 # 页面
└── ai/                            # Python AI 服务（端口 8000）
    ├── app/                       # FastAPI 入口、RAG、知识库、rerank、LLM
    ├── data/                      # 静态向量索引缓存（可由代码重建）
    └── models/                    # 本地模型（不入库，见下方说明）
```

## 环境要求

- JDK 17（`pom.xml` 中 `java.version=17`）
- Maven 3.8+（或直接使用项目自带的 `mvnw`）
- MySQL 8.0
- Node.js 16+
- Python 3.10+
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
schema_update.sql      -- 好友关系、好友申请、私聊消息、报告解读历史
ai_task.sql            -- AI 异步问答任务表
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
copy .env.example .env          # 填入 LLM_API_KEY 与 MySQL 密码
python -m uvicorn app.main:app --host 127.0.0.1 --port 8000
```

> **模型说明**：`bge-small-zh-v1.5`（向量，512 维）与 `bge-reranker-base`（精排）体积较大，未纳入版本库。
> 请从 HuggingFace 下载后分别放到 `ai/models/bge-small-zh-v1.5/` 和 `ai/models/bge-reranker-base/`。
> 缺少向量模型时 AI 计划与问答接口不可用；缺少精排模型会自动跳过 rerank，不影响主流程。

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
| 数据库连接 | `backend/src/main/resources/application.yml` | 本地开发默认 `root/123456`，部署时请修改 |
| JWT 密钥与有效期 | `backend/src/main/resources/application.yml` | `jwt.secret` / `jwt.expire` |
| AI 服务地址 | `backend/src/main/resources/application.yml` | `ai.server.url`，默认 `http://127.0.0.1:8000` |
| Dify API Key | 环境变量 `DIFY_API_KEY` | 留空则只用本地 RAG |
| RabbitMQ | `backend/src/main/resources/application.yml` | 未启动时异步问答降级为同步执行 |
| 上传目录 | `fitness.upload-dir` | 默认 `D:/fitness_upload/`，可用环境变量覆盖 |
| LLM 密钥 | `ai/.env` | `LLM_API_KEY`，**不要提交到仓库** |
| AI 数据库 | `ai/.env` | `MYSQL_HOST` / `MYSQL_PORT` / `MYSQL_USER` / `MYSQL_PASSWORD` / `MYSQL_DATABASE` |
| 召回与精排条数 | `ai/.env` | `RAG_RECALL_K=10`、`RAG_RERANK_K=5` |
| 知识库切块参数 | `ai/.env` | `RAG_DB_CHUNK_SIZE=320`、`RAG_DB_CHUNK_OVERLAP=50` |
| 召回最低分 | `ai/.env` | `RAG_DB_MIN_SCORE=0.30` |

## 降级策略

| 依赖 | 不可用时的行为 |
|---|---|
| MySQL 知识库 | 回退内置静态知识，再回退关键词检索 |
| bge-reranker | 跳过精排，保留原始召回顺序 |
| 大模型（LLM） | 使用模板生成回答，返回 `engine=template-rag-v1` |
| RabbitMQ | 异步问答接口降级为同步执行 |
| Dify | 回退本地 RAG |
| OCR 服务 | 报告仍可归档，状态标记为 `FAILED`，可稍后重试识别 |

## 说明

本项目为毕业设计作品，仅供学习交流使用。
