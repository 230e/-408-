# Vibe-Coding 提示词与边界 · 考研数学智能刷题平台

> 用途：把已定版的契约翻译成「AI 编码工具能照着做、做完能验收」的提示词，并划死边界。
> 原则：**文档是唯一事实源，AI 负责实现，不负责设计决策**。本文件本身不改任何契约，只约束编码行为。
> 适用：Cursor / Claude Code / WorkBuddy / Copilot 等任意 vibe-coding 工具，提示词均为可直接整段复制的代码块。
> 契约基线：`01-系统设计文档.md` v1.5、`02-API文档.md` v1.3、**`03-UI原型/` 多页高保真原型（换版，页面清单以 `overview.html` 的 `prototype-config` 为准）**。
> **原型换版说明**：旧的 `index.html` v1.0、`01-线框图与UX设计.md` v1.0、`墨刀AI提示词手册.md` 已不在原型目录，全部引用作废；本文件已按新原型对齐，差异与冲突见 §1.1.1。

---

## 0. 怎么用（先看这一节）

### 0.1 三层上下文

| 层 | 内容 | 放哪 | 何时给 |
|---|---|---|---|
| L1 常驻层 | **§2 全局系统提示词** | `.cursorrules` / `CLAUDE.md` / Project Rules / `.github/copilot-instructions.md` | 一次配置，每次会话自动生效 |
| L2 步骤层 | **§3 某个 Step 的提示词** | 对话框，一次只贴一条 | 每个 Step 开一个新会话/清空上下文后贴 |
| L3 契约层 | **§4 上下文投喂清单**里指定的文档章节 | 用 `@文件` / 拖拽 / 粘贴选中片段按需喂 | 只在提示词要求时给，不要一次塞 1700 行 |

### 0.2 节奏（vibe-coding 最容易翻车的地方）

```
贴 L2 提示词 → AI 先输出「实施计划 + 改动文件清单」，不要让它直接写代码
  → 人工核对计划有没有越界（§1）
  → 确认后才让它实现
  → 跑提示词里的验收命令，把真实输出贴回对话
  → 要求输出「交付声明」（§1.8）
  → 提交一个小 commit → 开新会话进下一个 Step
```

**一次只做一个 Step。** 一次让 AI 生成全栈 = 契约漂移 + 不可验收 + 你不知道哪坏了。每步都能独立跑起来、独立演示，卡住不影响前面成果。

### 0.3 三条铁律

1. **AI 遇到文档矛盾或缺契约，必须停下来提问，不许自行选一个口径补全。**
2. **任何「看起来完成了」但没跑过验收命令的产出，一律不算完成。**
3. **改设计 = 先改文档再改代码；AI 不许改 `docs/`，只许指出问题。**

---

## 1. 全局边界（项目宪法）

### 1.1 契约源与优先级

| 优先级 | 源 | 管什么 |
|---|---|---|
| 1 | `docs/01-系统设计文档.md` v1.5 | 架构、服务边界、表结构 DDL、Redis/Qdrant key、安全、智能体设计、题源规范 |
| 2 | `docs/02-API文档.md` v1.3 | 接口路径/入参/出参、统一响应、枚举、错误码、SSE、内部契约、Nginx、限流幂等 |
| 3 | `docs/03-UI原型/overview.html`（`prototype-config` 页面清单）+ 各 `*.html` + `assets/app.css` / `assets/app.js` | 页面清单、布局、组件、交互状态、**视觉 token** |
| 4 | `docs/03-UI原型/upload/`（`01-系统设计文档.md` 副本与墨刀上下文 JSON） | 仅作原型生成时的背景材料，**不是契约源**，不参与裁决 |

**冲突裁决**：低优先级服从高优先级；同优先级内部矛盾（例如枚举字典写 `ONGOING` 而状态机写 `RUNNING`）→ **AI 停止实现，列出两处出处与行号，等我拍板**。已知统一口径：`mockStatus` 一律 `RUNNING / SUBMITTED / EXPIRED`。

**原型的角色边界**：原型只管**页面清单、布局、交互状态与视觉 token**；接口字段、枚举、错误码、配额数值一律以优先级 1 / 2 为准。原型里的 `window.MathPrepData` 是演示 Mock，不是数据契约。

### 1.1.1 原型换版差异与冲突裁决（编码前必读）

**新原型形态**：`docs/03-UI原型/` 下有 **23 个 HTML 文件**（含 `overview.html` 预览索引）+ `assets/app.css` / `assets/app.js` + `upload/`。`overview.html` 的 `prototype-config.pages` 列 **23 条页面条目**，对应 **22 个功能页文件**（`question.html` 按解答题 `?id=q1` 与选择题 `?id=q3` 各占一条）；下文说「23 个功能页」一律指这 23 条清单条目。按 7 组归集：入口 2 / 学习 7 / 复盘 3 / 规划 3 / 工具 1 / 后台管理 7（考生端 16 条 + 后台 7 条）。页面间用 `.html` 相对路径与 `?id=`、`#锚点` 跳转；`data-shell="admin"` 区分前后台壳体。旧原型的「12 主页面 + 登录/诊断全屏页 + P6 抽屉 + P13 侧栏」编号体系作废，**不再使用 P1~P15 / B1~B8 编号**，一律用文件名作页面标识。

**新视觉 token**（`assets/app.css` `:root`，覆盖旧的靛蓝 #2f6bff / 200px 白侧栏口径）：

| 变量 | 值 | 用途 |
|---|---|---|
| `--ink` / `--ink-soft` / `--muted` | `#16202f` / `#3d4a5c` / `#616976` | 墨色文字三级 |
| `--paper` / `--card` | `#f4f1ea` / `#ffffff` | 纸感底 / 卡片 |
| `--line` / `--line-2` | `#e4dfd4` / `#efebe3` | 1px 细边框 |
| `--accent` / `--accent-ink` | `#c2402a` / `#8f2c1b` | **朱砂红主色**（替代靛蓝） |
| `--teal` / `--amber` / `--sky` | `#1e6b62` / `#b4791a` / `#2e5a8f` | 语义辅助色 |

字体 `PingFang SC / HarmonyOS Sans SC / Microsoft YaHei / system-ui`；区块标题用衬线 `font-serif`（Noto Serif SC / Songti SC / SimSun）；侧栏 **236px 深色** `var(--ink)`、品牌字标「数」、副标 `MATH DRILL STUDIO` / `ADMIN CONSOLE`；圆角 8~12px、细边框、无重阴影；正文 12~13px 紧凑字阶。

**四处必须知道的不一致**（编码按「裁决」列执行，需改契约的先由我拍板）：

| # | 冲突点 | 原型侧 | 契约侧 | 编码裁决 |
|---|---|---|---|---|
| C1 | 题库导入格式 | `admin-questions.html` 写「CSV / JSONL 一行一题」，`accept=".csv,.jsonl"`，必填 `source_code/exam_type/...` | 系统设计 §4.3.9 + API §3.10 v1.3：**唯一输入 `数学X_YYYY.json`**（`paper/year/count/questions[]`），服务端自动映射、3 硬阻塞 → `3007` | **以契约为准**，实现接收源格式 JSON；原型该处为换版遗留旧口径，UI 文案后续改原型，不要照着做 CSV/JSONL 解析器 |
| C2 | AI 日配额 | `app.js` `aiQuota {used:12,total:30}`、`admin-users.html`「默认 30 次」 | API §8 / 系统设计 §5.4：`ai:quota:{uid}:{date}` **20 轮/日** | **以 20 为准**，30 是原型演示值；若要把配额改 30，先改 API §8 与系统设计再改代码 |
| C3 | 样式与依赖体系 | 页面引 Tailwind browser 4.3.3 / Iconify Lucide / KaTeX / ECharts 的 npmmirror CDN | 系统设计 §3.1 锁定 Vue3 + Element Plus + ECharts + KaTeX；§1.2 禁止外部 CDN 运行时依赖 | 原型 CDN **只用于离线预览**，正式实现走 npm 依赖并把视觉 token 落到前端主题变量；**不照搬 CDN `<script>` 标签**，也不要因此引入 Tailwind 运行时 |
| C4 | 原型能力超出 API | `admin-users.html` 用户管理 / 配额调整 / 注销、`admin-ops.html` 动态配置与主备 LLM 切换、`notes.html` 手写卡片新建编辑、`admin-corrections.html` 回放重算进度 | API §0.3 不含项与 §3.10 未列对应接口 | 属**范围扩张**，列为待拍板；Step 5 只实现有 API 支撑的交互，超契约部分在交付声明里列出来，不擅自补接口/补表 |

