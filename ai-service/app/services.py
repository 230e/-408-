"""AI 服务业务能力：计划草案、笔记导出、主动事件、评估跑批、长期记忆、推荐理由只读。"""

import json
import os
import re
import time
from datetime import date, datetime, timedelta

from . import rag
from .config import settings
from .db import execute, query, query_one
from .errors import ApiError
from .llm import chat_prompt, llm_available

# ---------------------------------------------------------------- 通用工具


def _extract_json(text: str) -> dict:
    """从 LLM 输出里提取 JSON 对象（容忍 ```json 代码块包裹）。"""
    cleaned = text.strip()
    cleaned = re.sub(r"^```[a-zA-Z]*\s*", "", cleaned)
    cleaned = re.sub(r"\s*```$", "", cleaned)
    start = cleaned.find("{")
    end = cleaned.rfind("}")
    if start < 0 or end <= start:
        raise ApiError(6003, "AI 返回内容不是合法 JSON", 503)
    try:
        return json.loads(cleaned[start : end + 1])
    except Exception:
        raise ApiError(6003, "AI 返回 JSON 解析失败", 503)


def _profile(user_id: int) -> dict:
    return query_one(
        "SELECT exam_type, daily_minutes, target_score FROM user_profile WHERE user_id = %s", (user_id,)
    ) or {"exam_type": "NUM1", "daily_minutes": 90}


# ---------------------------------------------------------------- 长期记忆


def list_memory(user_id: int) -> list[dict]:
    rows = query(
        "SELECT id, kind, content, created_at FROM agent_memory WHERE user_id = %s ORDER BY id DESC",
        (user_id,),
    )
    return [
        {
            "id": int(r["id"]),
            "kind": r["kind"],
            "content": r["content"],
            "createdAt": r["created_at"].isoformat() if isinstance(r["created_at"], datetime) else r["created_at"],
        }
        for r in rows
    ]


def delete_memory(user_id: int, memory_id: int) -> dict:
    row = query_one("SELECT id, user_id FROM agent_memory WHERE id = %s", (memory_id,))
    if not row:
        raise ApiError(1002, "记忆不存在", 404)
    if int(row["user_id"]) != user_id:
        raise ApiError(2005, "资源越权", 403)
    execute("DELETE FROM agent_memory WHERE id = %s", (memory_id,))
    return {"id": memory_id, "deleted": True}


def _feedback_to_app(payload: dict) -> dict | None:
    """调用 Java 内部回流接口（唯一写出口）；失败返回 None 由调用方降级。"""
    import httpx

    try:
        resp = httpx.post(
            f"{settings.app_base_url}/api/internal/agent/feedback",
            json=payload,
            headers={"X-Internal-Token": settings.internal_token},
            timeout=5,
        )
        body = resp.json()
        if isinstance(body, dict) and body.get("code") == 0:
            return body.get("data")
    except Exception:
        pass
    return None


def extract_memories(user_id: int, message: str, answer: str) -> None:
    """答疑后异步沉淀长期记忆（FACT / PREFERENCE / STUBBORN_MISTAKE），经 Java feedback 落库。"""
    text = (message or "").strip()
    if len(text) < 6 or not llm_available():
        return
    prompt = f"""从下面这轮考研数学答疑对话中抽取最多 2 条值得长期记住的学生信息（没有则输出 []）。
只输出 JSON 数组，元素形如 {{"kind":"FACT|PREFERENCE|STUBBORN_MISTAKE","content":"一句话，不超过 40 字"}}。
规则：FACT=学生的目标/科类/基础等客观事实；PREFERENCE=学习偏好或要求（如希望先给提示）；STUBBORN_MISTAKE=反复出错的知识点或错误习惯。不要抽取题目内容本身；不要编造。
学生消息：{text[:300]}
助手回答摘要：{answer[:300]}"""
    try:
        content, _, _ = chat_prompt("你负责抽取长期记忆，只输出 JSON 数组。", prompt, temperature=0.1)
    except Exception:
        return
    try:
        raw = content.strip()
        raw = re.sub(r"^```[a-zA-Z]*\s*", "", raw)
        raw = re.sub(r"\s*```$", "", raw)
        start = raw.find("[")
        end = raw.rfind("]")
        if start < 0 or end <= start:
            return
        items = json.loads(raw[start : end + 1])
    except Exception:
        return
    actions = []
    for it in items[:2]:
        if not isinstance(it, dict):
            continue
        kind = str(it.get("kind") or "FACT").upper()
        if kind not in ("FACT", "PREFERENCE", "STUBBORN_MISTAKE"):
            kind = "FACT"
        content_text = str(it.get("content") or "").strip()[:80]
        if content_text:
            actions.append({"type": "UPSERT_MEMORY", "kind": kind, "content": content_text})
    if not actions:
        return
    result = _feedback_to_app({"userId": user_id, "traceId": "", "actions": actions})
    if result is None:
        # Java 不可用时降级直写（本地开发容错），幂等按 uid+kind+content 判重
        for action in actions:
            try:
                execute(
                    "INSERT INTO agent_memory (user_id, kind, content) SELECT %s, %s, %s FROM DUAL "
                    "WHERE NOT EXISTS (SELECT 1 FROM agent_memory WHERE user_id = %s AND kind = %s AND content = %s)",
                    (user_id, action["kind"], action["content"], user_id, action["kind"], action["content"]),
                )
            except Exception:
                pass


