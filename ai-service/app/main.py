"""数研 AI 服务（FastAPI）：LangGraph 答疑智能体 + DeepSeek + Qdrant 混合检索 + 评估/计划/导出/记忆。

接口契约见 docs/02-API文档.md §4 / §5；与 backend 共享 JWT secret，内部接口用 X-Internal-Token。
"""

import json
import time
import uuid
from contextlib import asynccontextmanager
from typing import Optional

from fastapi import Depends, FastAPI, Header, Query, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse, StreamingResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel

from . import rag, services
from .config import settings
from .db import execute, query, query_one, redis_client
from .errors import ApiError
from .graph import get_or_create_session, initial_state, tutor_graph
from .llm import llm_available
from .security import check_quota, current_user, require_admin, require_internal


def _trace(request: Request) -> str:
    return request.headers.get("X-Trace-Id") or uuid.uuid4().hex[:12]


def ok(data, request: Request) -> dict:
    return {"code": 0, "data": data, "traceId": _trace(request)}


@asynccontextmanager
async def lifespan(_: FastAPI):
    settings.notes_dir.mkdir(parents=True, exist_ok=True)
    yield


app = FastAPI(title="数研 AI 服务", version=settings.prompt_version, lifespan=lifespan)


@app.exception_handler(ApiError)
async def handle_api_error(request: Request, exc: ApiError):
    return JSONResponse(
        status_code=exc.http_status,
        content={"code": exc.code, "message": exc.message, "traceId": _trace(request)},
    )


@app.exception_handler(RequestValidationError)
async def handle_validation_error(request: Request, exc: RequestValidationError):
    return JSONResponse(
        status_code=400,
        content={"code": 1001, "message": "参数校验失败", "traceId": _trace(request)},
    )


@app.exception_handler(Exception)
async def handle_unexpected(request: Request, exc: Exception):
    return JSONResponse(
        status_code=500,
        content={"code": 1500, "message": f"服务内部错误：{exc.__class__.__name__}", "traceId": _trace(request)},
    )


# ---------------------------------------------------------------- 请求模型


class ChatRequest(BaseModel):
    questionId: Optional[int] = None
    kpId: Optional[int] = None
    attemptId: Optional[int] = None
    stuckStepNo: Optional[int] = None
    entryPoint: str = "TUTOR"
    message: str
    threadId: Optional[str] = None
    trigger: str = "USER"


class PlanGenerateRequest(BaseModel):
    targetScore: Optional[int] = None
    dailyMinutes: Optional[int] = None
    focusKpIds: list[int] = []
    note: Optional[str] = None


class PlanAdjustRequest(BaseModel):
    message: str
    draftId: Optional[int] = None


class ExportRequest(BaseModel):
    kpId: Optional[int] = None
    sessionId: Optional[int] = None
    exportType: str = "MARKDOWN"
    scope: dict = {}


class SessionCreateRequest(BaseModel):
    kpId: Optional[int] = None
    questionId: Optional[int] = None
    title: Optional[str] = None


# ---------------------------------------------------------------- 健康检查


@app.get("/api/ai/health")
async def health(request: Request):
    qdrant = rag.qdrant_status()
    return ok(
        {
            "status": "UP",
            "qdrant": qdrant,
            "model": settings.deepseek_model if llm_available() else "NOT_CONFIGURED",
            "keyConfigured": llm_available(),
            "promptVersion": settings.prompt_version,
            "corpus": rag.corpus_meta(),
        },
        request,
    )


# ---------------------------------------------------------------- 答疑（SSE / REST）


def _resolve_thread(req: ChatRequest, user_id: int) -> tuple[str, dict]:
    if not req.questionId and not req.kpId:
        raise ApiError(1001, "questionId 与 kpId 必须二选一", 400)
    if req.threadId:
        thread_id = req.threadId
    elif req.questionId:
        thread_id = f"u:{user_id}:q:{req.questionId}"
    else:
        thread_id = f"u:{user_id}:k:{req.kpId}"
    try:
        session = get_or_create_session(user_id, thread_id, req.questionId, req.message[:30], req.kpId)
    except PermissionError:
        raise ApiError(2005, "会话越权", 403)
    return thread_id, session


