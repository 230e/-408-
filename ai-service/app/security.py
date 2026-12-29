from datetime import date

import jwt as pyjwt
from fastapi import Depends, Header

from .config import settings
from .db import redis_client
from .errors import ApiError


def current_user(authorization: str | None = Header(default=None)) -> dict:
    """校验共享 secret 签发的 access token（API §1.1），并查 Redis 登出黑名单。"""
    if not authorization or not authorization.lower().startswith("bearer "):
        raise ApiError(2001, "未登录 / token 缺失", 401)
    token = authorization[7:].strip()
    try:
        # JJWT 的 hmacShaKeyFor 会按密钥长度自动选 HS256/HS384/HS512，这里全部接受
        payload = pyjwt.decode(token, settings.jwt_secret, algorithms=["HS256", "HS384", "HS512"])
    except Exception:
        raise ApiError(2002, "token 过期或无效", 401)
    if payload.get("type") != "access":
        raise ApiError(2002, "token 过期或无效", 401)
    jti = payload.get("jti")
    if jti:
        try:
            if redis_client().exists(f"jwt:deny:{jti}"):
                raise ApiError(2003, "已在登出黑名单", 401)
        except ApiError:
            raise
        except Exception:
            pass
    return {
        "id": int(payload["sub"]),
        "role": payload.get("role"),
        "email": payload.get("email"),
        "nickname": payload.get("nickname"),
    }


def require_admin(user: dict = Depends(current_user)) -> dict:
    if user.get("role") != "ADMIN":
        raise ApiError(2004, "角色不足", 403)
    return user


def require_internal(x_internal_token: str | None = Header(default=None, alias="X-Internal-Token")) -> None:
    if not x_internal_token or x_internal_token != settings.internal_token:
        raise ApiError(2004, "内部调用令牌无效", 403)


def check_quota(user_id: int) -> None:
    """AI 配额二次校验（Java 前置计数，AI 侧二次校验）：ai:quota:{uid}:{date}，日限 30。"""
    key = f"ai:quota:{user_id}:{date.today().isoformat()}"
    try:
        r = redis_client()
        used = int(r.get(key) or 0)
        if used >= settings.quota_per_day:
            raise ApiError(6002, "AI 日配额耗尽", 429)
        r.incr(key)
        r.expire(key, 2 * 86400)
    except ApiError:
        raise
    except Exception:
        # Redis 不可用时降级放行，不阻塞答疑
        pass
