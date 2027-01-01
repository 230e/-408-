-- 考研数学智能刷题平台 · 数据库初始化脚本
-- 契约来源：docs/01-系统设计文档.md §4.3（表名/字段名/类型/索引/位掩码不得增删改）
-- 引擎/字符集：InnoDB + utf8mb4

CREATE DATABASE IF NOT EXISTS kymath DEFAULT CHARACTER SET utf8mb4;
USE kymath;

-- ========== §4.3.1 用户与认证 ==========
DROP TABLE IF EXISTS sys_user;
CREATE TABLE sys_user (
  id            BIGINT PRIMARY KEY AUTO_INCREMENT,
  email         VARCHAR(128) NOT NULL UNIQUE COMMENT '登录账号，唯一',
  password_hash VARCHAR(100) NOT NULL COMMENT 'BCrypt(cost=10)，绝不存明文',
  nickname      VARCHAR(32),
  role          VARCHAR(16) NOT NULL DEFAULT 'USER' COMMENT 'USER / ADMIN',
  status        TINYINT NOT NULL DEFAULT 1 COMMENT '1正常 0禁用',
  last_login_at DATETIME(3),
  created_at    DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at    DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户';

DROP TABLE IF EXISTS user_profile;
CREATE TABLE user_profile (
  user_id        BIGINT PRIMARY KEY COMMENT '1:1 关联 sys_user',
  exam_type      VARCHAR(8) NOT NULL COMMENT 'NUM1 / NUM2 / NUM3',
  target_score   SMALLINT COMMENT '目标分数',
  exam_date      DATE COMMENT '考试日期，用于倒排计划',
  daily_minutes  SMALLINT DEFAULT 120 COMMENT '每日可用分钟',
  daily_questions SMALLINT NOT NULL DEFAULT 20 COMMENT '每日刷题目标（道）',
  diagnose_done  TINYINT DEFAULT 0 COMMENT '是否完成新手诊断卷',
  current_stage  VARCHAR(16) DEFAULT 'BASE' COMMENT 'BASE / REINFORCE / SPRINT',
  created_at     DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at     DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  CONSTRAINT fk_profile_user FOREIGN KEY (user_id) REFERENCES sys_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='学习档案';

-- ========== §4.3.2 知识图谱与题库 ==========
DROP TABLE IF EXISTS knowledge_point;
CREATE TABLE knowledge_point (
  id               BIGINT PRIMARY KEY AUTO_INCREMENT,
  subject          VARCHAR(16) NOT NULL DEFAULT 'MATH' COMMENT '预留 MATH / CS408',
  parent_id        BIGINT NULL COMMENT '自关联',
  path             VARCHAR(255) NOT NULL COMMENT 'math/calculus/limit/equiv_infinitesimal',
  level            TINYINT NOT NULL COMMENT '1科目 2章 3考点 4原子知识点',
  name             VARCHAR(64) NOT NULL,
  applicable_exams TINYINT NOT NULL COMMENT '位掩码 1=NUM1 2=NUM2 4=NUM3；7=三科共有',
  exam_frequency   DECIMAL(6,2) COMMENT '历年平均分值/考频，用于手风琴标注',
  difficulty_avg   DECIMAL(3,2),
  summary          VARCHAR(512) COMMENT '考点说明',
  match_keywords   VARCHAR(255) COMMENT '知识点练习关键词，逗号分隔',
  sort_no          INT DEFAULT 0,
  INDEX idx_path (path),
  INDEX idx_parent (parent_id),
  INDEX idx_exams (applicable_exams)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识点图谱';

DROP TABLE IF EXISTS kp_closure;
CREATE TABLE kp_closure (
  ancestor   BIGINT NOT NULL,
  descendant BIGINT NOT NULL,
  depth      TINYINT NOT NULL,
  PRIMARY KEY (ancestor, descendant),
  INDEX idx_desc (descendant)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='图谱闭包表，查子树一次 JOIN';

DROP TABLE IF EXISTS question;
CREATE TABLE question (
  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
  source_code VARCHAR(32) NOT NULL UNIQUE COMMENT '2024-num1-Q17，真题溯源与去重',
  exam_type   VARCHAR(8) NOT NULL COMMENT 'NUM1 / NUM2 / NUM3',
  paper_id    BIGINT COMMENT '所属试卷组（题号墙用）',
  year        SMALLINT NOT NULL,
  q_no        SMALLINT NOT NULL COMMENT '试卷内题号',
  q_type      TINYINT NOT NULL COMMENT '1选择 2填空 3解答/证明',
  score       DECIMAL(4,1) COMMENT '卷面分值，未确认填 NULL',
  stem        TEXT NOT NULL COMMENT 'LaTeX 题干，应用层 JSON 结构',
  answer      TEXT NOT NULL COMMENT '判分唯一真源，LLM 不得改写',
  analysis    TEXT COMMENT '【本站原创解析】不得复制教辅',
  tags        JSON COMMENT '难度/区分度/解法模板/易错陷阱/能力维度',
  difficulty  DECIMAL(3,2),
  img_url     VARCHAR(255),
  batch_id    BIGINT COMMENT '导入批次',
  answer_version SMALLINT NOT NULL DEFAULT 1 COMMENT '答案/解析更正版本，更正时 +1',
  correction_note VARCHAR(255) COMMENT '更正说明与依据',
  corrected_at DATETIME(3) COMMENT '最近一次更正时间',
  created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  INDEX idx_exam_year (exam_type, year, q_no),
  INDEX idx_paper (paper_id, q_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='题目';

DROP TABLE IF EXISTS paper;
CREATE TABLE paper (
  id         BIGINT PRIMARY KEY AUTO_INCREMENT,
  exam_type  VARCHAR(8) NOT NULL,
  year       SMALLINT NOT NULL,
  name       VARCHAR(64) NOT NULL COMMENT '2024 数学一 真题',
  q_count    SMALLINT,
  UNIQUE KEY uk_paper (exam_type, year)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='试卷组，题号墙数据源';

DROP TABLE IF EXISTS question_kp;
CREATE TABLE question_kp (
  question_id BIGINT NOT NULL,
  kp_id       BIGINT NOT NULL,
  weight      DECIMAL(3,2) DEFAULT 1.00 COMMENT '该考点在本题中的权重',
  PRIMARY KEY (question_id, kp_id),
  INDEX idx_kp (kp_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='题目-考点关联';

DROP TABLE IF EXISTS question_media;
CREATE TABLE question_media (
  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
  question_id BIGINT NOT NULL,
  media_type  VARCHAR(16) NOT NULL COMMENT 'IMAGE / VIDEO / SOLUTION',
  url         VARCHAR(512),
  title       VARCHAR(128) COMMENT '「一题多讲」的不同解析/视频标题',
  source_note VARCHAR(255) COMMENT '来源标注，版权留痕',
  INDEX idx_q (question_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='题目配图与多解析资源';

DROP TABLE IF EXISTS import_batch;
CREATE TABLE import_batch (
  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
  file_name   VARCHAR(255),
  operator_id BIGINT,
  total       INT, success INT, failed INT,
  status      VARCHAR(16), error_log TEXT,
  created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='题库导入批次，用于索引增量标记';

-- ========== §4.3.3 作答与学情 ==========
DROP TABLE IF EXISTS attempt;
CREATE TABLE attempt (
  id              BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id         BIGINT NOT NULL,
  question_id     BIGINT NOT NULL,
  correct         TINYINT COMMENT '1对 0错；主观题为 NULL',
  cost_ms         INT COMMENT '作答耗时',
  wrong_type      VARCHAR(16) COMMENT 'CONCEPT / COMPUTE / CARELESS / DECAYED',
  self_rating     TINYINT COMMENT '主观题自评 1会 2卡步骤 3不会',
  answer_snapshot TEXT COMMENT '用户作答内容',
  step_results    JSON COMMENT '大题分步结果 [{seq,self_rate,key_expr,verified}]',
  step_pass_rate  DECIMAL(4,3) COMMENT '步骤通过率 0~1',
  stuck_step_no   SMALLINT COMMENT '卡住的步骤序号',
  next_action     VARCHAR(32) COMMENT '本次触发的下一步动作',
  created_at      DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  INDEX idx_user_time (user_id, created_at),
  INDEX idx_user_q (user_id, question_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='作答记录，最高频写表';

DROP TABLE IF EXISTS mastery;
CREATE TABLE mastery (
  user_id        BIGINT NOT NULL,
  kp_id          BIGINT NOT NULL,
  p              DECIMAL(5,4) NOT NULL DEFAULT 0.20 COMMENT 'BKT 掌握概率',
  level          TINYINT DEFAULT 1 COMMENT '展示用等级 1~5',
  correct_count  INT DEFAULT 0,
  attempt_count  INT DEFAULT 0,
  last_review_at DATETIME(3),
  review_stage   TINYINT DEFAULT 0 COMMENT '艾宾浩斯复习阶段',
  updated_at     DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (user_id, kp_id),
  INDEX idx_level (user_id, p)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='掌握度状态';

DROP TABLE IF EXISTS wrong_book;
CREATE TABLE wrong_book (
  id           BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id      BIGINT NOT NULL,
  question_id  BIGINT NOT NULL,
  wrong_type   VARCHAR(16),
  kp_id        BIGINT COMMENT '归因到的主考点',
  review_count INT DEFAULT 0,
  cleared      TINYINT DEFAULT 0 COMMENT '是否已攻克',
  last_wrong_at DATETIME(3),
  created_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  UNIQUE KEY uk_user_q (user_id, question_id),
  INDEX idx_user_clear (user_id, cleared, last_wrong_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='错题本';

DROP TABLE IF EXISTS review_schedule;
CREATE TABLE review_schedule (
  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id     BIGINT NOT NULL,
  kp_id       BIGINT,
  question_id BIGINT,
  due_at      DATETIME(3) NOT NULL COMMENT '第 1/3/7/15 天复习点',
  stage       TINYINT,
  status      VARCHAR(16) DEFAULT 'PENDING',
  INDEX idx_due (user_id, status, due_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='抗遗忘复习任务（艾宾浩斯）';

DROP TABLE IF EXISTS study_plan;
CREATE TABLE study_plan (
  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id     BIGINT NOT NULL,
  start_date  DATE, end_date DATE,
  goal_json   TEXT COMMENT '目标分数/科类/阶段拆解',
  version     INT DEFAULT 1 COMMENT '每次重排 +1',
  created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  INDEX idx_user (user_id, version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='学习计划';

DROP TABLE IF EXISTS plan_task;
CREATE TABLE plan_task (
  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
  plan_id     BIGINT NOT NULL,
  user_id     BIGINT NOT NULL,
  task_date   DATE NOT NULL,
  task_type   VARCHAR(24) COMMENT 'KP_STUDY / VARIANT_DRILL / REVIEW / MOCK',
  kp_id       BIGINT,
  question_ids TEXT COMMENT 'JSON 数组，今日题目清单',
  est_minutes SMALLINT,
  why         VARCHAR(160) COMMENT '推荐理由（来自 AI 草案或自动加练原因）',
  status      VARCHAR(16) DEFAULT 'PENDING',
  finish_at   DATETIME(3),
  INDEX idx_user_date (user_id, task_date, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='日任务，支持每日自动重排';

DROP TABLE IF EXISTS daily_checkin;
CREATE TABLE daily_checkin (
  id              BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id         BIGINT NOT NULL,
  checkin_date    DATE NOT NULL,
  target_snapshot SMALLINT COMMENT '打卡时的每日目标题数',
  done_snapshot   SMALLINT COMMENT '打卡时已完成题数',
  created_at      DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  UNIQUE KEY uk_user_date (user_id, checkin_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='每日刷题打卡';

-- ========== §4.3.4 智能体与内容 ==========
DROP TABLE IF EXISTS chat_session;
CREATE TABLE chat_session (
  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id     BIGINT NOT NULL,
  question_id BIGINT COMMENT '从哪道题发起的提问',
  thread_id   VARCHAR(64) COMMENT 'LangGraph thread_id',
  title       VARCHAR(128),
  created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  INDEX idx_user (user_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='答疑会话';

DROP TABLE IF EXISTS chat_message;
CREATE TABLE chat_message (
  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
  session_id  BIGINT NOT NULL,
  role        VARCHAR(16) NOT NULL COMMENT 'USER / ASSISTANT / TOOL',
  content     TEXT,
  citations   TEXT COMMENT 'JSON，引用 source_code 列表',
  tokens_in   INT, tokens_out INT,
  refused     TINYINT DEFAULT 0 COMMENT '是否触发拒答',
  created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  INDEX idx_session (session_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='对话消息';

DROP TABLE IF EXISTS agent_memory;
CREATE TABLE agent_memory (
  id         BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id    BIGINT NOT NULL,
  kind       VARCHAR(24) NOT NULL COMMENT 'FACT / PREFERENCE / STUBBORN_MISTAKE',
  content    TEXT NOT NULL COMMENT '跨会话长期记忆',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  INDEX idx_user_kind (user_id, kind)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='长期记忆';

DROP TABLE IF EXISTS knowledge_card;
CREATE TABLE knowledge_card (
  id         BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id    BIGINT NOT NULL,
  kp_id      BIGINT,
  title      VARCHAR(128),
  content    TEXT COMMENT '用户笔记 / AI 沉淀的知识卡片',
  source     VARCHAR(16) DEFAULT 'USER' COMMENT 'USER / AI',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  INDEX idx_user_kp (user_id, kp_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识卡片';

-- ========== §4.3.5 智能体链路增补表 ==========
DROP TABLE IF EXISTS agent_tool_call;
CREATE TABLE agent_tool_call (
  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
  session_id  BIGINT NOT NULL,
  user_id     BIGINT NOT NULL,
  tool_name   VARCHAR(64) NOT NULL,
  permission  VARCHAR(16) NOT NULL COMMENT 'READ / WRITE_CONFIRM',
  args_json   TEXT,
  result_json TEXT,
  confirmed   TINYINT DEFAULT 1,
  latency_ms  INT,
  created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  INDEX idx_session (session_id, id),
  INDEX idx_user_tool (user_id, tool_name, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='工具调用审计';

DROP TABLE IF EXISTS note_export;
CREATE TABLE note_export (
  id           BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id      BIGINT NOT NULL,
  session_id   BIGINT,
  kp_id        BIGINT,
  export_type  VARCHAR(16) NOT NULL COMMENT 'MARKDOWN / PDF / ANKI_CSV',
  title        VARCHAR(128),
  content      TEXT COMMENT '结构化笔记正文（LaTeX）',
  citations    TEXT COMMENT 'JSON，source_code 列表，引用校验结果',
  card_id      BIGINT COMMENT '落库后的 knowledge_card.id',
  indexed      TINYINT DEFAULT 0 COMMENT '是否已写入 Qdrant 个人语料',
  created_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  INDEX idx_user (user_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='笔记导出记录与引用校验留痕';

DROP TABLE IF EXISTS plan_draft;
CREATE TABLE plan_draft (
  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id     BIGINT NOT NULL,
  plan_id     BIGINT COMMENT '确认后关联的 study_plan',
  trigger     VARCHAR(24) COMMENT 'GENERATE / ADJUST / DAILY_REBALANCE',
  reason      TEXT COMMENT '自然语言调整理由或重排依据',
  draft_json  TEXT NOT NULL COMMENT 'LLM 生成的草案，未确认前不写正式表',
  status      VARCHAR(16) DEFAULT 'PENDING' COMMENT 'PENDING / CONFIRMED / REJECTED',
  created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  INDEX idx_user (user_id, status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='计划草案';

DROP TABLE IF EXISTS agent_event;
CREATE TABLE agent_event (
  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id     BIGINT NOT NULL,
  event_type  VARCHAR(24) NOT NULL COMMENT 'WRONG_ANSWER / MASTERY_DECAY / PLAN_OVERDUE / REVIEW_DUE / DIAGNOSTIC_DONE',
  event_key   VARCHAR(96) NOT NULL COMMENT '幂等键',
  thread_id   VARCHAR(64) COMMENT 'evt:{uid}:{type}:{date}',
  payload     TEXT COMMENT '触发时的确定性判定数据',
  suggested_action VARCHAR(32) COMMENT '建议动作，用户确认后才落正式表',
  confirmed   TINYINT DEFAULT 0,
  degraded    TINYINT DEFAULT 0 COMMENT 'AI 服务不可用时是否走规则模板降级',
  created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  UNIQUE KEY uk_event_key (event_key),
  INDEX idx_user (user_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='主动智能体事件留痕与幂等';

DROP TABLE IF EXISTS hypothesis_test;
CREATE TABLE hypothesis_test (
  id             BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id        BIGINT NOT NULL,
  session_id     BIGINT,
  attempt_id     BIGINT,
  kp_id          BIGINT NOT NULL,
  hypothesis     VARCHAR(32) NOT NULL,
  evidence       TEXT,
  confidence     DECIMAL(4,3),
  diagnosis_qid  BIGINT COMMENT '最小诊断题 question.id',
  verified       TINYINT COMMENT 'NULL 待验证 / 1 成立 / 0 被推翻',
  conclusion     VARCHAR(32),
  created_at     DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  INDEX idx_user_kp (user_id, kp_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='错因假设与验证结果';

DROP TABLE IF EXISTS recommend_log;
CREATE TABLE recommend_log (
  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id     BIGINT NOT NULL,
  session_id  BIGINT,
  action      VARCHAR(32) NOT NULL,
  kp_id       BIGINT,
  rule_code   VARCHAR(32) NOT NULL,
  reason_json TEXT NOT NULL COMMENT 'Java 侧原始理由，数值唯一真源',
  citations   TEXT COMMENT 'JSON，source_code 列表',
  adopted     TINYINT COMMENT '用户是否采纳该推荐',
  created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  INDEX idx_user_action (user_id, action, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='可解释推荐留痕';

DROP TABLE IF EXISTS eval_run;
CREATE TABLE eval_run (
  id             BIGINT PRIMARY KEY AUTO_INCREMENT,
  git_sha        VARCHAR(48),
  prompt_version VARCHAR(32),
  corpus_version VARCHAR(32),
  model          VARCHAR(64),
  tau            DECIMAL(4,3),
  sample_count   INT,
  metrics_json   TEXT COMMENT '各层指标汇总',
  passed         TINYINT COMMENT '是否通过 CI 门控',
  created_at     DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  INDEX idx_created (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='评估运行记录';

DROP TABLE IF EXISTS eval_sample;
CREATE TABLE eval_sample (
  id           BIGINT PRIMARY KEY AUTO_INCREMENT,
  run_id       BIGINT NOT NULL,
  golden_id    VARCHAR(48),
  query        TEXT,
  metrics_json TEXT COMMENT '逐条 RAGAS / 检索指标',
  answer       TEXT,
  citations    TEXT,
  latency_ms   INT,
  cost         DECIMAL(8,4),
  created_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  INDEX idx_run (run_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='逐样本评估结果';

-- ========== §4.3.7 圈定功能增补表 ==========
DROP TABLE IF EXISTS mock_exam;
CREATE TABLE mock_exam (
  id              BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id         BIGINT NOT NULL,
  paper_id        BIGINT NOT NULL,
  exam_type       VARCHAR(8) NOT NULL,
  started_at      DATETIME(3) NOT NULL COMMENT '服务端计时起点，前端不可篡改',
  duration_sec    INT NOT NULL DEFAULT 10800,
  submitted_at    DATETIME(3),
  status          VARCHAR(16) NOT NULL DEFAULT 'ONGOING' COMMENT 'ONGOING / SUBMITTED / EXPIRED',
  objective_score DECIMAL(5,2) COMMENT '客观题规则判分累加',
  subjective_rate DECIMAL(4,3) COMMENT '主观题自评折算比率',
  time_dist       JSON COMMENT '逐题耗时分布',
  created_at      DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  INDEX idx_user_time (user_id, started_at),
  INDEX idx_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='整卷限时模考';

DROP TABLE IF EXISTS mock_exam_item;
CREATE TABLE mock_exam_item (
  id              BIGINT PRIMARY KEY AUTO_INCREMENT,
  mock_id         BIGINT NOT NULL,
  question_id     BIGINT NOT NULL,
  q_no            SMALLINT,
  answer_snapshot TEXT COMMENT '用户作答内容，恢复现场用',
  step_results    JSON COMMENT '大题分步结果',
  correct         TINYINT COMMENT '客观题规则判分；大题为 NULL',
  self_rating     TINYINT,
  cost_ms         INT,
  updated_at      DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  UNIQUE KEY uk_mock_q (mock_id, question_id),
  INDEX idx_mock (mock_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='模考逐题作答快照';

DROP TABLE IF EXISTS question_list;
CREATE TABLE question_list (
  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id     BIGINT NOT NULL,
  name        VARCHAR(64) NOT NULL,
  description VARCHAR(255),
  created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  INDEX idx_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户自定义题单';

DROP TABLE IF EXISTS question_list_item;
CREATE TABLE question_list_item (
  list_id     BIGINT NOT NULL,
  question_id BIGINT NOT NULL,
  sort_no     INT DEFAULT 0,
  added_at    DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (list_id, question_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='题单条目';

DROP TABLE IF EXISTS user_question_flag;
CREATE TABLE user_question_flag (
  user_id     BIGINT NOT NULL,
  question_id BIGINT NOT NULL,
  flag_type   VARCHAR(16) NOT NULL COMMENT 'FAVORITE / REDO / MISSED',
  note        VARCHAR(255),
  created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (user_id, question_id, flag_type),
  INDEX idx_user_type (user_id, flag_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='收藏 / 二刷标记';

DROP TABLE IF EXISTS formula_card;
CREATE TABLE formula_card (
  id                BIGINT PRIMARY KEY AUTO_INCREMENT,
  kp_id             BIGINT COMMENT '挂到考点，可一键跳对应真题',
  title             VARCHAR(128) NOT NULL,
  latex             TEXT NOT NULL COMMENT 'LaTeX，前端 KaTeX 渲染',
  plain_text        TEXT COMMENT '纯文本，供离线索引切片',
  category          VARCHAR(24) COMMENT 'LIMIT / DERIVATIVE / INTEGRAL / SERIES / MATRIX / PROB ...',
  applicable_exams  TINYINT NOT NULL DEFAULT 7 COMMENT '位掩码',
  usage_note        VARCHAR(255) COMMENT '适用条件与常见误用',
  source            VARCHAR(16) DEFAULT 'ORIGINAL',
  created_at        DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  INDEX idx_kp (kp_id), INDEX idx_category (category)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='公式定理速查卡片';

DROP TABLE IF EXISTS export_task;
CREATE TABLE export_task (
  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id     BIGINT NOT NULL,
  kind        VARCHAR(24) NOT NULL COMMENT 'WRONG_BOOK_PDF / MASTERY_CSV / REPORT_PDF',
  params      JSON COMMENT '筛选条件',
  status      VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / RUNNING / DONE / FAILED / EXPIRED',
  file_path   VARCHAR(255) COMMENT '本地磁盘路径，走一次性下载令牌',
  file_size   INT,
  expire_at   DATETIME(3) COMMENT '默认 24h，定时清理',
  created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  INDEX idx_user_time (user_id, created_at), INDEX idx_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='学情导出任务';