def _iso(value):
    if value is None:
        return None
    return value.isoformat(timespec="seconds") if hasattr(value, "isoformat") else str(value)


# ---------------------------------------------------------------- 会话历史 / 新建任务


@app.get("/api/ai/sessions")
async def list_sessions(request: Request, user: dict = Depends(current_user)):
    rows = query(
        """
        SELECT s.id, s.thread_id, s.title, s.kp_id, s.question_id, s.created_at,
               kp.name AS kp_name,
               (SELECT COUNT(*) FROM chat_message m WHERE m.session_id = s.id) AS message_count,
               (SELECT m.content FROM chat_message m WHERE m.session_id = s.id ORDER BY m.id DESC LIMIT 1) AS last_message,
               (SELECT MAX(m.created_at) FROM chat_message m WHERE m.session_id = s.id) AS last_at
        FROM chat_session s
        LEFT JOIN knowledge_point kp ON kp.id = s.kp_id
        WHERE s.user_id = %s
        ORDER BY COALESCE(last_at, s.created_at) DESC
        LIMIT 60
        """,
        (user["id"],),
    )
    items = []
    for r in rows:
        last = (r.get("last_message") or "").replace("\n", " ").strip()
        items.append(
            {
                "sessionId": int(r["id"]),
                "threadId": r["thread_id"],
                "title": r["title"] or "AI 答疑",
                "kpId": int(r["kp_id"]) if r.get("kp_id") else None,
                "kpName": r.get("kp_name"),
                "questionId": int(r["question_id"]) if r.get("question_id") else None,
                "messageCount": int(r.get("message_count") or 0),
                "lastMessage": last[:60],
                "updatedAt": _iso(r.get("last_at") or r.get("created_at")),
            }
        )
    return ok(items, request)


@app.post("/api/ai/sessions")
async def create_session(body: SessionCreateRequest, request: Request, user: dict = Depends(current_user)):
    title = (body.title or "").strip()
    kp_name = None
    if body.kpId:
        kp = query_one("SELECT id, name FROM knowledge_point WHERE id = %s", (body.kpId,))
        if not kp:
            raise ApiError(1002, "考点不存在", 404)
        kp_name = kp["name"]
    if not title:
        title = f"{kp_name} · 考点答疑" if kp_name else "新的答疑"
    thread_id = f"u:{user['id']}:t:{uuid.uuid4().hex[:10]}"
    session_id = execute(
        "INSERT INTO chat_session (user_id, question_id, kp_id, thread_id, title) VALUES (%s, %s, %s, %s, %s)",
        (user["id"], body.questionId, body.kpId, thread_id, title[:120]),
    )
    return ok(
        {
            "sessionId": session_id,
            "threadId": thread_id,
            "title": title[:120],
            "kpId": body.kpId,
            "kpName": kp_name,
            "questionId": body.questionId,
        },
        request,
    )


@app.get("/api/ai/sessions/{session_id}/messages")
async def session_messages(session_id: int, request: Request, user: dict = Depends(current_user)):
    session = query_one(
        "SELECT s.id, s.user_id, s.thread_id, s.title, s.kp_id, s.question_id, kp.name AS kp_name "
        "FROM chat_session s LEFT JOIN knowledge_point kp ON kp.id = s.kp_id WHERE s.id = %s",
        (session_id,),
    )
    if not session:
        raise ApiError(1002, "会话不存在", 404)
    if int(session["user_id"]) != user["id"]:
        raise ApiError(2005, "会话越权", 403)
    rows = query(
        "SELECT id, role, content, citations, refused, created_at FROM chat_message WHERE session_id = %s ORDER BY id ASC",
        (session_id,),
    )
    messages = []
    guide_round = 0
    for r in rows:
        item = {
            "id": int(r["id"]),
            "role": r["role"],
            "content": r.get("content") or "",
            "refused": bool(r.get("refused")),
            "createdAt": _iso(r.get("created_at")),
        }
        if r["role"] == "ASSISTANT":
            guide_round += 1
            item["guideRound"] = guide_round
            try:
                item["citations"] = json.loads(r.get("citations") or "[]")
            except Exception:
                item["citations"] = []
        messages.append(item)
    return ok(
        {
            "session": {
                "sessionId": int(session["id"]),
                "threadId": session["thread_id"],
                "title": session["title"],
                "kpId": int(session["kp_id"]) if session.get("kp_id") else None,
                "kpName": session.get("kp_name"),
                "questionId": int(session["question_id"]) if session.get("question_id") else None,
            },
            "messages": messages,
        },
        request,
    )