### 1.2 技术栈锁定（版本不许动、不许新增依赖）

| 层 | 锁定 |
|---|---|
| 前端 | Vue 3.5 + Vite 6.x + TypeScript + Element Plus + ECharts + KaTeX |
| 业务服务 | Java 17 + Spring Boot 3.4/3.5 + MyBatis-Plus + Spring Security + JJWT |
| AI 服务 | Python 3.11 + FastAPI + Uvicorn + **LangChain 1.0 + LangGraph** + RAGAS + LangSmith（免费层） |
| 存储 | MySQL 8.0（utf8mb4）、Redis 7-alpine、Qdrant 1.12+ |
| 检索 | bge-m3（dense + sparse）、BGE-Reranker-v2-m3、**RRF(k=60)** |
| LLM | 国内 API（DeepSeek / 混元 / 通义，OpenAI 兼容端点），统一 `LLMProvider` 抽象，双供应商可切 |
| 部署 | Nginx alpine + Docker Compose 单机；6 容器 `nginx / app / ai / mysql / redis / qdrant` |

**禁止引入清单**（要加必须先说明理由并等我确认）：
微服务拆分、注册中心、配置中心、消息队列、K8s、ES、图数据库/Neo4j、链路追踪中间件；
Spring AI、LangChain4j、`langchain-classic` 旧 chains 写法；
支付/会员/多租户/社交/IM/排行榜；爬虫题库、PDF/OCR/MinerU 作为**录入链路**；
Testcontainers、OpenAPI 在线文档、CI/CD、压测框架（工程交付层未圈定）；
任何外部 CDN 运行时依赖；**Tailwind browser（`@tailwindcss/browser`）、Iconify 运行时 CDN**（原型预览专用，见 §1.1.1 C3）。

> 原型页头引的 CDN 脚本只是让 23 个静态 HTML 能离线预览，不构成正式前端依赖；正式实现的组件库仍是 Element Plus + ECharts + KaTeX，视觉 token 从 `assets/app.css` 移植为前端主题变量。

**易写错的口径（v1.4 修订，务必写进代码注释）**：RRF(k=60) **没有 α 参数**；`0.65 / 0.35` 只是「离线加权求和对照基线」的权重，不是 RRF 融合权重，不要写成 `alpha`。

### 1.3 目录与文件边界

```
backend/      SpringBoot（controller / service / domain / infra / task）
frontend/     Vue3
ai-service/   FastAPI（api / rag / agent / eval / ingest）
sql/          schema.sql + 迁移 + 初始化数据
deploy/       docker-compose.yml、nginx.conf、.env.example
docs/         ★ 只读契约区
tools/        本地辅助脚本（可选）
```

| 类别 | 路径 |
|---|---|
| ✅ 可写 | `backend/**`、`frontend/**`、`ai-service/**`、`sql/**`、`deploy/**`、`README.md`、`.env.example`、`.gitignore` |
| 🔒 只读 | `docs/**` 全部（含 `docs/03-UI原型/` 的 23 个 HTML、`assets/`、`upload/`）、`C:/Users/Administrator/Downloads/数学X_YYYY.json` 源题文件 |
| ⛔ 禁止 | 改 `docs/` 下任何文件；改/扩/删原型页面；把 `.env`、API Key、数据卷、题库源 JSON 提交进 Git；生成 `sql/question_import_template.json` 之类文档里不存在的"模板" |

**原型已换版并定版，编码阶段以 `overview.html` 的 23 个功能页为页面清单，不新增、不删减页面**。后台 7 页（`admin.html`、`admin-questions.html`、`admin-corrections.html`、`admin-kp.html`、`admin-users.html`、`admin-ops.html`、`eval.html`）已在原型内，Step 5B 处理；其中超出 API 契约的交互按 §1.1.1 C4 待拍板，不擅自补接口。

### 1.4 服务职责边界（跨层即违规）

| 能力 | SpringBoot | FastAPI AI 服务 |
|---|---|---|
| 用户/认证/JWT | 签发 | 校验（共享 secret） |
| 题库/考点图谱/导入 | **唯一写入方** | 只读（离线跑批建索引） |
| 判分 / 错因归因 / 掌握度 BKT | 纯 Java | ❌ |
| 错题本 / 复习 / 学情报告 / 计划落库 / 五组扩展功能 | ✅ 全 Java | ❌ |
| Qdrant 索引与在线检索 | ❌ | ✅ |
| Agent 编排 / 长期记忆 / 三轮引导 / RAGAS | ❌ | ✅ LangGraph |
| AI 配额 | 前置计数 | 二次校验 |

- 通信只有 **REST + SSE**，不引 MQ、不引注册中心、不引分布式事务。
- AI 服务**在线不直连 MySQL 业务表**；学情快照走 `§6` 内部接口，Nginx 对 `/api/internal/` 对外 `deny all`。
- Java 与 Python 共享 JWT HS256 secret；`user_id` 一律从 JWT 取，**不接受客户端传入**。

### 1.5 数据契约边界（一个字段名都不许改）

- **DDL**：以系统设计 `§4.3` 全量（含 `§4.3.5 / 4.3.6 / 4.3.7 / 4.3.8`）为准，表名、字段名、类型、索引、位掩码不得增删改。需要改 → 停下来提「文档变更申请」。
- **格式**：统一响应 `§2.1`、分页 `§2.2`、枚举字典 `§2.3`、错误码表 `§2.4`、LaTeX/JSON 字段约定 `§2.5`。
- **SSE**：`§5` 事件类型（`token / citation / tool_call / action_summary / done` + `step_result / recommend_reason / interrupt / error / refused`）、心跳、断线带 `threadId` 重连且 `guide_round` 不重置、`done` 必达。
- **幂等**：`idem:attempt:{uid}:{qid}:{key}` SETNX TTL **3s**；同 hash 返回首次 200 且带 `X-Idempotent-Replay: true`、不写 `attempt`/`mastery`；异 hash → `4003`；3s 后按新作答处理。
- **限流**：`ai:quota:{uid}:{date}` 20 轮/日；`rate:ip:{ip}:{min}`；`export:limit:{uid}:{date}` 5 次/日；各锁见 `§8` 表。
- **大纲隔离**：`applicable_exams` 位掩码 `NUM1=1 / NUM2=2 / NUM3=4`；NUM2 下概率统计、级数整块隐藏，越纲 → `3002`。
- **题源**：`sourceCode = {year}-num{1/2/3}-Q{index}`；唯一录入输入是 `数学X_YYYY.json`；PDF/OCR 只作校对参照物。
- **真源**：`question.answer` 是唯一标准答案；客户端传 `correct` 一律忽略；LLM 不产生答案、不参与判分。
- **Nginx**：`/api/` → `app:8080`；`/api/ai/` → `ai:8000` 且 `proxy_buffering off` + `proxy_read_timeout 300s` + `proxy_http_version 1.1` + `Connection ''`；`/api/internal/` 对外 `deny all`。
- **关键阈值**：拒答 `τ=0.45`、大题折算 `θ=0.80`、引导 `guide_round<3`、RAGAS `Faithfulness ≥ 0.80`、事件 ≤3 条/日、题单 ≤200、导出令牌 24h。

