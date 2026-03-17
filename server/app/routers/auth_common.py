from __future__ import annotations

from fastapi import Header, HTTPException

from app.services.user_store import UserIdentity, get_user_store


def extract_bearer_token(authorization: str | None) -> str | None:
    if not authorization:
        return None
    value = authorization.strip()
    if not value:
        return None
    lower = value.lower()
    if not lower.startswith("bearer "):
        return None
    token = value[7:].strip()
    return token or None


def require_current_user(authorization: str | None = Header(default=None)) -> UserIdentity:
    token = extract_bearer_token(authorization)
    if not token:
        raise HTTPException(status_code=401, detail="缺少登录凭证")

    user = get_user_store().get_user_by_token(token)
    if user is None:
        raise HTTPException(status_code=401, detail="登录已过期，请重新登录")
    return user
