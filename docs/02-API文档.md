# 考研数学智能刷题平台 · API 文档

| 项目 | 内容 |
|---|---|
| 版本 | v1.3（题源源格式导入契约定版） |
| 日期 | 2026-12-22（v1.2 / v1.3 修订 2026-12-23） |
| 关联文档 | `docs/01-系统设计文档.md` v1.5、`docs/03-UI原型/` v1.0 |
| 适用端 | Vue3 Web 端（PC 为主 + 移动响应式） |
| 服务 | `app`（SpringBoot 3.x, 8080） / `ai`（FastAPI, 8000），由 Nginx 分流 |

---

## 0. 范围与通用约定

### 0.1 服务与 Base URL

| 前缀 | 目标 | 说明 |
|---|---|---|
| `/api/` | `app:8080` | 业务接口：认证、题库、作答、判分、学情、计划、管理后台 |
| `/api/ai/` | `ai:8000` | AI 服务：答疑、计划草案、导出、记忆、评估 |
| `/api/internal/` | **对外 deny** | 仅容器网络内可达，用于服务间调用（见 §6） |
| `/` | 静态 `frontend/dist` | 前端资源 |

- 生产环境统一 HTTPS（Nginx 终止 TLS 1.2+，HSTS）；dev 用 `http://localhost`。
- 所有请求/响应 `Content-Type: application/json; charset=utf-8`，SSE 例外（`text/event-stream`）。
- 路径、参数名用 `lowerCamelCase`；枚举全部大写下划线；时间统一 `ISO 8601`（`2026-12-22T21:30:00+08:00`），日期 `yyyy-MM-dd`。
- **版本策略**：MVP 不在路径加 `/v1`；破坏性变更通过新字段 + 旧字段兼容期，正式版再引入 `/v1`。

### 0.2 HTTP 方法语义

| 方法 | 语义 | 幂等 |
|---|---|---|
| `GET` | 查询，无副作用 | 是 |
| `POST` | 创建 / 触发动作 / 复杂查询 | 否（除显式幂等键） |
| `PUT` | 全量替换（或幂等更新） | 是 |
| `DELETE` | 删除 | 是 |

### 0.3 本版范围与不含项

**包含**：认证、档案、考点图谱、题库与题号墙、作答判分（含 **v1.2 大题 B+C+D 分步判分**）、错题与复习、掌握度与周报、学习计划、可解释推荐、评估运行、管理后台导入、全部 AI 接口、SSE 协议、内部契约、Nginx 配置，**以及 v1.1 新增的 §3.12~3.16 五组扩展功能接口**（整卷限时模考、真题考点热力图、公式速查、题单/二刷、学情导出），**以及 v1.3 定版的 §3.10 题源源格式导入契约**（唯一录入输入为 `数学X_YYYY.json`）。

**本版不含**：

| 状态 | 项 | 处理 |
|---|---|---|
| 待定 | 草稿演算与解析对照（含平板笔迹上传、能力检测、`scratch_pad`） | 不进接口清单，要做时与图片上传辅助入口一起补 |
| 未圈定 | 番茄钟 / 考试倒计时、工程交付层（OpenAPI 在线文档、Testcontainers、CI/CD、压测报告） | 用户圈定后追加新版本，不阻塞阶段三 |
| 不做 | 支付/会员、社交/拼团/排行榜、IM、多租户、直播视频课体系 | 见系统设计文档 §1.3 |

> v1.1 五组扩展功能全部由 `app`（SpringBoot）提供，**不调用 AI 服务、不计 `ai:quota`、不新增容器**，DDL 见系统设计文档 §4.3.7。
>
> **命名消歧**：`POST /api/ai/export`（§4.4）是智能体把**单个知识点/题目**的做题步骤与笔记导出为卡片，走 LLM、计配额；`POST /api/export/tasks`（§3.16）是把**用户学情数据**批量导出为 PDF/CSV 的确定性异步任务，零 LLM、不计配额。两者互不依赖。

---

## 1. 认证与授权

### 1.1 机制

| 项 | 约定 |
|---|---|
| 签发 | SpringBoot 签发 JWT **HS256**；`access` 2h，`refresh` 7d，「记住我」30d |
| 共享 secret | `app` 与 `ai` 注入同一 `JWT_SECRET`，Python 侧 PyJWT 本地校验，**不做 introspect 往返** |
| 传递 | `Authorization: Bearer <access_token>`；refresh token 走 `httpOnly + Secure + SameSite=Lax` Cookie，**不进 localStorage** |
| 登出 | `jwt:deny:{jti}` 黑名单，双服务均校验；有效期至 token 自然过期 |
| 验证码 | Redis `vc:email:{email}`，5 分钟过期，同邮箱 60s 限发，连续错误 5 次锁定 10 分钟 |
| redirect | 登录 `redirect` 参数**必须白名单校验**（仅站内相对路径），防开放重定向 |

### 1.2 权限矩阵

| 角色 | 可访问 |
|---|---|
| 匿名 | `/api/auth/**`、`GET /api/kp/tree`（只读缓存）、`/api/ai/health` |
| `USER` | 所有 `/api/**` 业务接口与 `/api/ai/**`（受配额约束） |
| `ADMIN` | 额外 `/api/admin/**`、`GET /api/ai/eval/runs`、`/eval` 仪表盘数据 |
| 内部 | `/api/internal/**`，需附加 `X-Internal-Token`，Nginx 对外 `deny all` |

### 1.3 鉴权失败

统一返回 `401`（未认证/过期/黑名单）或 `403`（角色不足/资源越权），错误码见 §2.4。**所有资源 id（`question_id` / `kp_id` / `session_id` / `plan_id`）必须校验归属**，`user_id` 一律从 JWT 取，不接受客户端传入（MyBatis-Plus 拦截器统一注入）。

---

## 2. 统一数据格式与错误码

### 2.1 响应包装

所有非 SSE、非文件下载接口统一返回：

```json
{
  "code": 0,
  "message": "ok",
  "data": { },
  "traceId": "a1b2c3d4e5f6"
}
```

- `code = 0` 表示成功；非 0 为业务错误码（与 HTTP 状态码可同时存在）。
- `traceId` 贯穿 `app` → `ai` → LangSmith trace，日志排障用。
- 失败时 `data` 为 `null` 或错误详情对象。

### 2.2 分页

请求：`?page=1&size=20&sort=createdAt,desc`（`page` 从 1 开始，`size` 上限 100）。

```json
{
  "code": 0,
  "data": {
    "list": [],
    "total": 128,
    "page": 1,
    "size": 20,
    "pages": 7
  }
}
```

### 2.3 枚举字典（全局）

| 字段 | 取值 |
|---|---|
| `examType` | `NUM1` / `NUM2` / `NUM3` |
| `applicableExams` | 位掩码 `1`=NUM1 `2`=NUM2 `4`=NUM3，`7`=三科共有 |
| `qType` | `1` 选择 / `2` 填空 / `3` 解答·证明 |
| `selfRate`（分步自评） | `OK` / `STUCK` / `UNKNOWN`（v1.2） |
| `selfRating`（整题自评） | `1` 会 / `2` 卡步骤 / `3` 不会 |
| `wrongType` | `CONCEPT` / `COMPUTE` / `CARELESS` / `DECAYED` |
| `hypothesis` | `PREREQUISITE_GAP` / `CONCEPT_MISUNDERSTAND` / `METHOD_MISMATCH` / `COMPUTE_SLIP` / `DECAYED` |
| `taskType` | `KP_STUDY` / `VARIANT_DRILL` / `REVIEW` / `MOCK` |
| `eventType` | `WRONG_ANSWER` / `MASTERY_DECAY` / `PLAN_OVERDUE` / `REVIEW_DUE` / `DIAGNOSTIC_DONE` |
| `entryPoint` | `PRACTICE` / `KP_TREE` / `WRONG_BOOK` / `PLAN` / `CHAT` |
| `guideRound` | `0/1/2/3`（三轮苏格拉底引导） |
| `role` / `status` | `USER`/`ADMIN`；`PENDING`/`CONFIRMED`/`REJECTED` |
| `nextAction` | `EXPLAIN_KP_THEN_VARIANT` / `STEP_DRILL` / `ANTI_FORGET_REVIEW` / `NEXT_DIFFICULTY` |
| `mockStatus`（v1.1） | `ONGOING` / `SUBMITTED` / `EXPIRED` |
| `flagType`（v1.1） | `FAVORITE` / `REDO` / `MISSED` |
| `exportKind` / `exportStatus`（v1.1） | `WRONG_BOOK_PDF` / `MASTERY_CSV` / `REPORT_PDF`；`PENDING` / `RUNNING` / `DONE` / `FAILED` / `EXPIRED` |
| `formulaCategory`（v1.1） | `LIMIT` / `DERIVATIVE` / `INTEGRAL` / `SERIES` / `MATRIX` / `PROB` / `OTHER` |

### 2.4 错误码表