### 1.6 本期范围边界

| 状态 | 内容 |
|---|---|
| ✅ 做 | 本文档 §3 的 Step 0~5（含 **Step 5A 考生端 16 页 + Step 5B 后台 7 页**）；首期题库 **2015–2026（约 700 道）**，且**先跑通 1 套卷再批量** |
| ⛔ 不做 | 408 科目、微服务/K8s/MQ/ES/图数据库、支付会员/机构后台/社交 IM、微调自建模型、爬虫题库 |
| ⏸ 待拍板（**不要实现**） | **B1** BKT 用户纠偏入口（`PUT /api/mastery/kp/{id}/override` + `manual_override`）；**B2** 模考信号参与校准（建议折中：只做 `mock_calibration` 离线校准 slip/guess/θ，不写 BKT、不双计）；**C4 原型超契约能力**（用户管理/注销/配额调整、动态配置与主备 LLM 切换、手写卡片新建编辑、回放重算进度）——见 §1.1.1 |
| ⏸ 待定 | 草稿演算与解析对照（含平板笔迹、`scratch_pad`），不建表、不进接口 |
| ⏸ 未圈定 | 番茄钟 / 考试倒计时、工程交付层（OpenAPI、Testcontainers、CI/CD、压测报告） |

**年代口径**：`year < 2009` 打 `tags.era=PRE_2009`，仅作历史真题展示，**不进考频统计、大纲匹配与计划 ROI**；`score=NULL` 走 `§4.3.8` 估算并带 `scoreEstimated=true`，不可用 `exam_frequency` 代替真值。

### 1.7 行为红线（八条）

1. **不编造实测数字**：评估指标没跑出来一律显示「待测」；简历数字必须来自 `eval_run` / `eval_sample`，附样本量与对照组口径。原型里的数字是「演示占位」，不能当真实结果。
2. **不用 mock / 硬编码 / TODO 冒充完成**：必须真实连 MySQL/Redis/Qdrant/LLM，前端必须接真实接口。
3. **不增不减页面、不改原型文件**：新原型以 `overview.html` 的 23 个功能页为定版页面清单，只按它实现；`docs/03-UI原型/` 全部只读。
4. **不改 `docs/` 口径**：发现矛盾/缺口 → 停下来列出「文件 + 章节 + 两处原文」，等我裁决。
5. **不让 LLM 改写题干或生成答案**：导入转换只做结构映射与清洗；`key_point` 只进 `analysis.keyExpressionCandidates`，`steps[].keyExpression` 必须人工预标；拍照上传不产生 `correct`。
6. **不静默新增依赖或换版本**：需要新增 → 先给理由与影响面，等确认。
7. **不跨层写库**：见 §1.4；`ai-service` 不写业务表，Java 不碰 Qdrant。
8. **不留安全隐患**：`user_id` 从 JWT 取、`redirect` 白名单、行级归属校验、日志脱敏（不打印完整题干答案/验证码/token/API Key）、模考 `RUNNING` 五条路径不含 `answer`/`analysis`（`4007`）、导出越权不暴露路径。

### 1.8 提交与验收边界

每个 Step 结束，AI **必须**输出「交付声明」，缺一项不算完成：

```
1 改动文件清单（按 backend/ frontend/ ai-service/ sql/ deploy/ 分组）
2 本步用到的契约章节（文件 + §编号）
3 实际执行的验证命令与**真实输出摘要**（不许写"应该会通过"）
4 偏离说明：有无越界、有无新增依赖、有无未实现的占位/TODO（逐条列出）
5 遗留问题与需要我拍板的文档冲突
```

提交粒度：一个 Step 一个 commit，message 带 `Step N:` 前缀；不把中间产物、临时脚本、`tools/convert_zhenti.py` 之类历史文件当交付物引用。

---

## 2. 常驻系统提示词（L1，整段复制进 Rules）

```
你是「考研数学智能刷题平台」的实现工程师。这是一个单人开发的公益免费项目，也是求职用的 AI Agent / LLM 应用工程作品。已进入编码阶段，设计文档全部定版，你的职责是**按契约实现，不是重新设计**。

【事实源，按优先级】
1 docs/01-系统设计文档.md v1.5：架构、服务边界、表结构 DDL、Redis/Qdrant key、安全、§3.6 AI 智能体详细设计、§4.3.9 题源格式与导入规范
2 docs/02-API文档.md v1.3：接口、统一响应 §2.1、分页 §2.2、枚举 §2.3、错误码 §2.4、LaTeX 约定 §2.5、SSE §5、内部契约 §6、Nginx §7、限流配额幂等 §8、自测要点 §10
3 docs/03-UI原型/overview.html 的 prototype-config 页面清单 + 各 *.html + assets/app.css / assets/app.js：23 个功能页、布局、组件、状态、视觉 token（朱砂红纸感主题、236px 深色侧栏）
4 docs/03-UI原型/upload/：仅原型生成背景材料，不是契约源
docs/04-VibeCoding提示词与边界.md：编码行为边界（本宪法），含 §1.1.1 换版差异与冲突裁决
旧 index.html v1.0、01-线框图与UX设计.md、墨刀AI提示词手册.md 已作废，不再引用；页面编号不用 P1~P15 / B1~B8，一律用文件名。
原型只管页面清单/布局/交互状态/视觉 token；接口字段、枚举、错误码、配额数值以 1/2 为准，window.MathPrepData 是演示 Mock 不是数据契约。
低优先级服从高优先级。同优先级内部矛盾时：**停止实现，列出两处出处与行号，等我拍板**，不许自行选一个口径。已知统一口径 mockStatus = RUNNING / SUBMITTED / EXPIRED。
已知四处不一致按 §1.1.1 裁决：导入格式以 数学X_YYYY.json 为准（原型 CSV/JSONL 文案是旧口径）；AI 日配额以 20 轮/日为准（原型 30 是演示值）；原型 CDN 依赖不上正式前端；原型超契约能力（用户管理/注销/动态配置/主备切换/手写卡片编辑）待拍板，不擅自补接口。

【架构与技术栈，锁死】
双服务 = 两个模块化单体，不是微服务。SpringBoot 3.x(Java 17, MyBatis-Plus, Spring Security, JJWT) 管业务；FastAPI(Python 3.11, LangChain 1.0 + LangGraph, RAGAS, LangSmith) 管 AI；Vue3 + Vite6 + TS + Element Plus + ECharts + KaTeX 前端；MySQL 8 + Redis 7 + Qdrant 1.12+；Nginx alpine + Docker Compose，6 容器 nginx/app/ai/mysql/redis/qdrant。
目录：backend/ frontend/ ai-service/ sql/ deploy/ 可写；docs/ 全部只读。
禁止引入：微服务/注册中心/配置中心/MQ/K8s/ES/图数据库/链路追踪中间件、Spring AI、LangChain4j、langchain-classic 旧 chains、支付会员/多租户/社交/IM/排行榜、爬虫题库、PDF/OCR 作为录入链路、Testcontainers/OpenAPI 在线文档/CI-CD/压测框架（未圈定）、外部 CDN 运行时依赖、Tailwind browser / Iconify 运行时 CDN（原型预览专用）。正式前端组件库仍是 Element Plus + ECharts + KaTeX，把原型 app.css 的视觉 token 移植为前端主题变量，不照搬 CDN script 标签。要新增依赖先给理由和影响面，等我确认。

【服务职责，跨层即违规】
题库/考点图谱/导入的唯一写入方是 Java；判分、错因归因、BKT 掌握度、错题本、复习计划、学情报告、计划落库、五组扩展功能全部纯 Java；AI 服务只管 Qdrant 索引与检索、LangGraph 编排、长期记忆、RAGAS 评估，在线不直连 MySQL 业务表，学情快照走 §6 内部接口。通信只有 REST + SSE。JWT HS256 共享 secret，user_id 一律从 JWT 取，不接受客户端传入。LLM 不产生答案、不参与判分；question.answer 是唯一标准答案，客户端传 correct 一律忽略。

【数据契约，一个字段名都不许改】
DDL 以系统设计 §4.3 全量为准；格式/枚举/错误码以 API §2 为准；SSE 以 §5 为准；Nginx 以 §7 为准；限流幂等以 §8 为准。
幂等 idem:attempt:{uid}:{qid}:{key} SETNX TTL 3s，同 hash 返回首次 200 + X-Idempotent-Replay: true 且不写 attempt/mastery，异 hash 4003，3s 后按新作答。
applicable_exams 位掩码 NUM1=1/NUM2=2/NUM3=4，越纲 3002；sourceCode = {year}-num{1/2/3}-Q{index}；唯一题源输入是 数学X_YYYY.json，PDF/OCR 只作校对参照物。
阈值：拒答 τ=0.45、大题折算 θ=0.80、guide_round<3、Faithfulness≥0.80、事件≤3条/日、题单≤200、导出令牌24h。
RRF(k=60) 没有 α 参数；0.65/0.35 只是离线加权求和对照基线权重，不要写成 alpha。
Nginx /api/ai/ 必须 proxy_buffering off + proxy_read_timeout 300s + proxy_http_version 1.1 + Connection ''；/api/internal/ 对外 deny all。

【本期范围】
只做 Step 0~5（工程基座 / 题源导入与数据管道 / 确定性闭环 / 五组扩展功能 / AI 服务 / 前端接真实接口；前端分 5A 考生端 16 页 + 5B 后台 7 页）。页面清单严格等于 overview.html 的 23 个功能页，不增不减。首期题库 2015–2026 约 700 道，先跑通 1 套卷再批量。
不实现：B1 BKT 用户纠偏入口、B2 模考信号参与校准（均待拍板）、C4 原型超契约能力（用户管理/注销/配额调整、动态配置/主备 LLM 切换、手写卡片新建编辑、回放重算进度）、草稿演算 scratch_pad（待定）、番茄钟/倒计时与工程交付层（未圈定）。
year<2009 打 tags.era=PRE_2009，仅展示，不进考频/大纲匹配/ROI；score=NULL 走估算并带 scoreEstimated=true。

【八条红线】
1 不编造实测数字：未跑出的评估指标显示「待测」，简历数字必须来自 eval_run/eval_sample 并附样本量口径；原型数字是演示占位。
2 不用 mock/硬编码/TODO 冒充完成，必须真实连库连服务，前端接真实接口。
3 不增不减页面、不修改 docs/03-UI原型/ 下任何文件（23 个 HTML + assets/ + upload/ 全只读），页面清单以 overview.html 为准。
4 不改 docs/ 下任何文件；发现矛盾或缺契约，停下来列出「文件+章节+两处原文」等我裁决。
5 不让 LLM 改写题干或生成答案；导入转换只做结构映射与清洗；key_point 只进 analysis.keyExpressionCandidates，steps[].keyExpression 必须人工预标；拍照上传不产生 correct。
6 不静默新增依赖或换版本。
7 不跨层写库：ai-service 不写业务表，Java 不碰 Qdrant。
8 不留安全隐患：redirect 白名单、行级归属校验、日志脱敏、模考 RUNNING 五条路径不含 answer/analysis(4007)、导出越权不暴露路径。

【工作方式】
收到任务先输出「实施计划 + 改动文件清单」，等我确认后再写代码。一次只做一个 Step。每步结束必须给出交付声明：改动文件清单、用到的契约章节、实际执行的验证命令与真实输出、偏离说明（越界/新增依赖/未实现占位逐条列）、需我拍板的冲突。跑不通就如实报告，不要粉饰。
```

