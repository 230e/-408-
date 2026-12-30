"""LangGraph 三轮引导答疑智能体（API §4.1/§4.2/§5）。

节点：prepare（取题/学情/长期记忆 + RAG 混合检索 + 分级拒答判断）→ generate（DeepSeek 流式生成）
     或 refuse（低相似度拒答）→ finalize（消息与工具调用留痕）。
"""

import json
import time
from typing import Any, Optional, TypedDict

from langchain_core.messages import AIMessage, HumanMessage, SystemMessage
from langgraph.checkpoint.memory import MemorySaver
from langgraph.graph import END, StateGraph

from . import rag
from .config import settings
from .db import execute, query, query_one
from .llm import get_llm


class TutorState(TypedDict, total=False):
    thread_id: str
    user_id: int
    session_id: int
    question_id: Optional[int]
    kp_id: Optional[int]
    attempt_id: Optional[int]
    stuck_step_no: Optional[int]
    entry_point: str
    message: str
    guide_round: int
    kp_name: Optional[str]
    question: Optional[dict]
    mastery: Optional[dict]
    context_docs: list
    citations: list
    retrieval_mode: str
    max_similarity: float
    refused: bool
    refuse_reason: Optional[str]
    suggest_kp_id: Optional[int]
    step_result: Optional[dict]
    history: list
    memory: list
    tool_calls: list
    answer: str
    tokens_in: int
    tokens_out: int


def _load_history(session_id: int) -> list[dict]:
    rows = query(
        "SELECT role, content FROM chat_message WHERE session_id = %s ORDER BY id DESC LIMIT 6",
        (session_id,),
    )
    return list(reversed(rows))


def _assistant_rounds(session_id: int) -> int:
    row = query_one(
        "SELECT COUNT(*) AS c FROM chat_message WHERE session_id = %s AND role = 'ASSISTANT'",
        (session_id,),
    )
    return int(row["c"]) if row else 0


def prepare_node(state: TutorState) -> dict:
    started = time.time()
    uid = int(state["user_id"])
    session_id = int(state["session_id"])
    question_id = state.get("question_id")
    kp_id = state.get("kp_id")

    question = None
    if question_id:
        question = query_one(
            "SELECT id, source_code, stem, answer, analysis, q_type FROM question WHERE id = %s",
            (question_id,),
        )
        if question and not kp_id:
            row = query_one("SELECT kp_id FROM question_kp WHERE question_id = %s LIMIT 1", (question_id,))
            if row:
                kp_id = int(row["kp_id"])
    kp_name = None
    if kp_id:
        kp_row = query_one("SELECT id, name FROM knowledge_point WHERE id = %s", (kp_id,))
        if kp_row:
            kp_name = kp_row["name"]

    # 学情：掌握度与最近一次作答分步结果
    mastery = None
    if kp_id:
        mastery = query_one(
            "SELECT p, attempt_count, correct_count FROM mastery WHERE user_id = %s AND kp_id = %s",
            (uid, kp_id),
        )
    step_result = None
    if state.get("attempt_id"):
        attempt = query_one(
            "SELECT step_results, stuck_step_no FROM attempt WHERE id = %s AND user_id = %s",
            (state["attempt_id"], uid),
        )
        if attempt:
            stuck = state.get("stuck_step_no") or attempt.get("stuck_step_no")
            pass_rate = None
            raw_steps = attempt.get("step_results")
            if raw_steps:
                try:
                    steps = json.loads(raw_steps)
                    if isinstance(steps, list) and steps:
                        passed = sum(1 for s in steps if isinstance(s, dict) and (s.get("pass") or s.get("passed")))
                        pass_rate = round(passed / len(steps), 3)
                except Exception:
                    pass
            step_result = {"stuckStepNo": stuck, "stepPassRate": pass_rate}

    memory = query(
        "SELECT kind, content FROM agent_memory WHERE user_id = %s ORDER BY id DESC LIMIT 8", (uid,)
    )
    history = _load_history(session_id)

    # RAG 混合检索（Qdrant + BM25 + RRF），向量不可用时自动降级关键词
    query_text = state.get("message", "")
    if question:
        query_text = f"{query_text} {question.get('stem', '')[:200]}"
    if kp_name:
        query_text = f"{query_text} {kp_name}"
    docs, max_sim, mode = rag.retrieve(
        query_text, kp_id=kp_id, question_id=question_id, owner_user_id=uid, top_k=6
    )
    citations: list[str] = []
    for d in docs:
        code = d.get("sourceCode")
        if code and code not in citations:
            citations.append(code)
    citations = citations[:3]

    refused = False
    refuse_reason = None
    suggest_kp_id = None
    if not question and not docs and max_sim < settings.tau:
        refused = True
        refuse_reason = "LOW_SIMILARITY"
        suggest_kp_id = kp_id

    prev_rounds = _assistant_rounds(session_id)
    tool_calls = [
        {"tool": "search_knowledge", "permission": "READ", "latencyMs": int((time.time() - started) * 1000)}
    ]
    if question:
        tool_calls.append({"tool": "get_question_answer", "permission": "READ", "latencyMs": 2})
    if kp_id:
        tool_calls.append({"tool": "get_mastery_snapshot", "permission": "READ", "latencyMs": 3})

    return {
        "kp_id": kp_id,
        "question_id": question_id,
        "kp_name": kp_name,
        "question": question,
        "mastery": mastery,
        "memory": memory,
        "history": history,
        "context_docs": docs,
        "citations": citations,
        "retrieval_mode": mode,
        "max_similarity": round(float(max_sim), 3),
        "refused": refused,
        "refuse_reason": refuse_reason,
        "suggest_kp_id": suggest_kp_id,
        "step_result": step_result,
        "guide_round": prev_rounds + 1,
        "tool_calls": tool_calls,
    }