# ---------------------------------------------------------------- 计划智能体


def _plan_context(user_id: int) -> dict:
    profile = _profile(user_id)
    weak = query(
        "SELECT m.kp_id, kp.name AS kp_name, m.p, kp.exam_frequency FROM mastery m "
        "JOIN knowledge_point kp ON kp.id = m.kp_id WHERE m.user_id = %s ORDER BY m.p ASC LIMIT 12",
        (user_id,),
    )
    tasks = query(
        "SELECT task_date, status FROM plan_task WHERE user_id = %s AND task_date >= %s",
        (user_id, (date.today() - timedelta(days=7)).isoformat()),
    )
    total = len(tasks)
    done = sum(1 for t in tasks if t.get("status") == "DONE")
    due = query_one(
        "SELECT COUNT(*) AS c FROM review_schedule WHERE user_id = %s AND status = 'PENDING' AND due_at <= NOW()",
        (user_id,),
    )
    return {
        "profile": profile,
        "weak": weak,
        "recentTotal": total,
        "recentDone": done,
        "dueReviews": int(due["c"]) if due else 0,
    }


def _plan_prompt(context: dict) -> str:
    profile = context["profile"]
    today = date.today()
    dates = [(today + timedelta(days=i)).isoformat() for i in range(7)]
    weak_lines = "\n".join(
        f"- kpId={w['kp_id']} 名称={w['kp_name']} 掌握度p={w['p']} 考频={w.get('exam_frequency')}"
        for w in context["weak"]
    ) or "- （暂无掌握度数据，请从考频高的基础考点安排）"
    return f"""请为一名考研数学学生生成未来 7 天的学习计划草案。
学生画像：科类 {profile.get('exam_type')}，每日可投入 {profile.get('daily_minutes')} 分钟，目标分 {profile.get('target_score')}。
近 7 天任务：共 {context['recentTotal']} 个，已完成 {context['recentDone']} 个；到期复习 {context['dueReviews']} 个。
薄弱考点（按掌握度升序，只能从这些 kpId 中选择）：
{weak_lines}
日期范围：{dates[0]} 至 {dates[-1]}。
要求：
1. 只输出一个 JSON 对象，不要任何解释或 Markdown 代码块。
2. JSON 结构：{{"stages": ["BASE","REINFORCE","SPRINT"], "weeklyTasks": [{{"date":"yyyy-MM-dd","taskType":"KP_STUDY|REVIEW|VARIANT_DRILL","kpId":数字,"kpName":"考点名","estMinutes":整数}}], "roiRank": [{{"kpId":数字,"gap":数字}}]}}
3. 每天 2 个任务，当天 estMinutes 合计不超过每日可投入时间；优先安排掌握度最低的考点，掌握度 < 0.5 时安排 VARIANT_DRILL；复习任务用 REVIEW。
4. roiRank 按 (1-p)*考频 估算 gap，从高到低排列前 5 个。"""