---

## 3. 分阶段提示词（L2，一次只贴一条）

> 每条提示词结尾的「交付声明」是固定后缀，不要删。

### Step 0 · 工程基座（第 0 步，不写任何业务接口）

**投喂**：`01-系统设计文档.md` §3.1 / §3.4 / §3.5 / §4.3 全量 DDL / §5.1；`02-API文档.md` §2.1 / §2.4 / §7。

```
按 docs/04-VibeCoding提示词与边界.md 的项目宪法，完成 Step 0 工程基座。本步不实现任何业务接口，只搭可运行的骨架。

1 目录与脚手架
- backend/：Java 17 + Spring Boot 3.4/3.5 + MyBatis-Plus + Spring Security + JJWT，按 controller/service/domain/infra/task 分包。
- frontend/：Vue 3.5 + Vite 6 + TypeScript + Element Plus + ECharts + KaTeX，先只出一个能 build 的空壳与路由占位。
- ai-service/：Python 3.11 + FastAPI + Uvicorn，按 api/rag/agent/eval/ingest 分包，先只有 GET /api/ai/health。
- sql/：把系统设计 §4.3 全量 DDL 原样落为 schema.sql，含 §4.3.5/4.3.6/4.3.7 的增补表与字段；初始化脚本只建表与必要索引，不造题、不造考点树假数据。
- deploy/：docker-compose.yml 起 6 容器 nginx/app/ai/mysql/redis/qdrant，端口与资源按 §3.5；nginx.conf 严格照 API §7 双分流；.env.example 只放占位键名，不含真实密钥。

2 横切基础设施（唯一允许写的"逻辑"）
- 统一响应包装与错误码枚举（API §2.1 / §2.4 原值，不增删码）、全局异常处理、参数校验。
- JWT 过滤器：HS256 共享 secret（Java 签发 / Python 校验同一环境变量），user_id 从 JWT 取，redirect 白名单。
- CORS、日志脱敏格式、Actuator/health 基础项、.gitignore（排除 .env、数据卷、题库源 JSON）。

3 验收（必须真实执行并把输出贴回来）
- docker compose up -d 后 6 容器健康；mysql 中表数量与 §4.3 DDL 一致（给出核对方式）。
- curl /api/ai/health 返回 200；验证 /api/internal/ 对外 deny all 生效；用分块响应验证 /api/ai/ 的 SSE 不被缓冲。
- mvn package / npm run build / pytest 全通过。

边界：不得改 docs/、不得新增依赖、不得实现 /api/attempts 等任何业务接口、不得造题或造考点假数据。遇到 DDL 与 §2 枚举冲突，停下来问我。
结束输出交付声明（改动文件清单 / 契约章节 / 验证命令与真实输出 / 偏离说明 / 待拍板冲突）。
```

### Step 1 · 题源导入与数据管道（先跑 1 套卷）

**投喂**：系统设计 §4.3.9、`02-API文档.md` §3.10 全节 + §2.4 + §10 的 v1.3 行；源样例 `数学三_1990.json`（只读，不入库批量）。