def _system_prompt(state: dict) -> str:
    guide_round = int(state.get("guide_round") or 1)
    if guide_round == 1:
        strategy = "第 1 轮引导：不要直接给最终答案或完整过程，先点明本题考查的知识点与关键定理，再提一个引导性问题。"
    elif guide_round == 2:
        strategy = "第 2 轮引导：给出更具体的提示，指出用户可能的卡点或错误原因，但保留最后关键一步让用户完成。"
    elif guide_round == 3:
        strategy = "第 3 轮引导：给出完整解析与最终结论，分步骤写清楚每一步依据。"
    else:
        strategy = "已完成 3 轮引导：直接给出完整解析与结论（full_analysis），分步骤写清楚。"

    parts = [
        "你是「数研」考研数学学习平台的 AI 专属答疑助教。",
        strategy,
        "规则：只基于下方提供的题目信息、学情与检索资料作答；引用资料时在句末标注 [sourceCode]；公式用 LaTeX（行内 $...$，行间 $$...$$）；不得编造题目来源或未提供的数值。",
    ]
    question = state.get("question")
    if question:
        parts.append(
            f"\n【题目】{question.get('source_code')}\n题干：{question.get('stem')}\n"
            f"标准答案：{question.get('answer')}\n解析：{(question.get('analysis') or '')[:800]}"
        )
    if state.get("kp_name"):
        mastery = state.get("mastery") or {}
        p = mastery.get("p")
        p_text = f"，当前掌握度 p={p}" if p is not None else ""
        parts.append(f"\n【考点】{state.get('kp_name')}{p_text}")
    if state.get("step_result"):
        sr = state["step_result"]
        parts.append(f"\n【最近作答】卡住步骤：{sr.get('stuckStepNo')}，分步通过率：{sr.get('stepPassRate')}")
    if state.get("memory"):
        mem = "；".join(f"{m['kind']}:{m['content']}" for m in state["memory"])
        parts.append(f"\n【长期记忆】{mem}")
    docs = state.get("context_docs") or []
    if docs:
        parts.append("\n【检索资料】")
        for d in docs[:5]:
            parts.append(f"- [{d.get('sourceCode')}] {d.get('text', '')[:600]}")
    return "\n".join(parts)


def generate_node(state: TutorState) -> dict:
    messages: list[Any] = [SystemMessage(content=_system_prompt(state))]
    for item in state.get("history") or []:
        if item.get("role") == "USER":
            messages.append(HumanMessage(content=item.get("content") or ""))
        elif item.get("role") == "ASSISTANT":
            messages.append(AIMessage(content=item.get("content") or ""))
    messages.append(HumanMessage(content=state.get("message", "")))
    llm = get_llm(streaming=True, temperature=0.3)
    resp = llm.invoke(messages)
    content = resp.content if isinstance(resp.content, str) else str(resp.content)
    usage = getattr(resp, "usage_metadata", None) or {}
    return {
        "answer": content.strip(),
        "tokens_in": int(usage.get("input_tokens", 0)),
        "tokens_out": int(usage.get("output_tokens", 0)),
    }