| 段 | 码 | HTTP | 含义 |
|---|---|---|---|
| 通用 | `0` | 200 | 成功 |
| 通用 | `1001` | 400 | 参数校验失败（`data` 附字段级错误） |
| 通用 | `1002` | 404 | 资源不存在 |
| 通用 | `1003` | 409 | 状态冲突 / 幂等键重复 |
| 通用 | `1004` | 429 | 触发限流 |
| 通用 | `1500` | 500 | 服务内部错误 |
| 认证 | `2001` | 401 | 未登录 / token 缺失 |
| 认证 | `2002` | 401 | token 过期或无效 |
| 认证 | `2003` | 401 | 已在登出黑名单 |
| 认证 | `2004` | 403 | 角色不足 |
| 认证 | `2005` | 403 | 资源越权 |
| 认证 | `2011` | 400 | 验证码错误 / 过期 |
| 认证 | `2012` | 429 | 验证码发送过频 |
| 认证 | `2013` | 423 | 连续错误锁定 |
| 认证 | `2014` | 503 | **v1.2** 邮件通道发送失败（60s 后可重发） |
| 题库 | `3001` | 404 | 题目不存在 |
| 题库 | `3002` | 400 | 该考点不属于当前 `examType` 大纲 |
| 题库 | `3003` | 409 | `sourceCode` 重复（导入去重） |
| 题库 | `3004` | 404/403 | **v1.1** 题单不存在或越权访问他人 `listId` |
| 题库 | `3005` | 409 | **v1.1** 题单条目超上限（默认 200） |
| 作答 | `4001` | 400 | `step_results` 结构非法 / `seq` 越界 |
| 作答 | `4002` | 400 | 关键结论 LaTeX 解析失败 |
| 作答 | `4003` | 409 | 重复提交（幂等键命中但内容不一致） |
| 作答 | `4004` | 409 | **v1.1→v1.2 拆码** 模考**超过服务端限时**（`now > startedAt + durationSec`） |
| 作答 | `4005` | 404 | **v1.1** 模考场次不存在 / 未开始 |
| 作答 | `4006` | 409 | **v1.2 拆码** 模考状态非法（已交卷 / 已过期 / 非 `RUNNING`） |
| 作答 | `4007` | 403 | **v1.2** 模考进行中请求答案/解析被服务端屏蔽 |
| 通用 | `1005` | 429 | **v1.1→v1.2 拆码** 导出过于频繁（日限 5 次） |
| 通用 | `1006` | 400 | **v1.2 拆码** 导出格式 / `kind` 不支持 |
| 题库 | `3006` | 409 | **v1.2** 答案更正版本冲突（`answer_version` 已变，请刷新） |
| 题库 | `3007` | 422 | **v1.3** 题源源格式校验失败 / 必补项缺失（响应带 `pending` 明细） |
| 计划 | `5001` | 409 | 计划版本已变更，请刷新 |
| 计划 | `5002` | 400 | 草案不存在或已确认 |
| AI | `6001` | 200 | **分级拒答**（相似度 < τ=0.45，非 HTTP 错误） |
| AI | `6002` | 429 | AI 日配额耗尽 |
| AI | `6003` | 503 | AI 服务不可用（**降级**到规则模板） |
| AI | `6004` | 400 | 引导轮次超限 / 非学科范围提问 |
| AI | `6005` | 422 | 导出引用校验未通过（无来源支撑的句子被拦截） |
| 配额 | `7001` | 429 | IP 兜底限流 |
| 内部/评估 | `8001` | 403 | 内部 token 无效 |
| 内部/评估 | `8002` | 404 | `eval_run` 不存在 |

**HTTP 状态码**：`200` 成功、`201` 创建、`400` 参数、`401`/`403` 鉴权、`404` 不存在、`409` 冲突、`422` 语义校验失败、`429` 限流、`500` 内部错误、`503` 依赖不可用。SSE 流内错误以事件下发，不改变已建立的 200 连接。

### 2.5 LaTeX 与 JSON 字段约定

- 题干/解析/公式字段为 **LaTeX 文本**（`stem` / `answer` / `analysis` / `keyExpr` / `latex`），前端 KaTeX 渲染；JSON 中的反斜杠需转义（`\\lim`）。
- 结构化 JSON 字段在 MySQL 里以 `JSON` / `TEXT` 存储，应用层 Jackson / Pydantic 序列化；**不引入 TypeHandler**。
- `sourceCode` 规范 `2024-num1-Q17`，是真题溯源与引用角标的唯一编号。

---

## 3. SpringBoot 业务服务接口（`/api/`）

### 3.1 认证 `/api/auth`

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| `POST` | `/api/auth/code` | 匿名 | 发送邮箱验证码 |
| `POST` | `/api/auth/register` | 匿名 | 注册并初始化 `user_profile` |
| `POST` | `/api/auth/login` | 匿名 | 登录（支持 `redirect` 白名单） |
| `POST` | `/api/auth/refresh` | Cookie | 刷新 access token |
| `POST` | `/api/auth/logout` | USER | 写 `jwt:deny:{jti}` |
| `GET` | `/api/auth/me` | USER | 当前用户信息 + 档案摘要 |

```http
POST /api/auth/login
Content-Type: application/json

{"email":"a@b.com","password":"...","captcha":"483920","rememberMe":false,"redirect":"/study-room"}
```

```json
{
  "code": 0,
  "data": {
    "accessToken": "eyJ...",
    "expiresIn": 7200,
    "user": {"id": 1001, "nickname": "考生A", "role": "USER"},
    "profile": {"examType": "NUM1", "targetScore": 120, "examDate": "2027-12-20", "diagnoseDone": false},
    "redirect": "/study-room"
  }
}
```

### 3.2 用户档案 `/api/profile`

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/profile` | 取档案（examType / targetScore / examDate / dailyMinutes / currentStage / diagnoseDone） |
| `PUT` | `/api/profile` | 更新档案，改 `examType` 会触发图谱与题库过滤重算 |
| `POST` | `/api/profile/diagnose` | **四选一新手诊断分流**入口，提交结果并生成首次学习路径 |

`PUT /api/profile` 请求体：`{"examType":"NUM2","targetScore":110,"examDate":"2027-12-20","dailyMinutes":120,"currentStage":"BASE"}`。

### 3.3 考点图谱 `/api/kp`

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/kp/tree?examType=NUM1` | **专题手风琴**数据源，按 `applicable_exams & mask` 过滤 |
| `GET` | `/api/kp/{id}` | 考点详情（含 `examFrequency` / `difficultyAvg` / `summary`） |
| `GET` | `/api/kp/{id}/ancestors?maxDepth=3` | **v1.1 前置依赖补漏**：沿 `kp_closure` 上溯，返回各祖先 `p` 值 |
| `GET` | `/api/kp/frequency?examType=NUM1` | 考频/难度标注数据，供手风琴与雷达图 |

`GET /api/kp/tree` 响应片段（缓存 `cache:kp:tree:{examType}` 1h）：

```json
{
  "code": 0,
  "data": [{
    "id": 31, "name": "函数、极限、连续", "level": 2,
    "examFrequency": 22.00, "difficultyAvg": 0.62, "applicableExams": 7,
    "children": [{"id": 312, "name": "等价无穷小", "level": 3,
                  "examFrequency": 16.00, "applicableExams": 5}]
  }]
}
```

### 3.4 题库与题号墙 `/api/questions` `/api/papers`

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/questions` | 题目列表，支持 `kpId / examType / year / qType / difficulty / page / size` |
| `GET` | `/api/questions/{id}` | 题目详情（题干、答案、原创分步解析、tags、media） |
| `GET` | `/api/papers?examType=NUM1` | 试卷组列表（`2024 数学一 真题`） |
| `GET` | `/api/papers/{id}/grid` | **题号墙**格子数据，含「显示题号 / 显示难度 / 我刷的题」三开关所需标记 |
| `GET` | `/api/questions/{id}/media` | 「一题多讲」配图/视频/多解析资源（`source_note` 版权留痕） |
| `GET` | `/api/questions/{id}?hideAnswer=true` | **v1.1** 二刷「遮住答案重做」，同一详情接口但剔除 `answer` / `analysis`，见 §3.15 |

`GET /api/questions/{id}` 响应关键字段：

```json
{
  "code": 0,
  "data": {
    "id": 20240017, "sourceCode": "2024-num1-Q17", "examType": "NUM1",
    "year": 2024, "qNo": 17, "qType": 3,
    "stem": "求极限 $\\lim_{x\\to 0}\\frac{\\sin x}{x}$ ...",
    "answer": "1",
    "analysis": {
      "source": "ORIGINAL",
      "steps": [
        {"seq": 1, "action": "判别类型并化为标准形式", "rationale": "为何这样变形",
         "latex": "...", "keyExpression": "\\lim_{x\\to0}\\frac{\\sin x}{x}=1", "expectedMs": 60000},
        {"seq": 2, "action": "应用夹逼定理", "rationale": "...",
         "latex": "...", "keyExpression": "1", "expectedMs": 90000}
      ],
      "pitfalls": ["易误用等价无穷小的条件"], "template": "母题解法模板"
    },
    "tags": {"difficulty": 0.62, "solutionTemplate": "...", "pitfalls": [], "diagnosticFor": null},
    "kpIds": [312, 301], "difficulty": 0.62, "imgUrl": null
  }
}
```

> **`analysis.steps[].keyExpression` 是 v1.2 大题判分的校验基准，导入时人工预标，不由 LLM 现场生成。**

`GET /api/papers/{id}/grid` 响应片段：

```json
{
  "code": 0,
  "data": {
    "paperId": 202401, "name": "2024 数学一 真题", "qCount": 22,
    "cells": [{"qNo": 17, "questionId": 20240017, "qType": 3,
               "difficulty": 0.62, "attempted": true, "correct": false, "inWrongBook": true}]
  }
}
```

### 3.5 作答与判分 `/api/attempts` ★（v1.2 核心契约）

**唯一判分入口**。一次请求完成：规则判分 / 分步确定性校验 → 错因归类 → BKT 掌握度更新 → `nextAction()` 决策 → 写 `attempt` → 返回动作摘要。**整条链不经过 LLM**。

`POST /api/attempts`，权限 `USER`，幂等键 `X-Idempotency-Key`。

**幂等契约表（v1.2，修评审意见 5）** —— 重复作答会写两次 `attempt`、把一次观测喂成两次 BKT 更新，直接污染掌握度，必须按下表定死：

| 项 | 约定 |
|---|---|
| 键作用域 | `userId + questionId + X-Idempotency-Key`，**不同用户/不同题目互不干扰**；前端按「一次作答会话」生成 UUID，同一题重做必须换新 key |
| 存储 | Redis `idem:attempt:{uid}:{qid}:{key}` → `{attemptId, responseJson, contentHash}`，`SETNX` 原子抢占 |
| TTL | **3 秒**（仅防网络重发/双击，不是业务去重）；到期自动删除，不留长期状态 |
| 首次请求 | `SETNX` 成功 → 正常判分链路，落 `attempt` / 更新 `mastery` 后回填 `responseJson` |
| 命中且 `contentHash` 一致 | 返回 **HTTP 200 + 首次完整 `data`**（不是 409、不是空体），响应头带 `X-Idempotent-Replay: true`；**不再写 `attempt`、不再更新 `mastery`** |
| 命中且内容不一致 | `4003`（`contentHash` 取关键判分字段的规范化哈希：`answer` / `stepResults` / `selfRating` / `stuckStepNo`） |
| 3s 之后同 key 再来 | key 已过期，按**新作答**处理（生成新 `attemptId`、正常更新 `mastery`）；这是有意的「同题二刷」语义，二刷率单独统计 |
| 并发 | `SETNX` 未抢到的请求轮询首次结果最多 500ms，超时返回 `1003` 让前端重试，不产生半条 `attempt` |
| 与二刷关系 | 二刷走 `GET /api/questions/{id}?hideAnswer=true` + **新 key**，不复用旧 key；模考逐题暂存用 `PUT .../answers` 独立幂等，不走此契约 |

#### 3.5.1 客观题（选择 / 填空 `qType=1|2`）

```http
POST /api/attempts
Authorization: Bearer <token>
X-Idempotency-Key: 9f3c... 