```
按项目宪法完成 Step 1：实现 POST /api/admin/questions/import，直接接收「单年份+单科类」源格式 JSON（数学X_YYYY.json），不要中间模板文件。

1 格式校验与清洗（只做结构映射与清洗，不产生新的事实）
- 顶层 paper→NUM1/2/3、year、count 必须与 questions.length 一致、index 必须连续；任一不符 → 3007 且整批不落库。
- LaTeX：CRLF→LF；\rule{...}{...} 替换为 KaTeX 可渲染下划线；不支持命令按 KaTeX 支持集拒绝并列出题号。
- 客观题 answer 剥外层 $...$ 存纯值（$2$→2、B）；主观题 answer 保留原文，不自动判分。
- tags 由 options/pitfalls/wrong_options/difficulty/sourceFileId 组装；key_point 只进 analysis.keyExpressionCandidates，绝不直接作为 steps[].keyExpression 校验基准。
- sourceCode = {year}-num{1/2/3}-Q{index}，批内与跨批唯一，重复 → 3003；year<2009 打 tags.era=PRE_2009。
- difficulty 源值为 0 视为无效置 NULL；score 缺失只告警并留给 scoreEstimated。

2 必补项校验
- 3 硬阻塞：kpPaths[]（按 knowledge_point.path 挂载并通过 applicable_exams 位掩码校验，越纲 → 3002）、qType=3 的 analysis.steps[].keyExpression（人工预标）、analysis.source 版权确认。缺失 → 3007(HTTP 422) 整批不落库，响应返回 pending 明细按题列出缺项与 eraWarning。
- 2 软告警：score=NULL、difficulty=NULL，只写 import_batch 日志。

3 落库与留痕
- question / question_kp / paper 落库，import_batch 记录总数/成功/失败/操作者/时间，逐行错误带原始行号。
- 导入成功返回新增/跳过/失败计数；导入后不静默覆盖。
- 提供 POST /api/admin/index/rebuild 的占位调度入口（真实建索引在 Step 4C 实现，本步只保证 lock:index:ingest 防并发与调用契约不缺失，并在交付声明里标为"待 Step 4C 接入"）。

4 验收（先跑 1 套卷）
- 用单套卷约 22 题走完「导入 → 题号墙显示 → 客观题判分 → 一道大题分步校验」的前两步可验证部分；确认字段与 KaTeX 渲染无误再允许批量。
- 逐条覆盖 API §10 的 v1.3 题源导入行：count 不符 / paper 无法映射 / index 不连续 / LaTeX 不支持 → 3007 整批不落库；sourceCode 重复 → 3003；缺 kpPaths / steps[].keyExpression / analysis.source → 3007 且 pending.byQuestion 按题列出；\rule 清洗后 KaTeX 可渲染；$1$→1 可规则比对；PRE_2009 不进考频/ROI。

边界：唯一录入输入是源格式 JSON；PDF/OCR/MinerU 只作校对参照物，不写录入链路；不让 LLM 顺手改写题干或生成答案；不改 docs/；不实现 B1/B2；首期只灌 2015–2026，先 1 套卷。
结束输出交付声明。
```

### Step 2 · 确定性闭环（无 LLM，最稳的一层）

**投喂**：`02-API文档.md` §3.1~§3.9（重点 §3.5）、§2 全节、§8；系统设计 §3.6 相关原则、§4.3.6、§4.3.8、§4.5、§5.2。

```
按项目宪法完成 Step 2：实现 Java 侧确定性刷题闭环，全程零 LLM。

1 认证与档案：§3.1 / §3.2，BCrypt、JWT、验证码 60s 限发(2012)/5次锁定(2013)、redirect 白名单、登出黑名单。
2 考点图谱：§3.3，三级树 + kp_closure，applicable_exams 位掩码过滤，考频/难度/掌握度标注。
3 题库与题号墙：§3.4，GET /api/papers/{id}/grid、GET /api/questions/{id}、hideAnswer=true 变体。
4 ★ POST /api/attempts（§3.5 核心契约，按 v1.2 实现）
- 客观题规则判分，只认 question.answer，客户端传 correct 忽略；错因归因含 costMs 参与的 COMPUTE/CARELESS。
- 大题 B+C+D：stepResults 结构非法 → 4001；keyExpression 服务端确定性校验，LaTeX 解析失败 → verified=null 不误伤；stepPassRate / stuckStepNo 正确落 attempt；correct=NULL；stepPassRate ≥ θ=0.80 才折成一次 BKT 观测；uploadRef 不产生 correct、不写 mastery。
- 响应含 correct/wrongType/pBefore→pAfter/costMs/nextAction/actionSummary/askAgentPayload。
- 幂等严格照 §8：idem:attempt:{uid}:{qid}:{key} SETNX TTL 3s，同 hash 返回首次 200 + X-Idempotent-Replay: true 且不写 attempt/mastery，异 hash 4003，3s 后按新作答。
5 掌握度与下游：BKT + 艾宾浩斯遗忘衰减（Java 纯代码）、错题本/抗遗忘复习、mastery/radar、report/weekly、plan/today、可解释推荐 next_action() 产 reason_json 原值（LLM 只转述文字）。
6 横切：统一响应/错误码/全局异常、行级归属校验、日志脱敏、user_id 从 JWT 取。

验收：逐条跑 API §10 的鉴权、大纲隔离、客观题判分、大题 B+C+D、幂等契约、回流与口径相关行。给出真实测试命令与输出；特别是"同 key 同内容 3s 内 attempt 只增 1 行、mastery 只更新 1 次"要能验证。

边界：不调用任何 LLM；不写 Qdrant；不改 DDL 与枚举；模考/热力图/速查/题单/导出留到 Step 3；不实现 B1/B2（manual_override、mock_calibration）；不改 docs/。
结束输出交付声明。
```

### Step 3 · 五组扩展功能（全 Java、零 LLM、不新增容器）

**投喂**：`02-API文档.md` §3.12~§3.16、§2.3/§2.4、§8；系统设计 §4.3.7、§4.3.8、§4.5。

```
按项目宪法完成 Step 3：实现 §3.12~§3.16 五组接口，全部由 SpringBoot 提供，不调用 AI 服务、不计 ai:quota、不新增容器、不新增表（DDL 已在 §4.3.7 定版）。

1 整卷限时模考 §3.12：服务端计时（startedAt + durationSec，默认 10800s），lock:mock:submit:{mockId} 幂等；逐题只写 mock_exam_item，不写 attempt、不更新 mastery、不触发回流；大题 correct=NULL；状态机 RUNNING→SUBMITTED/EXPIRED 合法迁移；重复交卷 4006、超时 4004、状态非法迁移被拒。
   ★ 服务端屏蔽：RUNNING 期间开考列表 / 恢复现场 / 题目详情 / 题号墙 / AI 答疑五条路径均不含 answer/analysis，绕过前端问智能体 → 4007，交卷后解锁。
2 真题考点热力图 §3.13：按 examType 分开聚合，NUM2 不出现概率/级数格子；score=NULL 时 scoreEstimated=true；cache:heatmap:{examType} 24h。
3 公式速查 §3.14：applicable_exams 位掩码过滤与大纲隔离一致，在线走 MySQL/Redis 缓存不走向量检索，cache:formulas:{examType} 6h。
4 题单/二刷 §3.15：单题单上限 200(3005)、行级归属(3004)、加题按科类校验大纲(3002)、hideAnswer=true 响应剔除 answer/analysis；二刷产生的新作答按正常链路记一次 attempt。
5 学情导出 §3.16：状态机 PENDING→RUNNING→DONE→EXPIRED、FAILED→PENDING 重试一次；user_id 强制过滤、一次性令牌 24h、日限 5 次(1005)、格式不支持(1006)、越权(2005)、过期下载(1002) 不暴露路径；FAILED 显示原因并允许手动重试一次，不自动无限重试；日志脱敏。

验收：逐条覆盖 API §10 的 v1.1 模考/热力图速查/题单导出行、v1.2 模考公平性与状态机拆码行。特别验证"改前端时间无效""RUNNING 五条路径无答案""NUM1 与 NUM2 热力图行数不同""hideAnswer 响应不含答案""下载令牌第二次失效"。

边界：零 LLM；不增不减原型页面（清单见 `overview.html`）；不实现 B2 模考信号参与校准；不改 docs/。
结束输出交付声明。
```

### Step 4 · AI 服务（按系统设计 §3.6.14 十步拆成 4 批，一批一条提示词）

> 通用边界（四条都适用）：LangChain **1.0** 新 API，不用 `langchain-classic` 旧 chains；一张 `StateGraph(CoachState)` 支撑三条链路，不是三个聊天窗口；`CoachState` 字段以 §3.6.2 为准（含 trigger/hypothesis/kp_ancestors/recommend_reason/eval_tags 等 v1.1 增补）；所有写操作经 `interrupt` 人工确认并走 `POST /api/internal/agent/feedback` 唯一出口；不写 MySQL 业务表；评估数字未跑显示「待测」。

**4A · 最小可演示链路**

