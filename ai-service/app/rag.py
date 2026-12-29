"""RAG：Qdrant 本地向量库 + fastembed 稠密向量 + BM25 稀疏打分 + RRF 融合。

设计文档 §3.3 离线索引管道：Python 读 MySQL 题库/解析/卡片 → 按考点切分 → 写 Qdrant；
在线只查 Qdrant，不直连 MySQL 业务表（Qdrant/向量模型不可用时降级为 MySQL 关键词检索）。
"""

import json
import re
import time
from datetime import datetime

from .config import settings
from .db import query
from .errors import ApiError

COLLECTION = "kymath_docs"
_client = None
_embedder = None


def _qdrant():
    global _client
    if _client is None:
        from qdrant_client import QdrantClient

        _client = QdrantClient(path=settings.qdrant_path)
    return _client


def _embed_model():
    global _embedder
    if _embedder is None:
        from fastembed import TextEmbedding

        _embedder = TextEmbedding(model_name=settings.embed_model)
    return _embedder


def embed_texts(texts: list[str]) -> list[list[float]]:
    vectors = _embed_model().embed(texts)
    return [list(map(float, v)) for v in vectors]


def _bigrams(text: str) -> list[str]:
    clean = re.sub(r"\s+", "", text or "")
    if len(clean) < 2:
        return [clean] if clean else []
    return [clean[i : i + 2] for i in range(len(clean) - 1)]


def corpus_meta() -> dict:
    if settings.corpus_meta_path.exists():
        try:
            return json.loads(settings.corpus_meta_path.read_text(encoding="utf-8"))
        except Exception:
            pass
    return {"corpusVersion": settings.corpus_version, "docs": 0, "updatedAt": None}


def qdrant_status() -> str:
    try:
        _qdrant().get_collections()
        return "UP"
    except Exception:
        return "DOWN"


def _question_docs() -> list[dict]:
    rows = query(
        "SELECT id, source_code, stem, answer, analysis, exam_type, q_type FROM question ORDER BY id"
    )
    kp_rows = query(
        "SELECT qk.question_id, kp.id AS kp_id, kp.name AS kp_name "
        "FROM question_kp qk JOIN knowledge_point kp ON kp.id = qk.kp_id"
    )
    kp_map: dict[int, list[tuple[int, str]]] = {}
    for row in kp_rows:
        kp_map.setdefault(int(row["question_id"]), []).append((int(row["kp_id"]), row["kp_name"] or ""))
    docs = []
    for row in rows:
        kps = kp_map.get(int(row["id"]), [])
        kp_names = "、".join(name for _, name in kps if name)
        analysis = (row.get("analysis") or "").strip()
        stem = (row.get("stem") or "").strip()
        text = f"[{row['source_code']}] 考点：{kp_names}\n题干：{stem}\n解析：{analysis}"
        docs.append(
            {
                "type": "QUESTION",
                "text": text[:2000],
                "questionId": int(row["id"]),
                "sourceCode": row["source_code"],
                "kpIds": [kp_id for kp_id, _ in kps],
                "ownerUserId": 0,
            }
        )
    return docs


def _note_docs() -> list[dict]:
    docs = []
    for row in query("SELECT id, user_id, kp_id, title, content FROM note_export ORDER BY id DESC LIMIT 500"):
        content = (row.get("content") or "").strip()
        if not content:
            continue
        docs.append(
            {
                "type": "NOTE",
                "text": f"[NOTE-{row['id']}] {row.get('title') or ''}\n{content}"[:2000],
                "noteId": int(row["id"]),
                "sourceCode": f"NOTE-{row['id']}",
                "kpIds": [int(row["kp_id"])] if row.get("kp_id") else [],
                "ownerUserId": int(row["user_id"]),
            }
        )
    for row in query("SELECT id, user_id, kp_id, title, content FROM knowledge_card ORDER BY id DESC LIMIT 500"):
        content = (row.get("content") or "").strip()
        if not content:
            continue
        docs.append(
            {
                "type": "CARD",
                "text": f"[CARD-{row['id']}] {row.get('title') or ''}\n{content}"[:2000],
                "cardId": int(row["id"]),
                "sourceCode": f"CARD-{row['id']}",
                "kpIds": [int(row["kp_id"])] if row.get("kp_id") else [],
                "ownerUserId": int(row["user_id"]),
            }
        )
    return docs


def rebuild_index() -> dict:
    """离线全量重建：question + note_export + knowledge_card → Qdrant。"""
    started = time.time()
    docs = _question_docs() + _note_docs()
    if not docs:
        raise ApiError(6003, "语料为空，无法建索引", 503)
    from qdrant_client.models import Distance, PointStruct, VectorParams

    vectors = embed_texts([d["text"] for d in docs])
    dim = len(vectors[0])
    client = _qdrant()
    try:
        client.delete_collection(COLLECTION)
    except Exception:
        pass
    client.create_collection(COLLECTION, vectors_config=VectorParams(size=dim, distance=Distance.COSINE))
    points = [
        PointStruct(id=idx + 1, vector=vectors[idx], payload=doc)
        for idx, doc in enumerate(docs)
    ]
    batch = 64
    for i in range(0, len(points), batch):
        client.upsert(COLLECTION, points=points[i : i + batch])
    meta = {
        "corpusVersion": settings.corpus_version,
        "docs": len(docs),
        "dim": dim,
        "embedModel": settings.embed_model,
        "updatedAt": datetime.now().isoformat(timespec="seconds"),
    }
    settings.corpus_meta_path.parent.mkdir(parents=True, exist_ok=True)
    settings.corpus_meta_path.write_text(json.dumps(meta, ensure_ascii=False), encoding="utf-8")
    return {**meta, "durationMs": int((time.time() - started) * 1000)}