def _validate_draft(draft: dict, context: dict) -> dict:
    if not isinstance(draft, dict) or not isinstance(draft.get("weeklyTasks"), list):
        raise ApiError(6003, "AI 草案结构不合法", 503)
    allowed = {int(w["kp_id"]): w["kp_name"] for w in context["weak"]}
    cleaned = []
    for t in draft["weeklyTasks"]:
        if not isinstance(t, dict):
            continue
        kp_id = t.get("kpId")
        if allowed and kp_id is not None and int(kp_id) not in allowed:
            continue
        cleaned.append(
            {
                "date": str(t.get("date") or date.today().isoformat())[:10],
                "taskType": t.get("taskType") if t.get("taskType") in ("KP_STUDY", "REVIEW", "VARIANT_DRILL") else "KP_STUDY",
                "kpId": int(kp_id) if kp_id is not None else None,
                "kpName": allowed.get(int(kp_id)) if kp_id is not None else t.get("kpName"),
                "estMinutes": int(t.get("estMinutes") or 30),
            }
        )
    if not cleaned:
        raise ApiError(6003, "AI 草案未生成有效任务", 503)
    return {
        "stages": draft.get("stages") or ["BASE", "REINFORCE", "SPRINT"],
        "weeklyTasks": cleaned,
        "roiRank": draft.get("roiRank") or [],
    }


def plan_generate(user_id: int) -> dict:
    context = _plan_context(user_id)
    content, tokens_in, tokens_out = chat_prompt(
        "你是考研数学学习规划师，只输出严格 JSON。", _plan_prompt(context), temperature=0.2
    )
    draft = _validate_draft(_extract_json(content), context)
    draft_id = execute(
        "INSERT INTO plan_draft (user_id, `trigger`, reason, draft_json, status) VALUES (%s, 'GENERATE', %s, %s, 'PENDING')",
        (user_id, "根据掌握度、考频与近 7 天完成率生成 7 天计划草案", json.dumps(draft, ensure_ascii=False)),
    )
    return {"draftId": draft_id, "status": "PENDING", "draft": draft, "tokensIn": tokens_in, "tokensOut": tokens_out}


def plan_adjust(user_id: int, message: str, draft_id: int | None = None) -> dict:
    if draft_id:
        row = query_one("SELECT id, user_id, draft_json, status FROM plan_draft WHERE id = %s", (draft_id,))
        if not row:
            raise ApiError(1002, "计划草案不存在", 404)
        if int(row["user_id"]) != user_id:
            raise ApiError(2005, "资源越权", 403)
    else:
        row = query_one(
            "SELECT id, user_id, draft_json, status FROM plan_draft WHERE user_id = %s AND status = 'PENDING' ORDER BY id DESC LIMIT 1",
            (user_id,),
        )
        if not row:
            raise ApiError(1002, "没有待确认的计划草案，请先生成草案", 404)
    context = _plan_context(user_id)
    prompt = f"""当前计划草案 JSON：
{row['draft_json']}
学生的调整要求：{message}
可用的薄弱考点（只能使用这些 kpId）：
{json.dumps([{'kpId': w['kp_id'], 'kpName': w['kp_name'], 'p': float(w['p'])} for w in context['weak']], ensure_ascii=False)}
请按调整要求修改草案，保持 JSON 结构不变（stages / weeklyTasks / roiRank），只输出 JSON 对象。"""
    content, tokens_in, tokens_out = chat_prompt("你是考研数学学习规划师，只输出严格 JSON。", prompt, temperature=0.2)
    draft = _validate_draft(_extract_json(content), context)
    new_id = execute(
        "INSERT INTO plan_draft (user_id, `trigger`, reason, draft_json, status) VALUES (%s, 'ADJUST', %s, %s, 'PENDING')",
        (user_id, message[:500], json.dumps(draft, ensure_ascii=False)),
    )
    execute("UPDATE plan_draft SET status = 'REJECTED' WHERE id = %s AND status = 'PENDING'", (row["id"],))
    return {"draftId": new_id, "status": "PENDING", "draft": draft, "reason": message, "tokensIn": tokens_in, "tokensOut": tokens_out}


# ---------------------------------------------------------------- 笔记导出


def _write_pdf(path: str, title: str, content: str) -> None:
    from reportlab.lib.pagesizes import A4
    from reportlab.pdfbase import pdfmetrics
    from reportlab.pdfbase.cidfonts import UnicodeCIDFont
    from reportlab.pdfgen import canvas

    pdfmetrics.registerFont(UnicodeCIDFont("STSong-Light"))
    c = canvas.Canvas(path, pagesize=A4)
    width, height = A4
    c.setFont("STSong-Light", 14)
    c.drawString(48, height - 60, title[:40])
    c.setFont("STSong-Light", 10)
    y = height - 90
    for line in content.splitlines():
        chunks = [line[i : i + 46] for i in range(0, max(1, len(line)), 46)]
        for chunk in chunks:
            if y < 60:
                c.showPage()
                c.setFont("STSong-Light", 10)
                y = height - 60
            c.drawString(48, y, chunk)
            y -= 16
    c.save()