{
  "questionId": 20240001,
  "answer": "B",
  "costMs": 42000,
  "selfRating": null,
  "entryPoint": "PRACTICE"
}
```

#### 3.5.2 大题（解答 / 证明 `qType=3`，B+C+D）

```http
POST /api/attempts
Authorization: Bearer <token>
X-Idempotency-Key: a71d...

{
  "questionId": 20240017,
  "costMs": 318000,
  "selfRating": 2,
  "entryPoint": "PRACTICE",
  "stepResults": [
    {"seq": 1, "selfRate": "OK",      "keyExpr": "\\lim_{x\\to0}\\frac{\\sin x}{x}=1"},
    {"seq": 2, "selfRate": "STUCK",   "keyExpr": null},
    {"seq": 3, "selfRate": "UNKNOWN", "keyExpr": null}
  ],
  "stuckStepNo": 2,
  "uploadRef": null
}
```

| 请求字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `questionId` | long | 是 | 题目 id |
| `answer` | string | 客观题必填 | 与 `question.answer` 规则比对 |
| `costMs` | int | 是 | 作答耗时，参与 `COMPUTE` / `CARELESS` 错因判定 |
| `selfRating` | int | 大题必填 | `1` 会 / `2` 卡步骤 / `3` 不会 |
| `stepResults[]` | array | 大题必填 | `seq` 必须存在于 `analysis.steps`；`selfRate` 三档；`keyExpr` 选填 LaTeX |
| `stuckStepNo` | int | 否 | 卡住的步骤序号，服务端以 `stepResults` 首个非 `OK` 校正 |
| `uploadRef` | string | 否 | **可选辅助**：纸上演算图片引用，仅供 AI 定位卡点，**不参与判分** |
| `entryPoint` | enum | 是 | 埋点用 |

> **`verified` 字段由服务端写回，客户端传值一律忽略**；`correct` 不接受客户端传入。

#### 3.5.3 判分规则（服务端，零 LLM）

| 题型 | 判定 | `correct` | 掌握度观测 |
|---|---|---|---|
| `qType=1/2` | 规则比对 `question.answer`（唯一真源） | `1` / `0` | 二值 |
| `qType=3` | `keyExpr` 与预标 `keyExpression` 符号等价（SymPy `simplify(a-b)==0` 或规范化比对） | `NULL` | `stepPassRate >= θ(0.80)` 折成一次观测 |

- `stepPassRate = verifiedOk 步数 / steps.size()`，写 `attempt.step_pass_rate`。
- `stuckStepNo` 写 `attempt.stuck_step_no`，供「这步没懂」入口与错因归因复用。
- `keyExpr` 解析失败不判错，仅记 `verified=null`（避免 LaTeX 语法问题误伤）。
- **只比对人工预标的关键表达式**，不接受整段自由推导的等价判定（SymPy 在 `+C`、定义域、多解上有边界）。
- 同考点掌握度用 `MasteryEngine.update()`（BKT + 艾宾浩斯衰减）更新，LLM 不参与。

#### 3.5.4 响应（两种题型同一结构）

```json
{
  "code": 0,
  "message": "ok",
  "data": {
    "attemptId": 98231,
    "questionId": 20240017,
    "correct": null,
    "stepPassRate": 0.333,
    "stuckStepNo": 2,
    "stepResults": [
      {"seq": 1, "selfRate": "OK",      "keyExpr": "...", "verified": true},
      {"seq": 2, "selfRate": "STUCK",   "keyExpr": null,  "verified": null},
      {"seq": 3, "selfRate": "UNKNOWN", "keyExpr": null,  "verified": null}
    ],
    "wrongType": "CONCEPT",
    "nextAction": "STEP_DRILL",
    "mastery": {"kpId": 312, "pBefore": 0.7200, "pAfter": 0.4150, "level": 2},
    "actionSummary": ["已加入错题本", "已排入 3 天后复习", "已生成 2 道变式题"],
    "askAgentPayload": {
      "questionId": 20240017, "kpId": 312, "attemptId": 98231,
      "stuckStepNo": 2, "stepPassRate": 0.333,
      "entryPoint": "PRACTICE"
    }
  },
  "traceId": "a1b2c3d4e5f6"
}
```

`askAgentPayload` 是给前端「问智能体」按钮的最小载荷——**前端只传 ids，服务端 `context_build` 补全学情**，防止伪造学情或答案（对应 §3.6.4）。

#### 3.5.5 相关接口

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/attempts?questionId=` | 某题历史作答（含 `stepResults`），用于复盘 |
| `POST` | `/api/attempts/{id}/ask` | 等价于 `POST /api/ai/ask` 的快捷代理，Java 侧校验归属后转发 |

---

### 3.6 错题本与复习 `/api/wrong-book` `/api/review`

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/wrong-book?kpId=&cleared=&page=` | 错题列表，含 `wrongType` / `reviewCount` / `lastWrongAt` |
| `DELETE` | `/api/wrong-book/{id}` | 标记 `cleared`（软删除） |
| `GET` | `/api/review/today` | 今日抗遗忘复习任务（`review_schedule.due_at`） |
| `POST` | `/api/review/{id}/done` | 完成复习，推进 `stage`（第 1/3/7/15 天） |
| `GET` | `/api/review/schedule?kpId=` | 某考点的复习时间点 |

### 3.7 掌握度与学情报告 `/api/mastery` `/api/report`

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/mastery/radar` | 雷达图数据，各板块 `p` 值（**按 `examType` 过滤大纲**） |
| `GET` | `/api/mastery/kp/{id}` | 单考点掌握度、历史错因分布、复习阶段 |
| `GET` | `/api/report/weekly` | 周报（正确率、有效刷题量、掌握度净增、薄弱 Top5） |

### 3.8 学习计划 `/api/plan`

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/plan/today` | 今日任务（`plan_task`，含 `taskType` / `questionIds` / `estMinutes`） |
| `PUT` | `/api/plan/today` | 手动勾选/调整今日任务完成状态 |
| `POST` | `/api/plan/rebalance` | 手动触发每日重排（`@Scheduled` + Redis 锁 `lock:plan:rebalance:{uid}`） |
| `GET` | `/api/plan/drafts/{id}` | 取 AI 生成的计划草案（`plan_draft`） |
| `POST` | `/api/plan/drafts/{id}/confirm` | **interrupt 人工确认**后才写 `study_plan.version+1` |
| `GET` | `/api/plan/history` | 历史版本，用于版本对比 |

> 边界：**LLM 出草案、Java 落库与调度**。`/api/plan/drafts/{id}/confirm` 是唯一把草案写进正式表的入口。

### 3.9 可解释推荐 `/api/recommend`（v1.1）

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/recommend/reason?logId=` | 取 `recommend_log.reasonJson` 原值，前端模板渲染数值 |
| `POST` | `/api/recommend/reason/{logId}/adopt` | 回写采纳标记，支撑「推荐采纳率」 |