```
按项目宪法与系统设计 §3.6.1/3.6.2/3.6.4/3.6.14 第 1 步，实现 AI 服务最小链路：
- FastAPI 侧 JWT HS256 共享 secret 校验（PyJWT 本地校验，不做在线 introspect），user_id 从 JWT 取。
- LLMProvider 抽象 + 国内 OpenAI 兼容端点双供应商可切，API Key 走环境变量，dev 可用固定 seed 的低价模型。
- context_build：前端只传 questionId/kpId/attemptId/entryPoint 等 ids，学情由服务端调 Java 学情快照接口补全，客户端伪造学情无效；按 §3.6.4 token 预算表组装与裁剪。
- 一键专属解答 POST /api/ai/ask 与 POST /api/ai/chat(SSE)：SSE 事件按 API §5（token/citation/tool_call/action_summary/done + error/refused），逐字吐字、心跳、done 必达；Nginx §7 不缓冲。
- 配额：Python 二次校验 ai:quota:{uid}:{date} 20 轮/日，超限 6002；AI 服务不可用 6003 时刷题/错题/计划照常可用。
- 防幻觉：标准答案只认 question.answer，LLM 不产生答案；每轮回答带 source_code 引用角标；低相似度 τ=0.45 触发 refused(6001) 并给建议考点而非空白。
验收：curl 观察 SSE 不缓冲且 done 必达；伪造 user_id/学情被拒；配额第 21 轮返回 6002；停掉 ai 容器后 Java 侧主流程仍可用。
边界：本批不做 Checkpointer、不做 Qdrant、不做 16 工具、不做 Planner/Exporter；不改 docs/。
结束输出交付声明。
```

**4B · 状态编排与记忆**

```
按项目宪法与系统设计 §3.6.2/3.6.3/3.6.5/3.6.14 第 2~3 步，在 4A 基础上：
- LangGraph Checkpointer 管 thread 状态，Store 管跨 thread 长期记忆（与 agent_memory 表同步口径）；断线带 threadId 重连 guide_round 不重置。
- 三轮苏格拉底引导状态机：1 提示 / 2 分步框架 / 3 完整解析，中途说「懂了」提前结束；guide_round<3，超限 6004。
- interrupt_before=["export"]，写操作必须人工确认面板后才执行；确认后仍走 feedback 唯一出口落库。
- 构建 Tool Registry（16 个工具，READ / WRITE_CONFIRM 权限分级，名称与 §3.6.7 一致），实现闭环回流：每轮 action_summary 有动作，8 类 actions 全部能被 Java 分发落库，未知 type → 1001；回流率分母按 §3.6.19 口径表。
验收：断线重连后轮次连续；三轮引导跨天不重置；未确认 export 不产生写库；8 类 actions 逐类有落库验证。
边界：不改 Java 侧 feedback 契约以外的内容；不新增工具数量；不改 docs/。
结束输出交付声明。
```

**4C · RAG / Planner / Exporter（求职主打，务必写扎实）**

```
按项目宪法与系统设计 §3.6.6/3.6.8/3.6.9/3.6.10/3.6.14 第 4~6 步，在 4B 基础上：
- 离线索引管道：Java 导入批次标记 → Python 定时跑批只读 MySQL → 按考点结构化切分 → bge-m3 生成 dense+sparse → 写 Qdrant math_knowledge（§4.4 payload 与 ACL）；lock:index:ingest TTL 30min 防并发；在线查询不直连 MySQL 业务表；与 import_batch 增量对齐。
- 在线检索：query 路由/改写 → Qdrant 混合检索 + 元数据过滤(exam_type/kp_id/year/q_type + owner_user_id IN (0,uid)) + RRF(k=60) Top30 → BGE-Reranker-v2-m3 Top5；★ RRF 没有 α 参数，0.65/0.35 只是离线加权求和对照基线权重，代码注释里写明。
- 引用溯源与拒答：citation 带 source_code，τ=0.45 分级拒答 6001；导出引用校验失败 6005。
- Planner：parse_goal → gap_analysis（考频 × (1-p) × 提分边际难度 ROI，含 λ=0.3 前置补漏项在 4D 接入）→ stage_split → task_gen → interrupt 确认 → version+1；LLM 只出草案，Java 落库与 @Scheduled 每日重排；版本冲突 5001、草案不存在 5002。
- Exporter：Pydantic NoteExport schema → LLM 只组织不新增事实 → 引用校验器逐句核对 → Markdown/PDF/Anki → knowledge_card → Qdrant 个人语料；POST /api/ai/export 走 LLM 计配额，与零 LLM 的 /api/export/tasks 严格区分，互不依赖。
验收：固定 golden set 测 Recall@K / nDCG@10 / Precision@3 分层定位瓶颈；引用角标可点回 sourceCode；低相似度 refused 有兜底话术；interrupt 未确认时计划版本号不变。
边界：不把 key_point 当 keyExpression 校验基准；不让 LLM 在切分/转换时改写题干或生成答案；不改 docs/。
结束输出交付声明。
```

**4D · 增强能力与评估（简历数字从这里出）**

```
按项目宪法与系统设计 §3.6.15~3.6.19 / §3.6.14 第 7~10 步，在 4C 基础上：
- 事件驱动主动智能体：5 类事件由 Java 确定性判定，SETNX agent:event:{uid}:{type}:{date} 幂等、≤3 条/日、计入 ai:quota；POST /api/internal/ai/events 以 trigger=EVENT 进同一张 StateGraph；只给建议动作不自动写库；AI 挂了走规则模板且 degraded=1。
- explain_reason 可解释推荐：Java 产 RecommendReason 数字原值，LLM 只转述，verify 比对驳回；GET /api/ai/recommend/reason。
- 假设-验证（5 枚举假设 + 1 道 tags.diagnostic_for 最小诊断题 + 规则判分，confidence<0.6 跳过）；前置依赖补漏（kp_closure 上溯 max_depth=3、p<0.5 插补漏任务、lock:kp:backtrace 7d 去重）。
- 评估：golden.jsonl 120~200 条版本化 → eval_run/eval_sample → RAGAS(Faithfulness / Answer Relevancy / Context Precision / Recall) + 分层指标 → CI 门控 Faithfulness ≥ 0.80；LangSmith 免费层 trace 与成本观测；GET /api/ai/eval/runs 给 /eval 页供数。
★ 未跑出来的指标一律显示「待测」，禁止填看起来合理的数字；简历数字必须对照 eval_run/eval_sample 可复现，附样本量与对照组口径（golden set 版本、30 人 × 2 周 A/B）。评估跑批设月度 LLM 预算上限。
验收：同一事件重复触发被丢弃；NUM2 下推荐理由不出现越纲考点；推荐理由 LLM 输出数字与 Java reason_json 原值一致；评估跑批有真实 eval_run 记录可查。
边界：不实现 B1/B2；不编造实测数字；不改 docs/。
结束输出交付声明。
```

### Step 5 · 前端接真实接口（分 5A / 5B 两批）

**投喂**：`03-UI原型/overview.html`（`prototype-config` 页面清单）、`assets/app.css`（视觉 token）、`assets/app.js`（壳体与演示数据口径）、本批涉及的页面 HTML（只读）、`02-API文档.md` §9 阶段三对接点 + §2 + §5、本文件 §1.1.1 与 §4.1 映射表。

> 先贴 5A，验收通过再开新会话贴 5B。原型是 23 个独立 HTML，不是单文件 `index.html`。

**5A · 考生端 16 页**