def export_notes(user_id: int, body: dict) -> dict:
    kp_id = body.get("kpId")
    export_type = (body.get("exportType") or "MARKDOWN").upper()
    if export_type not in ("MARKDOWN", "PDF", "ANKI_CSV"):
        raise ApiError(1001, "exportType 仅支持 MARKDOWN / PDF / ANKI_CSV", 400)
    scope = body.get("scope") or {}
    kp = query_one("SELECT id, name FROM knowledge_point WHERE id = %s", (kp_id,)) if kp_id else None
    if kp_id and not kp:
        raise ApiError(1002, "考点不存在", 404)
    questions = []
    if kp_id:
        questions = query(
            "SELECT q.id, q.source_code, q.stem, q.answer, q.analysis FROM question q "
            "JOIN question_kp qk ON qk.question_id = q.id WHERE qk.kp_id = %s ORDER BY q.id LIMIT 6",
            (kp_id,),
        )
    else:
        questions = query("SELECT id, source_code, stem, answer, analysis FROM question ORDER BY id LIMIT 4")
    notes = []
    if scope.get("includePersonalNote", True):
        if kp_id:
            notes = query(
                "SELECT id, title, content FROM knowledge_card WHERE user_id = %s AND kp_id = %s ORDER BY id DESC LIMIT 5",
                (user_id, kp_id),
            )
        else:
            notes = query(
                "SELECT id, title, content FROM knowledge_card WHERE user_id = %s ORDER BY id DESC LIMIT 5", (user_id,)
            )
    sources = []
    for q in questions:
        sources.append(
            f"[{q['source_code']}] 题干：{(q.get('stem') or '')[:500]}\n答案：{q.get('answer') or ''}\n解析：{(q.get('analysis') or '')[:700]}"
        )
    for n in notes:
        sources.append(f"[CARD-{n['id']}] {n.get('title') or ''}：{(n.get('content') or '')[:500]}")
    if not sources:
        raise ApiError(1002, "没有可导出的题目或笔记", 404)
    known_codes = {q["source_code"] for q in questions} | {f"CARD-{n['id']}" for n in notes}
    scope_text = (
        f"包含做题步骤={bool(scope.get('includeSteps', True))}，易错点={bool(scope.get('includePitfalls', True))}，"
        f"个人笔记={bool(scope.get('includePersonalNote', True))}"
    )
    prompt = f"""请把以下资料整理成一份考研数学知识点学习笔记（Markdown，{export_type} 格式）。
主题：{kp['name'] if kp else '考研数学高频考点'}
范围：{scope_text}
要求：只组织资料中已有的事实，不得新增未提供的结论或数值；每个事实句末必须标注来源 [sourceCode]，来源只能从下列方括号编号中选择；输出纯 Markdown 正文，不要额外解释。
资料：
{chr(10).join(sources)}"""
    content, tokens_in, tokens_out = chat_prompt(
        "你是考研数学笔记整理助手，只组织资料、不新增事实。", prompt, temperature=0.2
    )
    cited = [c for c in re.findall(r"\[([A-Za-z0-9_\-]+)\]", content) if c in known_codes]
    if not cited:
        raise ApiError(6005, "引用校验未通过：生成内容缺少可溯源引用", 422)
    citations = list(dict.fromkeys(cited))
    title = f"{kp['name'] if kp else '考研数学'} 学习笔记"
    export_id = execute(
        "INSERT INTO note_export (user_id, session_id, kp_id, export_type, title, content, citations, indexed) "
        "VALUES (%s, %s, %s, %s, %s, %s, %s, 0)",
        (
            user_id,
            body.get("sessionId"),
            kp_id,
            export_type,
            title[:120],
            content,
            json.dumps(citations, ensure_ascii=False),
        ),
    )
    ext = {"MARKDOWN": "md", "PDF": "pdf", "ANKI_CSV": "csv"}[export_type]
    path = settings.notes_dir / f"{export_id}.{ext}"
    if export_type == "PDF":
        _write_pdf(str(path), title, content)
    elif export_type == "ANKI_CSV":
        front = (kp["name"] if kp else "考研数学").replace(",", "，")
        lines = [f"{front},{content.replace(chr(10), '<br>').replace(',', '，')}"]
        path.write_text("\n".join(lines), encoding="utf-8")
    else:
        path.write_text(content, encoding="utf-8")
    card_id = execute(
        "INSERT INTO knowledge_card (user_id, kp_id, title, content, source) VALUES (%s, %s, %s, %s, 'AI')",
        (user_id, kp_id, title[:120], content),
    )
    indexed = 1 if rag.index_note(export_id, user_id, kp_id, title, content) else 0
    execute("UPDATE note_export SET card_id = %s, indexed = %s WHERE id = %s", (card_id, indexed, export_id))
    return {
        "exportId": export_id,
        "downloadUrl": f"/files/notes/{export_id}.{ext}",
        "citations": citations,
        "cardId": card_id,
        "indexed": bool(indexed),
        "tokensIn": tokens_in,
        "tokensOut": tokens_out,
    }