```json
{
  "code": 0,
  "data": {
    "logId": 7712, "action": "ANTI_FORGET_REVIEW", "kpId": 312, "kpName": "等价无穷小",
    "pBefore": 0.72, "pAfter": 0.41, "daysSinceReview": 9,
    "examFrequency": 16.00,
    "wrongTypeDist": {"CONCEPT": 1, "COMPUTE": 4},
    "ruleCode": "MASTERY_DECAY",
    "citations": ["2021-num1-Q17", "2018-num3-Q9"]
  }
}
```

**LLM 只转述文字、不得改写数值**；前端数值一律由模板渲染，`verify` 节点比对驳回。

### 3.10 管理后台 `/api/admin`（ADMIN）

| 方法 | 路径 | 说明 |
|---|---|---|
| `POST` | `/api/admin/questions/import` | **P0 最关键接口**：直接接收「单年份 + 单科类」**题源源格式 JSON**（`数学X_YYYY.json`），服务端做字段映射 / LaTeX 清洗 / 必补项校验，`sourceCode` 去重，`import_batch` 留痕 |
| `GET` | `/api/admin/import/batches` | 导入批次、错误日志与 `pending` 补录状态 |
| `PUT` | `/api/admin/questions/{id}/steps` | 人工维护 `analysis.steps` 与 `keyExpression`（v1.2 校验基准） |
| `POST` | `/api/admin/index/rebuild` | 触发 AI 服务离线重建 Qdrant 索引（`lock:index:ingest` 防并发） |
| `GET` | `/api/admin/health` | Actuator 汇总（DB/Redis/AI 服务连通性） |

#### 3.10.1 唯一题源输入（v1.3 定版）

**以后所有题库录入统一用这种源格式，不再走 PDF/OCR/Markdown 切题链路**；PDF 与真题册只作校对参照物。完整 schema、字段映射、校对规范与版权分层边界见 `docs/01-系统设计文档.md` §4.3.9。

请求体即源格式文件本身（示例为节选）：

```json
{
  "paper": "数学三",
  "year": 1990,
  "count": 22,
  "questions": [{
    "id": 1717, "index": 1, "type": "填空",
    "stem": "设 $y=\\lim_{x\\to0}\\frac{\\sin x}{x}$，则 $y=$ \\rule{1cm}{0.4pt}",
    "options": {},
    "answer": "$1$",
    "analysis": "...", "key_point": "...", "pitfalls": "...", "wrong_options": "...",
    "difficulty": 0
  }]
}
```

| 顶层 / 题级字段 | 校验 |
|---|---|
| `paper` | 中文科类映射 `数学一/二/三` → `NUM1/NUM2/NUM3`，无法映射 → `3007` |
| `year` / `count` | `count` 必须等于 `questions.length`；`index` 连续且在卷面题号范围内，否则 → `3007` |
| `type` | `选择/填空/解答/证明` → `qType` 1/2/3/3 |
| `stem` / `answer` / `analysis` | LaTeX 文本约定见 §2.5；空值 → `3007` |
| `difficulty = 0` | 视为无效值，置 NULL，不报错 |

**服务端自动映射与清洗**（只做结构转换，不产生新事实、不改写题干、不生成答案）：

| 平台字段 | 来源与规则 |
|---|---|
| `sourceCode` | `{year}-num{1/2/3}-Q{index}`，批内 + 跨批唯一性校验，重复 → `3003` |
| `examType` / `year` / `qNo` / `qType` | 由 `paper` / `year` / `index` / `type` 映射 |
| `stem` | `CRLF`→`LF`；`\rule{...}{...}` 换成 KaTeX 可渲染下划线；不支持的 LaTeX 命令拒绝导入并列出题号 |
| `answer` | 客观题剥外层 `$...$` 存纯值（`$1$`→`1`）供规则判分；主观题保留原文、不自动判分 |
| `analysis` | 全文存 `rawLatex`；`pitfalls` / `wrong_options` / `key_point` 分别进 `analysis.pitfalls` / `tags` / `analysis.keyExpressionCandidates`（**仅候选**） |
| `tags` | 组装 `options` / `difficulty` / `sourceFileId`（上游 `id` 仅留痕，不占主键）；`year < 2009` 打 `era: PRE_2009` |

转换后的**平台内部导入包**结构（`batchName + questions`，即旧版模板，服务端内部使用，无需另建模板文件）：

```json
{
  "batchName": "1990-num3",
  "questions": [{
    "sourceCode": "1990-num3-Q1", "examType": "NUM3", "year": 1990, "qNo": 1,
    "qType": 2, "score": 5, "stem": "...", "answer": "1",
    "analysis": {"source": "ORIGINAL", "rawLatex": "...", "steps": []},
    "tags": {"era": "PRE_2009", "sourceFileId": 1717},
    "kpPaths": ["math/calculus/limit/equiv_infinitesimal"]
  }]
}
```

#### 3.10.2 导入前必补项与 `3007`

源格式不携带以下信息，**导入前必须人工补录**（硬阻塞项按题补齐，软项可先留空）：

| 项 | 阻塞级别 | 缺失后果 |
|---|---|---|
| `kpPaths[]` | **硬阻塞** | 考点图谱、掌握度 BKT、考频、计划 ROI、Qdrant 元数据过滤全部失效；越纲考点另报 `3002` |
| `analysis.steps[].keyExpression`（`qType=3`） | **硬阻塞** | 大题 B+C+D 分步判分不可用；`keyExpression` 必须人工预标，不由 LLM 现场生成，`key_point` 只作候选 |
| `analysis.source` 版权确认 | **硬阻塞** | 合规红线：非本站原创的解析须自写或重述后才能标 `ORIGINAL` |
| `score` | 软阻塞（警告） | 允许 NULL，模考/热力图按 `q_type` 估算并带 `scoreEstimated=true`（§3.13、系统设计文档 §4.3.8） |
| `difficulty` | 软阻塞（警告） | 置 NULL，上线后由 `attempt` 实测正确率回填 |

**硬阻塞项缺失 → `3007`（HTTP 422），整批不落库**，响应带 `pending` 明细按题列出缺项；补齐后重新提交同一源格式文件。软阻塞项只告警并写入 `import_batch` 日志。

```json
{
  "code": 3007,
  "message": "题源源格式校验未通过 / 必补项缺失",
  "data": {
    "batchName": "1990-num3", "accepted": 0, "rejected": 22,
    "pending": {
      "hard": ["kpPaths", "analysis.steps[]（qType=3 共 12 题）", "analysis.source"],
      "soft": ["score", "difficulty（源值 0 已置空）"],
      "byQuestion": [{"sourceCode": "1990-num3-Q12", "missing": ["kpPaths", "analysis.steps[]"]}],
      "eraWarning": "year=1990 < 2009，标记 PRE_2009，不纳入考频统计、applicable_exams 匹配与计划 ROI"
    }
  }
}
```

#### 3.10.3 导入流程与去重

```
数学X_YYYY.json → 格式校验 + 自动映射/清洗 + 必补项校验（3007）
  → 人工补录 3 项硬阻塞（软项仅告警） → POST /api/admin/questions/import
  → question / question_kp / paper 落库 + import_batch 留痕（操作者、时间、错误日志）
  → POST /api/admin/index/rebuild → Qdrant 离线增量建索引
  → 页面标注「本站原创解析」+ source_code 溯源
```

- **去重**：`sourceCode` 唯一键，重复 → `3003`；`import_batch` 记录批次与操作者，供 §4.3.8 内容纠错闭环溯源。
- **校对是主工序**：逐题核对积分上下限/上下标、矩阵与分段函数、选项串位、**答案数值**；错答案会污染一批用户的 `correct` 与 `mastery`，更正走 `POST /api/admin/questions/{id}/correction`（版本 + 顺序回放重算），不直接改库。
- **年代口径**：首期题库按 2015–2026 先灌；`PRE_2009` 批次仅作历史真题展示，不进考频统计、大纲匹配与计划 ROI；最新一年回忆版须标注留待校对。
- **先跑 1 套卷**（约 22 题）验证字段与 KaTeX 渲染，再批量导入。

### 3.11 内部接口 `/api/internal/`（对外 deny，见 §6）

| 方法 | 路径 | 调用方 → 被调方 | 说明 |
|---|---|---|---|
| `GET` | `/api/internal/mastery-snapshot?userId=&kpId=` | `ai` → `app` | 学情快照，供 `context_build` |
| `POST` | `/api/internal/agent/feedback` | `ai` → `app` | 回流：错题 / 卡片 / 复习 / 计划任务 / 长期记忆 |
| `GET` | `/api/internal/questions/by-ids?ids=` | `ai` → `app` | 批量取标准答案与分步解析（引用溯源） |
| `GET` | `/api/internal/kp/closure?kpId=&maxDepth=3` | `ai` → `app` | 前置依赖补漏 |
| `POST` | `/api/internal/ai/events` | `app` → `ai` | **v1.1 事件触发**，见 §4.6 |

### 3.12 整卷限时模考 `/api/mock`（v1.1）