@app.delete("/api/ai/sessions/{session_id}")
async def delete_session(session_id: int, request: Request, user: dict = Depends(current_user)):
    session = query_one("SELECT id, user_id FROM chat_session WHERE id = %s", (session_id,))
    if not session:
        raise ApiError(1002, "会话不存在", 404)
    if int(session["user_id"]) != user["id"]:
        raise ApiError(2005, "会话越权", 403)
    execute("DELETE FROM chat_message WHERE session_id = %s", (session_id,))
    execute("DELETE FROM chat_session WHERE id = %s", (session_id,))
    return ok({"deleted": True, "sessionId": session_id}, request)


def _sse(event: str, data: dict) -> str:
    return f"event: {event}\ndata: {json.dumps(data, ensure_ascii=False)}\n\n"


@app.post("/api/ai/chat")
async def chat(req: ChatRequest, request: Request, user: dict = Depends(current_user)):
    check_quota(user["id"])
    thread_id, session = _resolve_thread(req, user["id"])
    trace_id = _trace(request)

    if not llm_available():
        async def unavailable():
            yield _sse("error", {"code": 6003, "message": "AI 服务不可用（未配置 DEEPSEEK_API_KEY）"})
            yield _sse("done", {"threadId": thread_id, "guideRound": 0, "tokensIn": 0, "tokensOut": 0, "traceId": trace_id})

        return StreamingResponse(unavailable(), media_type="text/event-stream; charset=utf-8",
                                 headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no"})

    state_in = initial_state(user["id"], int(session["id"]), thread_id, req.model_dump())
    config = {"configurable": {"thread_id": thread_id}}

    async def event_stream():
        yield ": keepalive\n\n"
        final: dict = {}
        refused_emitted = False
        try:
            async for mode, chunk in tutor_graph.astream(state_in, config, stream_mode=["messages", "updates", "values"]):
                if mode == "updates" and isinstance(chunk, dict):
                    if "prepare" in chunk:
                        prep = chunk["prepare"] or {}
                        for call in prep.get("tool_calls") or []:
                            yield _sse("tool_call", call)
                        if prep.get("step_result"):
                            yield _sse("step_result", prep["step_result"])
                        if prep.get("refused"):
                            refused_emitted = True
                            yield _sse(
                                "refused",
                                {
                                    "reason": prep.get("refuse_reason"),
                                    "suggestKpId": prep.get("suggest_kp_id"),
                                    "maxSimilarity": prep.get("max_similarity"),
                                },
                            )
                    if "refuse" in chunk:
                        answer = (chunk["refuse"] or {}).get("answer") or ""
                        if answer:
                            yield _sse("token", {"delta": answer})
                elif mode == "messages":
                    msg, meta = chunk
                    if meta.get("langgraph_node") == "generate":
                        content = msg.content if isinstance(msg.content, str) else ""
                        if content:
                            yield _sse("token", {"delta": content})
                elif mode == "values" and isinstance(chunk, dict):
                    final = chunk
        except ApiError as exc:
            yield _sse("error", {"code": exc.code, "message": exc.message})
        except Exception as exc:
            yield _sse("error", {"code": 6003, "message": f"AI 服务调用失败：{exc.__class__.__name__}"})
        citations = final.get("citations") or []
        if citations:
            yield _sse("citation", {"sourceCodes": citations, "score": final.get("max_similarity")})
        actions = []
        if final.get("step_result"):
            actions.append("已记录本轮分步判分结果")
        if final.get("refused"):
            actions.append("低相似度已拒答并给出建议考点")
        if actions:
            yield _sse("action_summary", {"actions": actions})
        yield _sse(
            "done",
            {
                "threadId": thread_id,
                "guideRound": final.get("guide_round", 1),
                "tokensIn": final.get("tokens_in", 0),
                "tokensOut": final.get("tokens_out", 0),
                "traceId": trace_id,
            },
        )

    return StreamingResponse(
        event_stream(),
        media_type="text/event-stream; charset=utf-8",
        headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no"},
    )


@app.post("/api/ai/ask")
async def ask(req: ChatRequest, request: Request, user: dict = Depends(current_user)):
    check_quota(user["id"])
    thread_id, session = _resolve_thread(req, user["id"])
    state_in = initial_state(user["id"], int(session["id"]), thread_id, req.model_dump())
    config = {"configurable": {"thread_id": thread_id}}
    try:
        result = tutor_graph.invoke(state_in, config)
    except ApiError:
        raise
    except Exception as exc:
        raise ApiError(6003, f"AI 服务调用失败：{exc.__class__.__name__}", 503)
    return ok(
        {
            "threadId": thread_id,
            "sessionId": int(session["id"]),
            "guideRound": result.get("guide_round", 1),
            "hint": result.get("answer", ""),
            "citations": result.get("citations") or [],
            "refused": bool(result.get("refused")),
            "retrievalMode": result.get("retrieval_mode"),
            "stepResult": result.get("step_result"),
        },
        request,
    )


# ---------------------------------------------------------------- 计划智能体


@app.post("/api/ai/plan/generate")
async def plan_generate(request: Request, body: PlanGenerateRequest | None = None, user: dict = Depends(current_user)):
    check_quota(user["id"])
    return ok(services.plan_generate(user["id"], body.model_dump() if body else None), request)


@app.put("/api/ai/plan/adjust")
async def plan_adjust(body: PlanAdjustRequest, request: Request, user: dict = Depends(current_user)):
    check_quota(user["id"])
    return ok(services.plan_adjust(user["id"], body.message, body.draftId), request)


# ---------------------------------------------------------------- 笔记导出


@app.post("/api/ai/export")
async def export_notes(body: ExportRequest, request: Request, user: dict = Depends(current_user)):
    check_quota(user["id"])
    return ok(services.export_notes(user["id"], body.model_dump()), request)


# ---------------------------------------------------------------- 长期记忆


@app.get("/api/ai/memory")
async def list_memory(request: Request, user: dict = Depends(current_user)):
    return ok(services.list_memory(user["id"]), request)


@app.delete("/api/ai/memory/{memory_id}")
async def delete_memory(memory_id: int, request: Request, user: dict = Depends(current_user)):
    return ok(services.delete_memory(user["id"], memory_id), request)


# ---------------------------------------------------------------- 内部接口（容器网络）


@app.post("/api/internal/ai/events")
async def internal_events(request: Request, body: dict, _: None = Depends(require_internal)):
    return ok(services.internal_event(body), request)


@app.post("/api/internal/ai/index/rebuild")
async def internal_index_rebuild(request: Request, _: None = Depends(require_internal)):
    return ok(rag.rebuild_index(), request)


# ---------------------------------------------------------------- 评估运行（ADMIN）


@app.get("/api/ai/eval/runs")
async def eval_runs(request: Request, page: int = 1, size: int = 10, _: dict = Depends(require_admin)):
    return ok(services.eval_runs(max(1, page), min(50, max(1, size))), request)


@app.get("/api/ai/eval/runs/{run_id}")
async def eval_run_detail(run_id: int, request: Request, _: dict = Depends(require_admin)):
    return ok(services.eval_run_detail(run_id), request)


@app.get("/api/ai/eval/runs/{run_id}/samples")
async def eval_samples(run_id: int, request: Request, failedOnly: bool = False, _: dict = Depends(require_admin)):
    return ok(services.eval_samples(run_id, failedOnly), request)


@app.post("/api/ai/eval/run")
async def eval_run(request: Request, _: dict = Depends(require_admin)):
    return ok(services.eval_run_once(), request)


# ---------------------------------------------------------------- 推荐理由只读


@app.get("/api/ai/recommend/reason")
async def recommend_reason(request: Request, logId: int = Query(...), user: dict = Depends(current_user)):
    return ok(services.recommend_reason(logId), request)


# ---------------------------------------------------------------- 静态导出文件


settings.files_dir.mkdir(parents=True, exist_ok=True)
app.mount("/files", StaticFiles(directory=str(settings.files_dir)), name="files")


if __name__ == "__main__":
    import uvicorn

    uvicorn.run("app.main:app", host="127.0.0.1", port=8000, reload=False)
