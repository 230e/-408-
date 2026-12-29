from contextlib import contextmanager
from datetime import date
from typing import Any, Iterable

import pymysql
import redis

from .config import settings

_redis_client: redis.Redis | None = None


def get_conn():
    return pymysql.connect(
        host=settings.db_host,
        port=settings.db_port,
        user=settings.db_user,
        password=settings.db_password,
        database=settings.db_name,
        charset="utf8mb4",
        cursorclass=pymysql.cursors.DictCursor,
        autocommit=True,
        connect_timeout=5,
    )


@contextmanager
def cursor():
    conn = get_conn()
    try:
        with conn.cursor() as cur:
            yield cur
    finally:
        conn.close()


def query(sql: str, args: Iterable[Any] | None = None) -> list[dict]:
    with cursor() as cur:
        cur.execute(sql, tuple(args) if args else ())
        return list(cur.fetchall())


def query_one(sql: str, args: Iterable[Any] | None = None) -> dict | None:
    rows = query(sql, args)
    return rows[0] if rows else None


def execute(sql: str, args: Iterable[Any] | None = None) -> int:
    with cursor() as cur:
        cur.execute(sql, tuple(args) if args else ())
        return int(cur.lastrowid or 0)


def redis_client() -> redis.Redis:
    global _redis_client
    if _redis_client is None:
        _redis_client = redis.Redis(
            host=settings.redis_host,
            port=settings.redis_port,
            decode_responses=True,
            socket_timeout=3,
            socket_connect_timeout=2,
        )
    return _redis_client


def today_key() -> str:
    return date.today().isoformat()