| 方法 | 路径 | 说明 |
|---|---|---|
| `POST` | `/api/mock/exams` | 开考，`{"paperId": 12}`；返回 `mockId` / `startedAt` / `durationSec` / `deadlineAt` / 题干列表（**不含答案与解析**） |
| `GET` | `/api/mock/exams/{mockId}` | 恢复现场：逐题 `answerSnapshot` + `remainingSec`，断线续答 |
| `PUT` | `/api/mock/exams/{mockId}/answers` | 单题自动暂存（幂等），`{questionId, answerSnapshot, stepResults, selfRating, costMs}` |
| `POST` | `/api/mock/exams/{mockId}/submit` | 交卷，返回 `objectiveScore` / `subjectiveRate` / `timeDist` / 分科类对比 |
| `GET` | `/api/mock/exams` | 我的模考历史（分页） |

响应示例（交卷）：

```json
{
  "code": 0,
  "data": {
    "mockId": 88, "status": "SUBMITTED",
    "objectiveScore": 62.0, "subjectiveRate": 0.60,
    "durationSec": 10800, "usedSec": 9720,
    "timeDist": [{"qNo": 1, "costMs": 180000}, {"qNo": 17, "costMs": 940000}],
    "bySubject": [{"name": "高等数学", "score": 38.0, "total": 60.0}]
  }
}
```

**规则**：计时以服务端 `startedAt + durationSec` 为准，前端时间仅作展示，超时提交 → `4004`；交卷用 `lock:mock:submit:{mockId}` 幂等；主观题沿用 §3.5 分步对照 + 三档自评，`mock_exam_item.correct` 为 NULL；**模考逐题只写 `mock_exam_item`，不写 `attempt`、不更新 `mastery`、不触发错因归因与回流**（避免整卷数据双计），复盘页另提供「按正常作答再记一次」入口；不做排名/榜单。

**服务端屏蔽规则（v1.2，修评审意见 4）** —— 限时模考成立的前提是「进行中拿不到答案」，前端隐藏不算数，必须在服务端按 `mock_exam.status` 拦截：

| 路径 | `RUNNING` 期间 | `SUBMITTED` 之后 |
|---|---|---|
| `POST /api/mock/exams` 返回题干列表 | 剔除 `answer` / `analysis` / `analysis.steps` | 不再返回题干列表 |
| `GET /api/mock/exams/{mockId}` 恢复现场 | 只回 `answerSnapshot`（用户自己暂存的）+ `remainingSec`，**不回标准答案/解析** | 返回完整复盘（含解析、得分、用时分布） |
| `GET /api/questions/{id}` 题目详情 | 若该 `questionId` 属于当前 `RUNNING` 场次 → `4007`，或直接剔除答案/解析 | 正常返回 |
| `GET /api/questions/{id}?hideAnswer=true` | 同上，且强制 `hideAnswer` 生效 | 正常返回 |
| `GET /api/papers/{id}/grid` 题号墙 | 格子状态只显示已答/未答，不显示 correctness | 正常 |

实现方式：`MockAnswerGuard`（MyBatis-Plus 拦截或 Service 层统一出口）按 `userId` 查 `status=RUNNING` 的场次，命中则在响应序列化前移除敏感字段；**Qdrant 与 AI 答疑同样受限**——`RUNNING` 期间对该场次题目发起 `/api/ai/chat` 直接返回 `4007`，防止绕过前端问智能体套答案。交卷事务提交后解锁。

**最小状态机（v1.2，修评审意见 12）**：

| 状态 | 进入条件 | 允许迁移 | 非法操作 → 错误码 |
|---|---|---|---|
| `RUNNING` | `POST /api/mock/exams` | → `SUBMITTED`（交卷）/ `EXPIRED`（服务端到时） | 重复开考同卷 → `4006` |
| `SUBMITTED` | `POST .../submit` 且未超时 | 终态 | 再次交卷 → `4006`（幂等命中则返回首次结果） |
| `EXPIRED` | `now > deadlineAt` 且未交卷 | 终态 | 超时后交卷 → `4004` |

`status` 由**服务端定时任务**推进（`EXPIRED` 不依赖前端请求），前端只展示 `remainingSec`。

### 3.13 真题考点热力图 `/api/stats`（v1.1）

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/stats/heatmap?examType=&yearFrom=&yearTo=&kpLevel=` | 年份 × 考点矩阵 + 分值气泡 |

```json
{
  "code": 0,
  "data": {
    "examType": "NUM1", "kpLevel": 3,
    "years": [2009, 2010, 2026],
    "kps": [{"kpId": 312, "name": "等价无穷小", "examFrequency": 4.5}],
    "cells": [{"year": 2024, "kpId": 312, "count": 2, "score": 10.0,
               "scoreEstimated": false,
               "questionIds": [20240017, 20240018]}]
  }
}
```

**规则**：由 `question.score`（卷面真值，按 `question_kp.weight` 分摊）× `question.year` 离线聚合，`exam_frequency` **只用于页面「历年平均分值」标注与 ROI 公式，不冒充单题分值**（v1.2 分值口径统一，见系统设计文档 §4.3.8）；`score=NULL` 的题按 `q_type` 默认分值估算并置 `scoreEstimated=true`，前端角标注明「估算」。结果缓存 `cache:heatmap:{examType}`，**在线只读缓存、不查明细表**；必须按 `examType` 分开算，`NUM2` 不返回概率/级数/曲线曲面积分考点（`3002`）；点格子跳 `GET /api/questions?kpId=&year=` 筛真题。零新增表、零 LLM。

### 3.14 公式定理速查 `/api/formulas`（v1.1）

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/formulas?examType=&category=&kpId=&keyword=` | 卡片列表（分页），返回 `latex` / `title` / `usageNote` / `applicableExams` |
| `GET` | `/api/formulas/{id}` | 详情 |
| `GET` | `/api/formulas/{id}/related-questions` | 一键跳该公式对应真题 |
| `POST` | `/api/admin/formulas` | ADMIN 维护卡片（本站原创，按本节字段单独维护；不走 §3.10 题源源格式） |

**规则**：`applicableExams` 位掩码过滤与大纲隔离一致；`latex` 由前端 KaTeX 渲染（§2.5 转义约定）；在线速查走 MySQL + `cache:formulas:{examType}`，**不走向量检索**；`plainText` 仅供离线索引切片进 Qdrant 公式卡语料，作为 RAG 的确定性依据。

### 3.15 题单与二刷 `/api/lists` `/api/flags`（v1.1）

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` / `POST` | `/api/lists` | 我的题单 / 新建 `{"name","description"}` |
| `PUT` / `DELETE` | `/api/lists/{id}` | 改名 / 删除题单 |
| `GET` | `/api/lists/{id}/items` | 题单详情（分页，含题目摘要） |
| `POST` | `/api/lists/{id}/items` | 批量加题 `{"questionIds":[...]}` |
| `DELETE` | `/api/lists/{id}/items/{questionId}` | 移除条目 |
| `PUT` / `DELETE` | `/api/flags/{questionId}` | 设置 / 取消标记 `{"flagType","note"}` |
| `GET` | `/api/flags?flagType=REDO` | 我的标记列表 |
| `GET` | `/api/questions/{id}?hideAnswer=true` | 二刷「遮住答案重做」，响应剔除 `answer` / `analysis` |

**规则**：`listId` 强制行级归属校验，越权 → `3004`；单题单上限 200 条 → `3005`；加题时按当前 `examType` 校验大纲（`3002`）；`FAVORITE` / `REDO` 与题号墙「我刷的题」三开关共用同一份 `user_question_flag` 数据；二刷产生的新作答正常走 `POST /api/attempts`（§3.5），与模考不同。

### 3.16 学情数据导出 `/api/export`（v1.1，P2）

| 方法 | 路径 | 说明 |
|---|---|---|
| `POST` | `/api/export/tasks` | 创建异步任务 `{"kind":"WRONG_BOOK_PDF","params":{"examType":"NUM1","dateFrom":"2026-01-01"}}` |
| `GET` | `/api/export/tasks` | 我的任务列表（分页） |
| `GET` | `/api/export/tasks/{taskId}` | 轮询 `status` / `fileSize` / `expireAt` |
| `GET` | `/api/export/tasks/{taskId}/download?token=` | 一次性下载，令牌 24h |
| `DELETE` | `/api/export/tasks/{taskId}` | 取消 / 删除 |

**规则**：`export:limit:{uid}:{date}` 日限 5 次（超限 → `1005`，格式/kind 不支持 → `1006`）；查询强制拼接 `WHERE user_id = 当前用户`，越权导出 → `2005`；文件存本地磁盘由后端流式输出，**Nginx 不直接托管目录**；`export:token:{taskId}` 一次性令牌 24h 过期，定时任务清理 `expire_at` 过期任务与文件；日志脱敏、账号注销时一并删除；呼应公益站「数据可携带」表述。

**最小状态机（v1.2，修评审意见 12）**：

| 状态 | 进入条件 | 允许迁移 | 前端行为 |
|---|---|---|---|
| `PENDING` | `POST /api/export/tasks` 落库 | → `RUNNING` / `CANCELED` | 显示「排队中」 |
| `RUNNING` | 后台任务领取（Redis 锁防并发） | → `DONE` / `FAILED` / `CANCELED` | 轮询 `GET .../{taskId}` |
| `DONE` | 文件生成完成 | → `EXPIRED`（24h）/ 用户 `DELETE` | 出现下载按钮，一次性令牌 |
| `FAILED` | 生成异常（记 `error_code`，可重试一次） | → `PENDING`（用户手动重试） | 显示失败原因，不做自动无限重试 |
| `CANCELED` | 用户 `DELETE` | 终态 | 列表移除 |
| `EXPIRED` | 定时任务清理 | 终态 | 提示「已过期，请重新导出」 |

> `status` 与 `expire_at` 由服务端维护，前端不得自行推断；`EXPIRED` 后 `download` 返回 `1002`。

---

## 4. Python AI 服务接口（`/api/ai/`）

所有接口同样要求 `Authorization: Bearer <token>`（共享 secret 本地校验），并受 `ai:quota:{uid}:{date}` 二次校验。

### 4.1 `POST /api/ai/chat`（SSE）★ 主入口

```http
POST /api/ai/chat
Authorization: Bearer <token>
Accept: text/event-stream
Content-Type: application/json