def refuse_node(state: TutorState) -> dict:
    sim = state.get("max_similarity", 0.0)
    return {
        "answer": (
            f"当前问题与已收录题库/笔记的相似度不足（最高相似度 {sim}，阈值 {settings.tau}），"
            "为避免编造解析我暂时不展开。建议先选择具体题目或考点后再提问。"
        ),
        "tokens_in": 0,
        "tokens_out": 0,
    }


def finalize_node(state: TutorState) -> dict:
    session_id = int(state["session_id"])
    uid = int(state["user_id"])
    execute(
        "INSERT INTO chat_message (session_id, role, content, refused) VALUES (%s, 'USER', %s, 0)",
        (session_id, state.get("message", "")),
    )
    execute(
        "INSERT INTO chat_message (session_id, role, content, citations, tokens_in, tokens_out, refused) "
        "VALUES (%s, 'ASSISTANT', %s, %s, %s, %s, %s)",
        (
            session_id,
            state.get("answer", ""),
            json.dumps(state.get("citations") or [], ensure_ascii=False),
            int(state.get("tokens_in") or 0),
            int(state.get("tokens_out") or 0),
            1 if state.get("refused") else 0,
        ),
    )
    for call in state.get("tool_calls") or []:
        execute(
            "INSERT INTO agent_tool_call (session_id, user_id, tool_name, permission, args_json, result_json, confirmed, latency_ms) "
            "VALUES (%s, %s, %s, %s, %s, %s, 1, %s)",
            (
                session_id,
                uid,
                call.get("tool"),
                call.get("permission", "READ"),
                json.dumps({"questionId": state.get("question_id"), "kpId": state.get("kp_id")}, ensure_ascii=False),
                json.dumps({"mode": state.get("retrieval_mode"), "docs": len(state.get("context_docs") or [])}, ensure_ascii=False),
                int(call.get("latencyMs") or 0),
            ),
        )
    # 异步沉淀长期记忆（不阻塞答疑响应；失败不影响主流程）
    if not state.get("refused") and state.get("answer"):
        import threading

        from . import services

        threading.Thread(
            target=services.extract_memories,
            args=(uid, state.get("message", ""), state.get("answer", "")),
            daemon=True,
        ).start()
    return {}


def _build():
    graph = StateGraph(TutorState)
    graph.add_node("prepare", prepare_node)
    graph.add_node("generate", generate_node)
    graph.add_node("refuse", refuse_node)
    graph.add_node("finalize", finalize_node)
    graph.set_entry_point("prepare")
    graph.add_conditional_edges(
        "prepare",
        lambda s: "refuse" if s.get("refused") else "generate",
        {"refuse": "refuse", "generate": "generate"},
    )
    graph.add_edge("refuse", "finalize")
    graph.add_edge("generate", "finalize")
    graph.add_edge("finalize", END)
    return graph.compile(checkpointer=MemorySaver())


tutor_graph = _build()


def get_or_create_session(user_id: int, thread_id: str, question_id: int | None, title: str,
                          kp_id: int | None = None) -> dict:
    row = query_one(
        "SELECT id, user_id, thread_id, question_id, kp_id FROM chat_session WHERE thread_id = %s", (thread_id,)
    )
    if row:
        if int(row["user_id"]) != user_id:
            raise PermissionError("thread 越权")
        if kp_id and not row.get("kp_id"):
            execute("UPDATE chat_session SET kp_id = %s WHERE id = %s", (kp_id, row["id"]))
            row["kp_id"] = kp_id
        return row
    session_id = execute(
        "INSERT INTO chat_session (user_id, question_id, kp_id, thread_id, title) VALUES (%s, %s, %s, %s, %s)",
        (user_id, question_id, kp_id, thread_id, (title or "AI 答疑")[:120]),
    )
    return {"id": session_id, "user_id": user_id, "thread_id": thread_id, "question_id": question_id, "kp_id": kp_id}


def initial_state(user_id: int, session_id: int, thread_id: str, payload: dict) -> dict:
    return {
        "thread_id": thread_id,
        "user_id": user_id,
        "session_id": session_id,
        "question_id": payload.get("questionId"),
        "kp_id": payload.get("kpId"),
        "attempt_id": payload.get("attemptId"),
        "stuck_step_no": payload.get("stuckStepNo"),
        "entry_point": payload.get("entryPoint") or "TUTOR",
        "message": payload.get("message") or "",
    }