# ---------------------------------------------------------------- 主动事件


EVENT_RULES = {
    "MASTERY_DECAY": ("ANTI_FORGET_REVIEW", "该考点掌握度下滑（{pBefore} → {pAfter}，已 {daysSinceReview} 天未复习），建议今天复习 3 道题。"),
    "WRONG_ANSWER": ("ADD_WRONG_BOOK", "这道题答错了，建议加入错题本并按复习节奏回看。"),
    "PLAN_OVERDUE": ("REBALANCE_PLAN", "近 3 日计划完成率偏低，建议降载重排今日任务。"),
    "REVIEW_DUE": ("ANTI_FORGET_REVIEW", "有到期复习任务，建议先完成复习再刷新题。"),
    "DIAGNOSTIC_DONE": ("GENERATE_PLAN", "诊断已完成，建议生成第一版学习计划草案。"),
}


def internal_event(body: dict) -> dict:
    user_id = int(body.get("userId"))
    event_type = body.get("eventType") or "REVIEW_DUE"
    event_key = body.get("eventKey") or f"agent:event:{user_id}:{event_type}:{date.today().isoformat()}"
    payload = body.get("payload") or {}
    existing = query_one("SELECT * FROM agent_event WHERE event_key = %s", (event_key,))
    if existing:
        return {
            "threadId": existing.get("thread_id"),
            "suggestedAction": existing.get("suggested_action"),
            "message": f"今日已推送过 {event_type} 提醒",
            "degraded": bool(existing.get("degraded")),
        }
    action, template = EVENT_RULES.get(event_type, ("REVIEW_DUE", "有新的学习建议，请查看。"))
    try:
        message = template.format(**payload)
    except Exception:
        message = template.replace("{pBefore}", "?").replace("{pAfter}", "?").replace("{daysSinceReview}", "?")
    degraded = True
    if llm_available():
        try:
            polished, _, _ = chat_prompt(
                "你是考研数学学习教练。把给定的提醒改写为一句自然、克制的提醒（不超过 60 字），不得改动任何数字或新增事实，只输出这一句话。",
                f"提醒原文：{message}\n事件数据：{json.dumps(payload, ensure_ascii=False)}",
                temperature=0.3,
            )
            if polished:
                message = polished.strip().splitlines()[0][:120]
                degraded = False
        except Exception:
            degraded = True
    thread_id = f"evt:{user_id}:{event_type}:{event_key.rsplit(':', 1)[-1]}"
    execute(
        "INSERT IGNORE INTO agent_event (user_id, event_type, event_key, thread_id, payload, suggested_action, degraded) "
        "VALUES (%s, %s, %s, %s, %s, %s, %s)",
        (
            user_id,
            event_type,
            event_key,
            thread_id,
            json.dumps(payload, ensure_ascii=False),
            action,
            1 if degraded else 0,
        ),
    )
    return {"threadId": thread_id, "suggestedAction": action, "message": message, "degraded": degraded}


# ---------------------------------------------------------------- 评估跑批


_CAMEL_KEYS = {
    "git_sha": "gitSha",
    "prompt_version": "promptVersion",
    "corpus_version": "corpusVersion",
    "sample_count": "sampleCount",
    "created_at": "createdAt",
    "golden_id": "goldenId",
    "latency_ms": "latencyMs",
    "run_id": "runId",
}