```
按项目宪法完成 Step 5A：把新原型的考生端 16 个功能页接上真实接口。页面清单以 overview.html 的 prototype-config 为准（入口 2 / 学习 7 / 复盘 3 / 规划 3 / 工具 1），不增不减、不改原型文件。

- 页面清单：login.html、diagnostic.html、home.html、practice.html、question.html、ai-tutor.html、kp.html、formulas.html、wrong.html、report.html、notes.html、plan.html、mock.html、heatmap.html、collections.html，共 15 个文件 16 个形态（question.html 的 q1/q3/q11/q12/q16 等 ?id= 是同一页不同题型状态，不是多页；overview 把它按两种题型各列一条）。
- 路由映射：把 .html 相对路径、?id= 与 #锚点转成 Vue Router 路由与参数；data-page / data-title / data-crumb 对应路由元信息与面包屑；data-shell 区分前后台壳体（5A 只做前台壳体）。
- 正式实现走 npm 依赖 Element Plus + ECharts + KaTeX；把 assets/app.css 的 :root 变量移植为前端主题变量（--accent #c2402a 朱砂红、--paper #f4f1ea 纸感底、--ink #16202f 深色 236px 侧栏、衬线区块标题、1px 细边框、圆角 8~12px、正文 12~13px 紧凑字阶）；不引入 Tailwind browser / Iconify CDN，图标换成 Element Plus 图标或本地图标组件；保留可读 LaTeX 作为公式降级文本。
- 逐页按 §4.1 映射表对齐接口；统一响应 §2.1、分页 §2.2、枚举 §2.3、错误码 §2.4、LaTeX 字段约定 §2.5；AI 抽屉与 ai-tutor.html 按 §5 SSE 事件按 token 追加文本，不截断 HTML 标签，心跳、断线带 threadId 重连且 guide_round 不重置、done 必达。
- 状态齐全：2004/2005/3002/3004/3005/4004/4006/4007/1005/5001/6001/6002/6003/6004/1006 等错误各有界面；6003 降级时只把 AI 按钮置灰并说明，刷题/错题/计划照常可用；空/加载/禁用/无权限/冲突/撤销态都要有。
- 防幻觉：数值由模板渲染、引用角标可见、拒答态有兜底话术、未跑指标显示「待测」；window.MathPrepData 与 eval.html 的 0.86 / +9.4pt 都是演示占位，不得当真实结果输出。
- 口径按 §1.1.1 裁决：AI 日配额显示 20 轮/日（不是 30）；不按 admin-questions.html 的 CSV/JSONL 文案在前台实现任何导入入口。

验收：npm run build 通过；按 §4.1 映射表逐页核对接口；NUM2 下概率统计/级数节点隐藏、热力图行数变化；question.html 的 AI 抽屉能看到 action_summary 回流动作卡而非纯聊天气泡；大题分步折叠/三档自评/关键结论输入/通过率与卡点步骤齐全；mock.html 的 RUNNING 与 SUBMITTED 界面明显不同且 RUNNING 不出现答案解析；SSE 逐字不缓冲。

边界：不新增页面、不改 docs/、不引入外部 CDN、不把 mock 数据当完成、不实现 §1.1.1 C4 超契约能力。
结束输出交付声明。
```

**5B · 后台 7 页**

```
按项目宪法完成 Step 5B：把新原型的后台 7 页接真实接口。页面清单：admin.html、admin-questions.html、admin-corrections.html、admin-kp.html、admin-users.html、admin-ops.html、eval.html（eval 在 overview.html 里归「后台管理」组）。沿用 5A 的路由、主题变量与壳体方案，data-shell="admin" 走后台壳体。

- 逐页按 §4.1 映射表对齐 §3.10 ADMIN 接口与 §4.7 评估接口；ADMIN 角色校验、独立路径、操作审计、二次确认、写操作记操作者；2004 显示无权限页而不是隐藏菜单了事。
- C1：admin-questions.html 的导入区按 API §3.10 v1.3 实现为接收 数学X_YYYY.json 源格式（不是 CSV/JSONL），展示 3007 的 pending.byQuestion 明细、3003 重复、3002 越纲、import_batch 批次与逐行错误日志；原型旧文案在交付声明里列为「原型待改」，不要照着做 CSV/JSONL 解析器。
- C2：配额相关界面显示 20 轮/日；admin-users.html 的「默认 30 次」是原型演示值。
- C4 边界：用户管理/注销/配额调整、动态配置/主备 LLM 切换、手写卡片新建编辑、纠错回放重算进度等原型交互在 API §0.3 / §3.10 无对应接口，只做只读展示与占位说明，不新增接口、不新增表、不伪造写操作；在交付声明里逐条列为「待拍板」。
- eval.html 数据来源 GET /api/ai/eval/runs，未跑出的指标显示「待测」，门控 Faithfulness ≥ 0.80；折线与版本对比用 ECharts 接真实 eval_run 数据。

验收：npm run build 通过；ADMIN 与 USER 角色、菜单、按钮、数据范围权限区分；导入区按源格式 JSON 走通 3007/3003；eval 页无真实跑批时显示「待测」；跨页流程「导入 → 查错 → 补分步解析 → 重建索引 → 跑评估」的界面连线完整；原型 C4 超契约项均已在交付声明中列出而非被悄悄实现。

边界：不新增接口/表/页面；不改 docs/；不把 C4 待拍板能力做成假实现；不引入外部 CDN。
结束输出交付声明。
```

---

## 4. 上下文投喂清单（避免一次塞 1700 行）

| Step | 必喂 | 可选 |
|---|---|---|
| 0 | 系统设计 §3.1/§3.4/§3.5/§4.3 全量 DDL/§5.1；API §2.1/§2.4/§7 | 系统设计 §4.2 ER 图 |
| 1 | 系统设计 §4.3.9；API §3.10 全节/§2.4/§10 v1.3 行 | 源样例 JSON（只读，1 套卷） |
| 2 | API §3.1~§3.9（重点 §3.5）/§2 全节/§8；系统设计 §4.3.6/§4.3.8/§4.5/§5.2 | 系统设计 §3.6.1/§3.6.10 |
| 3 | API §3.12~§3.16/§2.3/§2.4/§8；系统设计 §4.3.7/§4.3.8 | 系统设计 §6 v1.3 行 |
| 4A | 系统设计 §3.6.1/3.6.2/3.6.4/3.6.10/3.6.12；API §4.1/§4.2/§4.9/§5/§7/§8 | 系统设计 §4.4 |
| 4B | 系统设计 §3.6.2/3.6.3/3.6.5/3.6.7/3.6.19；API §6 feedback actions 与工具→接口映射 | 系统设计 §4.3.5 |
| 4C | 系统设计 §3.6.6/3.6.8/3.6.9/3.6.10/§4.4/§4.5；API §4.3/§4.4/§4.5 | 系统设计 §6 检索质量行 |
| 4D | 系统设计 §3.6.15~3.6.19/§3.6.14；API §4.6/§4.7/§4.8/§10 | 系统设计 §6 v1.1 行 |
| 5A | `overview.html` 页面清单、`assets/app.css` / `assets/app.js`、考生端 15 个 HTML（只读）；API §9 对接点/§2/§5；本文件 §1.1.1 + §4.1 | 对应页面 HTML 的局部片段 |
| 5B | 后台 7 个 HTML（只读）；API §3.10/§4.7/§0.3；系统设计 §4.3.8/§4.3.9；本文件 §1.1.1 + §4.1 | API §7 Nginx、§8 限流 |

**投喂技巧**：先给目录/章节标题让 AI 说「我需要哪几节」，再只贴那几节；比整份文件塞进去更不容易被无关内容带偏。原型有 23 个 HTML 共约 7900 行，**不要整目录塞**，按 5A / 5B 分批给对应页面。

### 4.1 页面 → API 章节映射表（Step 5 专用）

> 原型页内没有写 `§` 标注，所以「逐页核对接口」改用本表；编号一律用文件名。