{
  "questionId": 20240017,
  "kpId": 312,
  "attemptId": 98231,
  "stuckStepNo": 2,
  "entryPoint": "PRACTICE",
  "message": "为什么这里要用夹逼定理，我用了等价无穷小结果不对",
  "threadId": null,
  "trigger": "USER"
}
```

| 字段 | 必填 | 说明 |
|---|---|---|
| `questionId` / `kpId` | 二选一 | 「不同知识点可以直接发」，允许 `questionId` 为空走考点级答疑 |
| `attemptId` | 否 | 带上最近一次作答，`context_build` 取 `stepResults` / `stuckStepNo` |
| `stuckStepNo` | 否 | **v1.2**：直接定位到卡住的步骤 |
| `entryPoint` | 是 | 埋点与检索策略（题目级 vs 考点级） |
| `message` | 是 | 用户文本 |
| `threadId` | 否 | 续接已有会话；为空则新建 `evt/thread` |
| `trigger` | 否 | `USER`（默认）/ `EVENT`（内部事件入口用） |

**响应**：`200`，`Content-Type: text/event-stream; charset=utf-8`，`Cache-Control: no-cache`，事件协议见 §5。

### 4.2 `POST /api/ai/ask`（一键专属解答快捷入口）

等价 `chat` 首轮，REST 返回 `threadId` 与首条引导消息（不流式），供仅需一次提示的场景：

```json
{"code": 0, "data": {"threadId": "u:1001:q:20240017", "sessionId": 881,
                      "guideRound": 1, "hint": "先想想这道题在考哪个定理…", "citations": []}}
```

### 4.3 计划智能体 `/api/ai/plan`

| 方法 | 路径 | 说明 |
|---|---|---|
| `POST` | `/api/ai/plan/generate` | 生成计划草案，写 `plan_draft(PENDING)`，**需 `interrupt` 确认** |
| `PUT` | `/api/ai/plan/adjust` | 自然语言改计划（「这周高数进度乱了，怎么调？」） |

```json
{"code": 0, "data": {"draftId": 551, "status": "PENDING",
  "draft": {"stages": ["BASE","REINFORCE","SPRINT"],
            "weeklyTasks": [], "roiRank": [{"kpId":312,"gap":9.28}]}}}
```

草案**不写正式表**；确认走 `POST /api/plan/drafts/{id}/confirm`（Java 侧）。

### 4.4 `POST /api/ai/export`（导出知识点做题步骤与笔记）

```json
{
  "kpId": 312, "sessionId": 881, "exportType": "MARKDOWN",
  "scope": {"includeSteps": true, "includePitfalls": true, "includePersonalNote": true}
}
```

响应：`{"code":0,"data":{"exportId":331,"downloadUrl":"/files/notes/331.md","citations":[...],"cardId":902,"indexed":true}}`

- 走 `interrupt_before=["export"]` 人工确认范围/格式。
- **LLM 只组织、不新增事实**；引用校验器逐句核对 `citations`，无来源句子拦截（失败 `6005`）。
- 落 `note_export` → `knowledge_card` → 切片写 Qdrant 个人语料（`owner_user_id=uid`）。
- 支持 `MARKDOWN` / `PDF` / `ANKI_CSV`。

### 4.5 长期记忆 `/api/ai/memory`

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/ai/memory` | 查看 `FACT`/`PREFERENCE`/`STUBBORN_MISTAKE` 记忆（隐私可控） |
| `DELETE` | `/api/ai/memory/{id}` | 删除单条记忆（同时同步 Store） |

### 4.6 `POST /api/internal/ai/events`（v1.1 事件触发，仅容器网络）

`app` 通过 `http://ai:8000/api/internal/ai/events` 直连调用，需 `X-Internal-Token`，**Nginx 对外 `deny all`**。

```json
{
  "userId": 1001,
  "eventType": "MASTERY_DECAY",
  "eventKey": "agent:event:1001:MASTERY_DECAY:2026-12-22",
  "payload": {"kpId": 312, "pBefore": 0.72, "pAfter": 0.41, "daysSinceReview": 9},
  "trigger": "EVENT"
}
```

响应：`{"code":0,"data":{"threadId":"evt:1001:MASTERY_DECAY:2026-12-22","suggestedAction":"ANTI_FORGET_REVIEW","message":"该考点掌握度下滑，建议今天复习 3 道题","degraded":false}}`

- Java 侧先 `SETNX agent:event:{uid}:{type}:{date}` 幂等 + 每日 ≤ 3 条 + 计入 `ai:quota`。
- **只给建议动作，不自动写库**；用户确认才由 Java 落 `plan_task` / `review_schedule`。
- AI 服务不可用时 Java 直接走规则模板，`agent_event.degraded=1` 留痕（错误码 `6003`）。

### 4.7 评估运行 `/api/ai/eval`（ADMIN，v1.1 仪表盘数据源）

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/ai/eval/runs?page=&size=` | `eval_run` 列表（gitSha / promptVersion / corpusVersion / metricsJson / passed） |
| `GET` | `/api/ai/eval/runs/{runId}` | 单次运行详情，含门控阈值对比 |
| `GET` | `/api/ai/eval/runs/{runId}/samples?failedOnly=true` | `eval_sample` 逐条结果，供失败样例抽检 |
| `POST` | `/api/ai/eval/run` | 手动触发评估跑批（CI 也调它），需 ADMIN |

### 4.8 `GET /api/ai/recommend/reason`（推荐理由，v1.1）

`?logId=` 取 `get_eval_sample` / `explain_recommendation` 工具所需的确定性理由；与 §3.9 同源数据，AI 侧只读不改写，供 SSE 流内 `citation` 事件引用。

### 4.9 `GET /api/ai/health`

匿名存活检查：`{"code":0,"data":{"status":"UP","qdrant":"UP","model":"...","promptVersion":"..."}}`。AI 服务整体不可用时 Java 侧降级（错误码 `6003`）。

---

## 5. SSE 流式协议

### 5.1 连接约定

- `POST /api/ai/chat` 建立 SSE；`Content-Type: text/event-stream; charset=utf-8`，`Cache-Control: no-cache`，`X-Accel-Buffering: no`。
- Nginx 对 `/api/ai/` 必须 `proxy_buffering off` + `proxy_read_timeout 300s` + `proxy_http_version 1.1` + `proxy_set_header Connection ''`，否则不吐字。
- 心跳：每 15s 下发 `: keepalive\n\n` 注释行，防代理超时。
- 断线续传：客户端带 `threadId` 重连；`guide_round` 存 Checkpointer，**跨天不重置**；可选 `Last-Event-ID` 由 `chat_session` 消息序号恢复。
- 每题最多 3 轮引导，`guide_round >= 3` 后走 `full_analysis`；流内错误以事件下发，不中断已建立的 200 连接。

### 5.2 事件类型

| `event:` | `data` 结构 | 说明 |
|---|---|---|
| `token` | `{"delta":"先想想…"}` | 增量 token，前端 KaTeX 增量渲染 |
| `tool_call` | `{"tool":"get_question_answer","permission":"READ","latencyMs":12}` | 工具调用开始（16 个工具，写操作标 `WRITE_CONFIRM`） |
| `step_result` | `{"stuckStepNo":2,"stepPassRate":0.333}` | **v1.2**：本轮上下文里的分步结果，供前端高亮 |
| `citation` | `{"sourceCodes":["2021-num1-Q17"],"score":0.81}` | 引用角标，可跳原题 |
| `action_summary` | `{"actions":["已加入错题本","已排入 3 天后复习"]}` | **闭环回流**结果，证明「聊完不散」 |
| `recommend_reason` | `{"logId":7712,"ruleCode":"MASTERY_DECAY"}` | v1.1 可解释推荐，数值由 §3.9 取原值 |
| `refused` | `{"reason":"LOW_SIMILARITY","suggestKpId":312,"maxSimilarity":0.31}` | 分级拒答（τ=0.45），非错误 |
| `interrupt` | `{"type":"CONFIRM_EXPORT","spec":{...}}` | human-in-the-loop 确认挂起 |
| `error` | `{"code":6002,"message":"AI 日配额耗尽"}` | 流内业务错误 |
| `done` | `{"threadId":"...","guideRound":1,"tokensIn":820,"tokensOut":210,"traceId":"..."}` | 正常结束 |

### 5.3 示例流

```http
HTTP/1.1 200 OK
Content-Type: text/event-stream; charset=utf-8
Cache-Control: no-cache
X-Accel-Buffering: no

event: tool_call
data: {"tool":"get_mastery_snapshot","permission":"READ","latencyMs":9}

event: step_result
data: {"stuckStepNo":2,"stepPassRate":0.333}

event: token
data: {"delta":"先别急着算，观察一下这个极限属于哪一类"}