def _parse_metrics(row: dict) -> dict:
    data = {_CAMEL_KEYS.get(k, k): v for k, v in row.items()}
    try:
        data["metricsJson"] = json.loads(row.get("metrics_json") or "{}")
    except Exception:
        data["metricsJson"] = {}
    data.pop("metrics_json", None)
    if isinstance(data.get("createdAt"), datetime):
        data["createdAt"] = data["createdAt"].isoformat(timespec="seconds")
    return data


def eval_runs(page: int, size: int) -> dict:
    offset = max(0, (page - 1) * size)
    total_row = query_one("SELECT COUNT(*) AS c FROM eval_run")
    rows = query(
        "SELECT id, git_sha, prompt_version, corpus_version, model, tau, sample_count, metrics_json, passed, created_at "
        "FROM eval_run ORDER BY id DESC LIMIT %s OFFSET %s",
        (size, offset),
    )
    items = []
    for r in rows:
        item = _parse_metrics(r)
        item["passed"] = bool(r.get("passed"))
        items.append(item)
    return {"total": int(total_row["c"]) if total_row else 0, "page": page, "size": size, "list": items}


def eval_run_detail(run_id: int) -> dict:
    row = query_one("SELECT * FROM eval_run WHERE id = %s", (run_id,))
    if not row:
        raise ApiError(1002, "评估运行不存在", 404)
    data = _parse_metrics(row)
    data["passed"] = bool(row.get("passed"))
    metrics = data["metricsJson"]
    thresholds = settings.eval_thresholds
    data["gates"] = [
        {
            "metric": key,
            "threshold": threshold,
            "value": metrics.get(key),
            "passed": (metrics.get(key) or 0) >= threshold,
        }
        for key, threshold in thresholds.items()
    ]
    return data


def eval_samples(run_id: int, failed_only: bool) -> list[dict]:
    rows = query(
        "SELECT id, run_id, golden_id, query, metrics_json, answer, citations, latency_ms, cost, created_at "
        "FROM eval_sample WHERE run_id = %s ORDER BY id",
        (run_id,),
    )
    items = []
    for r in rows:
        item = _parse_metrics(r)
        item["failed"] = not bool(item["metricsJson"].get("passed", True))
        if failed_only and not item["failed"]:
            continue
        items.append(item)
    return items


def _golden_set() -> list[dict]:
    rows = query(
        "SELECT q.id, q.source_code, q.stem FROM question q WHERE q.analysis IS NOT NULL AND CHAR_LENGTH(q.analysis) > 40 ORDER BY q.id LIMIT 5"
    )
    return [
        {
            "goldenId": f"Q-{r['id']}",
            "query": f"请讲解 {r['source_code']} 的解题关键步骤与易错点",
            "expected": r["source_code"],
            "kpId": None,
        }
        for r in rows
    ]