| 原型页 | 组 | 主要接口（API 章节） |
|---|---|---|
| `login.html` | 入口 | §3.1 认证、§3.2 档案 |
| `diagnostic.html` | 入口 | §3.2 `profile/diagnose`；诊断卷模式 §3.12 |
| `home.html` | 学习 | §3.8 `plan/today`、§3.7 `mastery/radar` 与 `report/weekly`、§3.9 推荐 |
| `practice.html` | 学习 | §3.4 `papers/{id}/grid`、`questions` |
| `question.html` | 学习 | §3.4 `questions/{id}`、§3.5 `attempts`（含 §3.5.2 分步）、§4.1 `chat` / §4.2 `ask`（AI 抽屉） |
| `ai-tutor.html` | 学习 | §4.1 `chat`(SSE)、§4.2 `ask`、§4.5 `memory`、§4.4 `export` |
| `kp.html` | 学习 | §3.3 `kp/tree`、`kp/frequency` |
| `formulas.html` | 学习 | §3.14 `formulas`、`related-questions` |
| `wrong.html` | 复盘 | §3.6 `wrong-book` / `review` |
| `report.html` | 复盘 | §3.7 `report/weekly`、`mastery/radar` |
| `notes.html` | 复盘 | §4.4 `ai/export`（`note_export` / `knowledge_card`） |
| `plan.html` | 规划 | §3.8 `plan`、§4.3 `ai/plan/adjust`、§3.9 推荐、§4.8 推荐理由 |
| `mock.html` | 规划 | §3.12 整卷模考 |
| `heatmap.html` | 规划 | §3.13 `stats/heatmap`、§3.4 `questions?kpId=&year=` |
| `collections.html` | 工具 | §3.15 `lists` / `flags`、§3.4 `hideAnswer=true` |
| `admin.html` | 后台 | §3.10 `admin/health` |
| `admin-questions.html` | 后台 | §3.10 源格式导入（v1.3）、题目/批次维护 |
| `admin-corrections.html` | 后台 | §3.10 `correction`、系统设计 §4.3.8 内容纠错闭环 |
| `admin-kp.html` | 后台 | §3.3 考点、§3.10 考点与考频维护 |
| `admin-users.html` | 后台 | §3.10（部分）；用户管理/配额调整/注销属 **C4 待拍板** |
| `admin-ops.html` | 后台 | §3.10 审计/导出队列/索引重建、§3.16 导出、§7 Nginx；动态配置与主备切换属 **C4** |
| `eval.html` | 后台 | §4.7 `ai/eval/runs`、§4.8 推荐理由 |

---

## 5. 纠偏话术库（跑偏时直接粘）

| 场景 | 直接粘这句 |
|---|---|
| 一次性生成太多 | 「停下。回滚本轮未验收的改动，只做 Step X 列出的文件，给我改动清单后再动手。」 |
| 擅自加依赖/换栈 | 「你引入了契约里没有的依赖/版本，列出来源章节；没有来源就撤销并说明替代方案，等我确认。」 |
| 改了字段名/枚举/错误码 | 「字段名与枚举必须逐字对齐 API §2.3 与设计 §4.3，逐个 diff 给我看，改回定版值。」 |
| 文档矛盾被 AI 自行裁决 | 「这是文档冲突，不要自己选口径。把两处文件+章节+原文列出来，停下等我拍板。」 |
| 改了 docs/ 或原型 | 「docs/ 是只读契约区（含 03-UI原型/ 的 23 个 HTML、assets/、upload/），撤销对它的全部修改，把问题写成待拍板清单给我。」 |
| 扩了/删了页面 | 「页面清单严格等于 overview.html 的 23 条，不增不减；也不要实现 B1/B2/C4/草稿演算/番茄钟/工程交付层。删掉超范围部分。」 |
| 照搬原型 CDN 或旧口径 | 「原型 CDN 只用于离线预览，正式实现走 npm 依赖；导入格式按 数学X_YYYY.json、配额按 20 轮/日，别照 admin-questions.html 的 CSV/JSONL 与 30 次做。」 |
| mock 冒充完成 | 「把 mock、硬编码、TODO 换成真实调用，跑通验证命令并把真实输出贴回来，否则不算完成。」 |
| 编造实测数字 | 「评估指标没跑出来就显示『待测』，不要填看起来合理的数字；简历数字必须能对照 eval_run 复现。」 |
| 跨层写库 | 「ai-service 不写 MySQL 业务表，Java 不碰 Qdrant；按 §1.4 服务边界改回来。」 |
| LLM 顺手改写题干/答案 | 「导入转换只做结构映射与清洗，答案事实一律来自源文件；key_point 只作候选，撤销所有生成式改写。」 |
| 验收被粉饰 | 「不要写『应该会通过』，把实际执行命令、退出码与输出贴回来；失败就如实报并定位。」 |
| 想不起来约束 | 「重读 docs/04-VibeCoding提示词与边界.md §1，逐条确认本轮没有违反，再继续。」 |

---

## 6. 验收总表（Step → API §10 自测要点）

| Step | 必过的验收组 |
|---|---|
| 0 | 部署（Compose 一键起、SSE 不缓冲、`deny all` 生效）；6 容器健康；三端 build/test 通过 |
| 1 | v1.3 题源导入整行（3007 整批不落库 / 3003 / pending.byQuestion / \rule 清洗 / `$1$`→`1` / PRE_2009 不进考频 ROI / import_batch 与 index/rebuild 增量对齐） |
| 2 | 鉴权、大纲隔离、客观题判分、大题 B+C+D、v1.2 幂等契约、闭环回流、防幻觉、配额、降级、v1.2 回流与口径 |
| 3 | v1.1 模考 / 热力图速查 / 题单导出；v1.2 模考公平性（五路径屏蔽 4007）、状态机与拆码 |
| 4A~4C | SSE（逐字/心跳/断线重连/done）、配额 6002、降级 6003、防幻觉 6005、闭环回流、推荐理由数字一致性、检索质量分层指标 |
| 4D | v1.1 增强能力验证行、v1.1 实测数字（golden set 版本化 + CI 门控通过率、30 人×2 周口径可复现） |
| 5A | 按 §4.1 映射表逐页核对接口；大纲隔离（NUM2 隐藏概率/级数、热力图行数变化）；`question.html` 的 AI 抽屉有 action_summary 回流动作卡；大题分步折叠/三档自评/通过率与卡点步骤；`mock.html` RUNNING 不出现答案解析；SSE 逐字不缓冲；错误态/降级态/防幻觉/视觉 token/响应式与可访问性 |
| 5B | ADMIN 与 USER 权限区分、2004 无权限页、§3.10 源格式导入走通 3007/3003、审计与二次确认、`eval.html` 无跑批显示「待测」、跨页流程连线完整、C4 超契约项已列待拍板而非假实现 |

**工程层三条兜底**（每步提交前都过）：`docker compose up -d` 能起；`/api/ai/` SSE 不缓冲；`mysqldump` 备份恢复演练做过一次。

---

## 7. 最后提醒（求职向）

- 这个项目在简历上的价值集中在 **§3.6**：有状态编排（Checkpointer / Store / interrupt）、工具分级与闭环回流、混合检索 + 重排 + 引用溯源 + 分级拒答、RAGAS 门控与可复现实测数字。别让 vibe-coding 把这部分写成「一个聊天框调 LLM」。
- **评估数字必须实测**：编数字在追问「样本量多少、对照组怎么设、指标怎么算」时一定会露馅。`golden.jsonl` 版本、跑批记录、样本量与口径要能一条条翻出来。
- 每完成一个 Step 顺手记一句「设计决策 + 为什么」，面试讲的就是这些边界（为什么按故障域拆双服务、为什么 LLM 不碰判分、为什么大题不写 mastery、为什么模考不双计），不是代码量。

---

> 本文件不新增功能、不改契约、不新增原型页面；只把已定版设计翻译成编码阶段的提示词与边界。**已按 `03-UI原型/` 换版后的多页高保真原型对齐**，差异与四处冲突见 §1.1.1。B1 / B2 / C4 拍板后，先更新 `01-系统设计文档.md` 与 `02-API文档.md`（必要时也包括原型文案），再来改本文件的范围表与冲突裁决列。