event: token
data: {"delta":"，它满足夹逼定理的条件吗？"}

event: citation
data: {"sourceCodes":["2021-num1-Q17"],"score":0.81}

event: action_summary
data: {"actions":["已加入错题本","已排入 3 天后复习"]}

event: done
data: {"threadId":"u:1001:q:20240017","guideRound":1,"tokensIn":820,"tokensOut":210,"traceId":"a1b2c3d4e5f6"}
```

---

## 6. 内部服务契约

| 项 | 约定 |
|---|---|
| 方向 | `ai` 只读调用 `app` 的 `/api/internal/**`；`app` 单向触发 `ai` 的 `/api/internal/ai/events`；**两服务不互相写对方的表** |
| 鉴权 | 共享 JWT secret 双侧校验 + `X-Internal-Token`（环境变量注入，Nginx `deny all` 对外） |
| 数据边界 | `ai` 离线跑批只读 `question` / `knowledge_point` 建 Qdrant 索引；在线只查 Qdrant，学情经 `GET /api/internal/mastery-snapshot` 取 |
| 超时/重试 | 内部调用 3s 超时、最多 1 次重试；失败不影响刷题/错题/计划主流程 |
| 降级 | AI 服务不可用时 `app` 用规则模板继续提供答疑与复习提醒（`6003` / `degraded=1`） |
| trace | `traceId` 由 `app` 生成，经 Header 透传 `ai`，写进 LangSmith trace metadata 与 `eval_tags` |
| 回流 | `POST /api/internal/agent/feedback` 是 AI 侧触发业务状态变更的唯一出口，Java 侧事务落地 |

`POST /api/internal/agent/feedback` 请求体：

```json
{
  "userId": 1001, "sessionId": 881, "traceId": "a1b2c3d4e5f6",
  "actions": [
    {"type": "ADD_WRONG_BOOK", "questionId": 20240017, "kpId": 312, "wrongType": "CONCEPT"},
    {"type": "ADD_REVIEW", "kpId": 312, "stages": [1, 3, 7, 15]},
    {"type": "ADD_PLAN_TASK", "taskType": "VARIANT_DRILL", "kpId": 312, "count": 2},
    {"type": "UPSERT_MEMORY", "kind": "STUBBORN_MISTAKE", "content": "反复在级数判敛出错"}
  ]
}
```

**`actions` 完整枚举（v1.2，修评审意见 2）** —— 原示例只覆盖 4 类，工具注册表的写工具没有对应动作，运行时会「模型发了工具调用但 Java 不认识」而卡住：

| `type` | 关键载荷 | Java 侧事务落库目标 | 幂等键 |
|---|---|---|---|
| `ADD_WRONG_BOOK` | `questionId, kpId, wrongType` | `wrong_book` | `uid + questionId` |
| `ADD_REVIEW` | `kpId, stages[]` | `review_schedule`（1/3/7/15 天） | `uid + kpId + stage` |
| `ADD_PLAN_TASK` | `taskType, kpId, count` | `plan_task` | `uid + date + taskType + kpId` |
| `UPSERT_MEMORY` | `kind, content` | `agent_memory` + Store | `uid + kind + contentHash` |
| `SAVE_KNOWLEDGE_CARD` ★ | `noteExport` 结构化对象 | `knowledge_card` + 回写 Qdrant 个人语料 | `uid + sourceCodes + version` |
| `EXPORT_NOTES` ★ | `exportSpec, format` | `note_export` + 渲染文件 | `uid + threadId + format` |
| `UPDATE_STUDY_PLAN` ★ | `planDraftId` | `study_plan(version+1)` + `plan_task` | `planDraftId` |
| `GENERATE_VARIANT` ★ | `kpId, difficulty, count` | 生成后**经 Java 校验入库** `question` + `question_kp` | `uid + kpId + difficulty + count` |

★ 为 v1.2 补齐，对应系统设计文档 §3.6.7 工具注册表的 4 个写工具；`type` 采用与工具名一致的 `UPPER_SNAKE`，Java 侧用枚举 + `switch` 分发，**未知 type 整体拒绝并返回 `1001`**，避免静默丢弃半个动作。

**工具 → 接口映射**（明确「写入类工具怎么落库」，这是唯一出口）：

| 工具类别 | 出口 | 说明 |
|---|---|---|
| 12 个 `READ` 工具 | `GET /api/internal/mastery-snapshot`、`/api/internal/recommend/reason` 等内部只读接口，或 Qdrant 在线检索 | 不产生写操作，Java 侧无事务 |
| 4 个 `WRITE_CONFIRM` 写工具（`update_study_plan` / `export_notes` / `save_knowledge_card` / `generate_variant`） | **先 `interrupt` 用户确认 → 再由 `persist` 节点汇总成 `actions[]` → 唯一出口 `POST /api/internal/agent/feedback`** | 模型**不直接调** Java 写接口；确认只是 human-in-the-loop 环节，落库仍走同一出口 |
| 2 个 `WRITE` 工具（`add_to_review_plan` / `save_wrong_book`） | 同上，但按 §3.6.1 的「自动回流」策略免确认（低风险、可撤销） | 均在 `persist` 节点合并 |

> 因此「`interrupt` 人工确认」与「feedback 是唯一出口」不冲突：前者决定**是否允许执行**，后者决定**从哪条通道执行**。响应 `{"applied":[...],"rejected":[...]}` 回给 SSE 的 `action_summary` 事件，前端据此展示回流动作卡。

---

## 7. Nginx 完整分流配置

`deploy/nginx.conf`（`default.conf`，生产把 80 跳转到 443 并加证书）：

```nginx
upstream app_upstream { server app:8080; }
upstream ai_upstream  { server ai:8000; }

limit_req_zone $binary_remote_addr zone=api_zone:10m  rate=20r/s;
limit_req_zone $binary_remote_addr zone=auth_zone:10m rate=2r/s;

server {
    listen 80;
    server_name _;
    client_max_body_size 10m;   # 导入 JSON 与可选图片上传

    root  /usr/share/nginx/html;
    index index.html;

    # 前端静态资源（Vue SPA）
    location / {
        try_files $uri $uri/ /index.html;
    }
    location ~* \.(js|css|png|jpg|svg|woff2)$ {
        expires 7d;
        add_header Cache-Control "public, immutable";
    }

    # 内部接口：对外一律拒绝，仅容器网络直连可达
    location /api/internal/ {
        deny all;
    }

    # AI 服务：SSE 关键三行，proxy_buffering 必须 off
    location /api/ai/ {
        proxy_pass http://ai_upstream;
        proxy_http_version 1.1;
        proxy_set_header Connection '';
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_buffering off;
        proxy_cache off;
        proxy_read_timeout 300s;
        proxy_send_timeout 300s;
        limit_req zone=api_zone burst=40 nodelay;
    }

    # 业务服务
    location /api/ {
        proxy_pass http://app_upstream;
        proxy_http_version 1.1;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_read_timeout 60s;
        limit_req zone=api_zone burst=40 nodelay;
    }

    # 认证类接口更严格
    location /api/auth/ {
        proxy_pass http://app_upstream;
        limit_req zone=auth_zone burst=5 nodelay;
        proxy_set_header X-Real-IP $remote_addr;
    }
}
```

**要点**：`/api/ai/` 比 `/api/` 前缀长，优先匹配；`proxy_set_header Connection ''` + `proxy_http_version 1.1` 保证 SSE 长连接；`deny all` 只作用于对外流量，容器网络内 `http://ai:8000/api/internal/ai/events` 直连不受影响。

dev 环境可去掉 `limit_req` 与证书，直接用 `docker compose up` 起的 80 端口。

---

## 8. 限流、配额与幂等

| 机制 | Key / 规则 | 触发结果 |
|---|---|---|
| AI 日配额 | `ai:quota:{uid}:{date}`，每人每日 **20 轮**；Java 前置计数 + Python 二次校验 | `6002` |
| 引导轮次 | LangGraph `guide_round < 3`，每题最多 3 轮 | `6004` |
| IP 兜底 | `rate:ip:{ip}:{min}` + Nginx `limit_req` | `7001` / HTTP 429 |
| 登录验证码 | `vc:email:{email}`，60s 限发、5 次锁定 | `2012` / `2013` |
| 提交幂等 | `idem:attempt:{uid}:{qid}:{key}` SETNX，TTL **3s**，命中同 hash 返回首次 200 结果（不写 `attempt`/`mastery`），异 hash → `4003`；3s 后按新作答处理 | `4003` / `1003` |
| 事件幂等 | `SETNX agent:event:{uid}:{type}:{date}` TTL 24h；`agent:event:daily:{uid}:{date}` ≤ 3 条/日 | 静默丢弃 |
| 前置补漏去重 | `lock:kp:backtrace:{uid}:{kpId}` TTL 7d | 跳过 |
| 索引跑批 | `lock:index:ingest` TTL 30min | 拒绝并发 |
| 计划重排 | `lock:plan:rebalance:{uid}` TTL 5min | 拒绝并发 |
| **v1.1 模考交卷** | `lock:mock:submit:{mockId}` TTL 10min；服务端 `startedAt + durationSec` 判超时 | `4004` |
| **v1.1 导出频控** | `export:limit:{uid}:{date}` ≤ 5 次/日；`export:token:{taskId}` 一次性令牌 24h | `1005` / `2005` |
| **v1.1 缓存** | `cache:heatmap:{examType}` 24h、`cache:formulas:{examType}` 6h | 离线刷新 |

**公益站成本防线**：事件触发与评估跑批都计入配额/预算上限；语义缓存（`questionId+kpId+examType` 前缀）与 Redis 摘要压缩降低 token 消耗；LangSmith trace 观测每次调用成本。

---

## 9. 变更记录与阶段三对接点

| 版本 | 变更 |
|---|---|
| v1.0 | 首版全量接口；含主动事件/可解释推荐/评估接口、v1.2 大题 B+C+D 分步判分契约 |
| v1.1 | 补入 5 组圈定功能：§3.12 整卷限时模考、§3.13 真题考点热力图、§3.14 公式速查、§3.15 题单/二刷、§3.16 学情导出；同步枚举字典、错误码、限流表、自测要点；系统设计文档升至 v1.3 |
| v1.2 | 产品评审修订：§3.5 幂等契约表、§3.12 模考服务端屏蔽规则与状态机、§3.16 导出状态机、§3.13 分值口径与 `scoreEstimated`、§6 feedback `actions` 全枚举与工具→接口映射、错误码拆码（`4006/4007/1006/2014/3006`）、§8 限流口径、§10 自测用例；系统设计文档升至 v1.4 |
| **v1.3（本版）** | **题源源格式导入契约定版**：§3.10 改为直接接收 `数学X_YYYY.json`，新增源格式 schema、自动映射/清洗、硬/软必补项、`3007` 与 `pending` 明细、导入流程与去重、校对与年代口径；新增错误码 `3007`、§10 自测用例；系统设计文档升至 v1.5（新增 §4.3.9） |

**版本对照表（v1.3）** —— 三份交付物与功能批次的对应关系，改任一份时按此表检查漂移：

| 功能批次 | 系统设计文档 | API 文档 | UI 原型 | 状态 |
|---|---|---|---|---|
| 核心架构 / ER / 安全 | v1.0 §1~§5 | v1.0 §0~§2、§6~§8 | 线框图 §1~§2 | 已定版 |
| AI 智能体 + v1.1 五项增强 | v1.1 §3.6 | v1.0 §4、§5 | P6 答疑抽屉、P15 评估页 | 已定版 |
| 大题 B+C+D 分步判分 | v1.2 §4.3.6 | v1.0 §3.5 | P5 分步对照页 | 已定版 |
| 5 组扩展功能 | v1.3 §2.4 / §4.3.7 | v1.1 §3.12~§3.16 | P10 模考 / P11 热力图 / P12 题单 / P13 速查 / P14 导出 | 已定版 |
| 产品评审 12 条 | v1.4 §3.6.10、§3.6.19、§4.3.8、§5.5.1/5.5.2、§6 | v1.2 §3.5、§3.12、§3.16、§6 | **不新增页面**（用户要求原型保持精简） | 已定版 |
| **题源源格式导入规范** | **v1.5 §4.3.9、§1.2、§5.5、§6、§7** | **v1.3 §3.10.1~3.10.3、`3007`、§10** | **不新增页面** | **本轮** |

> 口径：产品评审修订**只改契约与文档，不新增原型页面**；BKT 用户纠偏入口、模考信号参与校准两条属设计变更，待拍板后另起版本。

**阶段三 UI 原型对接点**（`docs/03-UI原型/`）：

- 刷题页题干旁「问智能体」+ 右侧抽屉 → `POST /api/ai/chat`（SSE）、`POST /api/attempts` 的 `askAgentPayload`
- 题号墙三开关 → `GET /api/papers/{id}/grid`
- 专题手风琴 + 考频/难度标注 → `GET /api/kp/tree`、`GET /api/kp/frequency`
- 四选一诊断分流 → `POST /api/profile/diagnose`
- 大题分步对照页 → `GET /api/questions/{id}`（`analysis.steps`）+ `POST /api/attempts`（`stepResults`）
- 计划页对话式改计划 → `PUT /api/ai/plan/adjust` + `POST /api/plan/drafts/{id}/confirm`
- 学情报告/雷达图 → `GET /api/mastery/radar`、`GET /api/report/weekly`
- 评估仪表盘 `/eval` → `GET /api/ai/eval/runs`
- **v1.1 模考页 `/mock`** → `POST /api/mock/exams`、`PUT .../answers`、`POST .../submit`
- **v1.1 热力图 `/stats/heatmap`** → `GET /api/stats/heatmap` + `GET /api/questions?kpId=&year=`
- **v1.1 公式速查侧栏** → `GET /api/formulas`、`GET /api/formulas/{id}/related-questions`
- **v1.1 题单/二刷** → `GET|POST /api/lists`、`PUT /api/flags/{questionId}`、`hideAnswer=true`
- **v1.1 导出入口** → `POST /api/export/tasks`、`GET .../download?token=`

**待补接口**（未圈定/待定，不在本版）：`scratch_pad` 图片/笔迹（待定）、番茄钟与考试倒计时、工程交付层相关接口（未圈定）。

---

## 10. 自测要点（验收）

| 项 | 用例 |
|---|---|
| 鉴权 | 无 token / 过期 token / 登出黑名单 / 改 `userId` 越权 / 访问他人 `sessionId` / 开放重定向 `redirect=https://evil.com` 被拒 |
| 大纲隔离 | `NUM2` 用户请求概率/级数考点返回 `3002`；`applicable_exams` 过滤贯穿图谱、题目、报告、计划 |
| 客观题判分 | 选择/填空规则判分正确；`question.answer` 唯一真源；客户端传 `correct` 被忽略 |
| **大题 B+C+D** | `stepResults` 结构非法→`4001`；LaTeX 解析失败→`verified=null` 不误伤；`stepPassRate` 与 `stuckStepNo` 正确落 `attempt`；`correct=NULL`；掌握度按 θ=0.80 折算；`uploadRef` 不产生 `correct` |
| 幂等 | 同一 `X-Idempotency-Key` 重复提交返回首次结果；内容不一致→`4003` |
| SSE | 逐字吐字不缓冲、心跳、断线带 `threadId` 重连 `guide_round` 不重置、`done` 事件必达 |
| 闭环回流 | 每轮 `action_summary` 有动作；`POST /api/internal/agent/feedback` 事务落库；回流率可统计 |
| 防幻觉 | 客户端伪造学情/答案无效；低相似度触发 `refused`；导出引用校验失败→`6005` |
| 配额 | 20 轮后 `6002`；事件触发也扣配额；IP 限流 `7001` |
| 降级 | 停掉 `ai` 容器，刷题/错题/计划仍可用，主动提醒走规则模板且 `degraded=1` |
| 部署 | Compose 一键起；Nginx `/api/ai/` SSE 不缓冲；`deny all` 对外生效；备份恢复演练 |
| **v1.1 模考** | 篡改前端时间无效、重复交卷幂等、断线 `GET /api/mock/exams/{id}` 恢复现场、`correct=NULL` 大题不写 `mastery`、无 `attempt` 双计 |
| **v1.1 热力图 / 速查** | `NUM2` 热力图不出现概率/级数格子；公式卡片位掩码过滤正确；KaTeX 渲染 LaTeX 转义无破损 |
| **v1.1 题单 / 导出** | 访问他人 `listId` → `3004`；题单超 200 → `3005`；`hideAnswer=true` 响应不含 `answer`/`analysis`；越权导出 → `2005`、下载令牌第二次失效、24h 过期清理、日限 5 次 → `1005` |
| **v1.2 幂等契约** | 同 key 同内容 3s 内返回首次结果且 `X-Idempotent-Replay: true`，`attempt` 只增 1 行、`mastery` 只更新 1 次；同 key 异内容 → `4003`；3s 后同 key 按新作答生成新 `attemptId`；不同用户/题目互不干扰 |
| **v1.2 模考公平性** | `RUNNING` 期间开考列表、恢复现场、题目详情、题号墙、AI 答疑**五条路径**均不含标准答案/解析，绕过前端问智能体 → `4007`；交卷后解锁；改前端时间无效、超时交卷 → `4004`、重复交卷 → `4006`、状态非法迁移被拒 |
| **v1.2 状态机 / 拆码** | `mock`: `RUNNING→SUBMITTED/EXPIRED` 合法迁移；`export`: `PENDING→RUNNING→DONE→EXPIRED`、`FAILED→PENDING` 重试一次；`1006` 格式不支持、`2014` 邮件失败、`3006` 更正版本冲突分别触发且与旧码不混淆 |
| **v1.2 回流与口径** | 8 类 `actions` 全部能被 Java 分发落库，未知 type → `1001`；`interrupt` 确认后仍走 feedback 唯一出口；回流率分母按 §3.6.19 口径表复算一致；热力图 `scoreEstimated` 在 `score=NULL` 时为 true |
| **v1.3 题源导入** | `count` 与 `questions.length` 不符 / `paper` 无法映射 / `index` 不连续 / LaTeX 命令不支持 → `3007` 且整批不落库；`sourceCode` 重复 → `3003`；缺 `kpPaths` / 主观题 `steps[].keyExpression` / `analysis.source` → `3007` 且 `pending.byQuestion` 按题列出；`score=NULL` 与 `difficulty=NULL` 仅告警；`PRE_2009` 批次不进考频/ROI；`\rule` 清洗后 KaTeX 可渲染、客观题 `$1$`→`1` 可规则判分；`import_batch` 与 `index/rebuild` 增量对齐 |