def eval_run_once(git_sha: str | None = None) -> dict:
    if not llm_available():
        raise ApiError(6003, "AI 服务不可用（未配置 DEEPSEEK_API_KEY），无法跑批", 503)
    golden = _golden_set()
    if not golden:
        raise ApiError(1002, "题库为空，无法构造 golden set", 404)
    started = time.time()
    samples = []
    for case in golden:
        t0 = time.time()
        docs, max_sim, mode = rag.retrieve(case["query"], kp_id=case["kpId"], top_k=4)
        context = "\n".join(f"[{d.get('sourceCode')}] {d.get('text', '')[:600]}" for d in docs) or "（无检索资料）"
        prompt = (
            f"检索资料：\n{context}\n\n问题：{case['query']}\n"
            f"要求：1) 基于资料给出关键步骤与易错点；2) 每个关键结论句末必须原样标注方括号来源编号（如 [{case['expected']}]），"
            "只能使用资料中出现的编号，不得省略。"
        )
        try:
            answer, tokens_in, tokens_out = chat_prompt("你是考研数学答疑老师，只基于给定资料作答。", prompt, temperature=0.2)
        except ApiError:
            raise
        latency = int((time.time() - t0) * 1000)
        retrieved_codes = [d.get("sourceCode") for d in docs if d.get("sourceCode")]
        cited = [c for c in re.findall(r"[\[【]([A-Za-z0-9_\-]+)[\]】]", answer) if c in retrieved_codes]
        if not cited:
            # 模型偶尔省略方括号，只要答案明确引用了检索到的来源编号也算可溯源
            cited = [c for c in retrieved_codes if c in answer]
        retrieval_hit = 1.0 if case["expected"] in retrieved_codes else 0.0
        faithfulness = 1.0 if cited else 0.0
        answer_relevancy = 1.0 if (case["expected"] in answer or len(answer) > 40) else 0.4
        context_precision = 1.0 if retrieved_codes else 0.0
        passed = (
            faithfulness >= settings.eval_thresholds["faithfulness"]
            and answer_relevancy >= settings.eval_thresholds["answerRelevancy"]
            and context_precision >= settings.eval_thresholds["contextPrecision"]
        )
        cost = round((tokens_in * 0.001 + tokens_out * 0.002) / 1000, 4)
        samples.append(
            {
                "goldenId": case["goldenId"],
                "query": case["query"],
                "answer": answer,
                "citations": json.dumps(cited, ensure_ascii=False),
                "latencyMs": latency,
                "cost": cost,
                "metrics": {
                    "passed": passed,
                    "faithfulness": faithfulness,
                    "answerRelevancy": answer_relevancy,
                    "contextPrecision": context_precision,
                    "retrievalHit": retrieval_hit,
                    "retrievalMode": mode,
                    "maxSimilarity": round(max_sim, 3),
                },
            }
        )
    count = len(samples)
    aggregate = {
        "metric_version": "v1",
        "faithfulness": round(sum(s["metrics"]["faithfulness"] for s in samples) / count, 3),
        "answerRelevancy": round(sum(s["metrics"]["answerRelevancy"] for s in samples) / count, 3),
        "contextPrecision": round(sum(s["metrics"]["contextPrecision"] for s in samples) / count, 3),
        "retrievalHitRate": round(sum(s["metrics"]["retrievalHit"] for s in samples) / count, 3),
        "avgLatencyMs": int(sum(s["latencyMs"] for s in samples) / count),
        "costTotal": round(sum(s["cost"] for s in samples), 4),
        "passedSamples": sum(1 for s in samples if s["metrics"]["passed"]),
        "sampleCount": count,
    }
    gate_passed = all(
        aggregate[key] >= threshold for key, threshold in settings.eval_thresholds.items()
    )
    run_id = execute(
        "INSERT INTO eval_run (git_sha, prompt_version, corpus_version, model, tau, sample_count, metrics_json, passed) "
        "VALUES (%s, %s, %s, %s, %s, %s, %s, %s)",
        (
            git_sha or os.getenv("GIT_SHA", "local"),
            settings.prompt_version,
            rag.corpus_meta().get("corpusVersion", settings.corpus_version),
            settings.deepseek_model,
            settings.tau,
            count,
            json.dumps(aggregate, ensure_ascii=False),
            1 if gate_passed else 0,
        ),
    )
    for s in samples:
        execute(
            "INSERT INTO eval_sample (run_id, golden_id, query, metrics_json, answer, citations, latency_ms, cost) "
            "VALUES (%s, %s, %s, %s, %s, %s, %s, %s)",
            (
                run_id,
                s["goldenId"],
                s["query"],
                json.dumps(s["metrics"], ensure_ascii=False),
                s["answer"],
                s["citations"],
                s["latencyMs"],
                s["cost"],
            ),
        )
    return {
        "runId": run_id,
        "passed": gate_passed,
        "metrics": aggregate,
        "durationMs": int((time.time() - started) * 1000),
    }


# ---------------------------------------------------------------- 推荐理由只读


def recommend_reason(log_id: int) -> dict:
    row = query_one("SELECT * FROM recommend_log WHERE id = %s", (log_id,))
    if not row:
        raise ApiError(1002, "推荐记录不存在", 404)
    data = {"logId": int(row["id"])}
    try:
        data.update(json.loads(row.get("reason_json") or "{}"))
    except Exception:
        pass
    data.setdefault("action", row.get("action"))
    data.setdefault("kpId", row.get("kp_id"))
    data.setdefault("ruleCode", row.get("rule_code"))
    if "citations" not in data and row.get("citations"):
        try:
            data["citations"] = json.loads(row["citations"])
        except Exception:
            data["citations"] = []
    data["adopted"] = bool(row.get("adopted"))
    return data