def _keyword_fallback(query_text: str, kp_id: int | None, question_id: int | None, limit: int = 6) -> list[dict]:
    """Qdrant/向量模型不可用时的降级检索：MySQL 关键词匹配。"""
    if question_id:
        rows = query(
            "SELECT id, source_code, stem, analysis FROM question WHERE id = %s", (question_id,)
        )
    elif kp_id:
        rows = query(
            "SELECT q.id, q.source_code, q.stem, q.analysis FROM question q "
            "JOIN question_kp qk ON qk.question_id = q.id WHERE qk.kp_id = %s ORDER BY q.id LIMIT %s",
            (kp_id, limit),
        )
    else:
        kw = (query_text or "").strip()[:20]
        rows = query(
            "SELECT id, source_code, stem, analysis FROM question WHERE stem LIKE %s OR source_code LIKE %s ORDER BY id LIMIT %s",
            (f"%{kw}%", f"%{kw}%", limit),
        )
    return [
        {
            "type": "QUESTION",
            "score": 0.5,
            "questionId": int(r["id"]),
            "sourceCode": r["source_code"],
            "kpId": kp_id,
            "text": f"[{r['source_code']}]\n题干：{r.get('stem') or ''}\n解析：{r.get('analysis') or ''}"[:2000],
        }
        for r in rows
    ]


def retrieve(
    query_text: str,
    kp_id: int | None = None,
    question_id: int | None = None,
    owner_user_id: int | None = None,
    top_k: int = 6,
) -> tuple[list[dict], float, str]:
    """混合检索：稠密向量 top20 + BM25 重排 + RRF 融合；返回 (docs, 最大余弦相似度, 检索模式)。"""
    try:
        from qdrant_client.models import FieldCondition, Filter, MatchValue

        client = _qdrant()
        vec = embed_texts([query_text])[0]
        conditions = []
        if kp_id:
            conditions.append(FieldCondition(key="kpIds", match=MatchValue(value=int(kp_id))))
        flt = Filter(must=conditions) if conditions else None
        if hasattr(client, "query_points"):
            points = client.query_points(COLLECTION, query=vec, limit=20, query_filter=flt).points
        else:
            points = client.search(COLLECTION, query_vector=vec, limit=20, query_filter=flt)
        if not points:
            return _keyword_fallback(query_text, kp_id, question_id, top_k), 0.0, "KEYWORD"
        max_sim = max(float(p.score) for p in points)
        candidates = []
        for rank, p in enumerate(points):
            payload = p.payload or {}
            candidates.append(
                {
                    "type": payload.get("type", "QUESTION"),
                    "denseScore": float(p.score),
                    "denseRank": rank,
                    "questionId": payload.get("questionId"),
                    "sourceCode": payload.get("sourceCode"),
                    "kpId": (payload.get("kpIds") or [None])[0],
                    "text": payload.get("text", ""),
                    "ownerUserId": payload.get("ownerUserId", 0),
                }
            )
        # BM25 稀疏打分（中文按字符二元组切分）
        try:
            from rank_bm25 import BM25Okapi

            corpus = [_bigrams(c["text"]) for c in candidates]
            bm25 = BM25Okapi(corpus)
            sparse_scores = bm25.get_scores(_bigrams(query_text))
            order = sorted(range(len(candidates)), key=lambda i: sparse_scores[i], reverse=True)
            sparse_rank = {idx: r for r, idx in enumerate(order)}
        except Exception:
            sparse_rank = {i: i for i in range(len(candidates))}
        # RRF 融合（k=60）
        for i, c in enumerate(candidates):
            c["rrf"] = 1.0 / (60 + c["denseRank"]) + 1.0 / (60 + sparse_rank.get(i, len(candidates)))
        candidates.sort(key=lambda c: c["rrf"], reverse=True)
        filtered = [
            c for c in candidates if not owner_user_id or c.get("ownerUserId") in (0, owner_user_id)
        ]
        results = filtered[:top_k]
        for c in results:
            c["score"] = round(c["denseScore"], 4)
        return results, max_sim, "HYBRID"
    except Exception:
        return _keyword_fallback(query_text, kp_id, question_id, top_k), 0.0, "KEYWORD"


def index_note(note_id: int, user_id: int, kp_id: int | None, title: str, content: str) -> bool:
    """把导出的笔记写入个人语料（owner_user_id=uid）。"""
    try:
        from qdrant_client.models import PointStruct

        client = _qdrant()
        names = {c.name for c in client.get_collections().collections}
        if COLLECTION not in names:
            return False
        text = f"[NOTE-{note_id}] {title or ''}\n{content}"[:2000]
        vec = embed_texts([text])[0]
        point_id = int(time.time() * 1000) % 2_000_000_000 + note_id
        payload = {
            "type": "NOTE",
            "text": text,
            "noteId": note_id,
            "sourceCode": f"NOTE-{note_id}",
            "kpIds": [int(kp_id)] if kp_id else [],
            "ownerUserId": int(user_id),
        }
        client.upsert(COLLECTION, points=[PointStruct(id=point_id, vector=vec, payload=payload)])
        return True
    except Exception:
        return False
