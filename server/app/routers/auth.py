from __future__ import annotations

from fastapi import APIRouter, Depends, Header, HTTPException
from pydantic import BaseModel, Field, field_validator
import sqlite3
import re

from app.routers.auth_common import extract_bearer_token, require_current_user
from app.services.user_store import UserIdentity, get_user_store


router = APIRouter()

_USERNAME_RE = re.compile(r"^[A-Za-z0-9_]{4,20}$")


def _validate_password_strength(password: str) -> str:
    if len(password) < 8 or len(password) > 20:
        raise ValueError("密码长度需为8-20位")
    if password != password.strip():
        raise ValueError("密码前后不能有空格")
    if not any(c.islower() for c in password):
        raise ValueError("密码需包含小写字母")
    if not any(c.isupper() for c in password):
        raise ValueError("密码需包含大写字母")
    if not any(c.isdigit() for c in password):
        raise ValueError("密码需包含数字")
    if not any(not c.isalnum() for c in password):
        raise ValueError("密码需包含特殊字符")
    return password


class RegisterRequest(BaseModel):
    username: str = Field(min_length=3, max_length=50)
    password: str = Field(min_length=6, max_length=128)
    nickname: str = Field(min_length=1, max_length=50)
    preferred_style: str = ""
    preferred_category: str = ""
    budget_min: float | None = None
    budget_max: float | None = None

    @field_validator("username")
    @classmethod
    def _validate_username(cls, v: str) -> str:
        s = v.strip()
        if not _USERNAME_RE.fullmatch(s):
            raise ValueError("用户名需为4-20位，仅支持字母、数字、下划线")
        return s

    @field_validator("password")
    @classmethod
    def _validate_password(cls, v: str) -> str:
        return _validate_password_strength(v)

    @field_validator("nickname")
    @classmethod
    def _validate_nickname(cls, v: str) -> str:
        s = v.strip()
        if len(s) < 2 or len(s) > 20:
            raise ValueError("昵称长度需为2-20位")
        return s


class LoginRequest(BaseModel):
    username: str
    password: str

    @field_validator("username")
    @classmethod
    def _validate_login_username(cls, v: str) -> str:
        s = v.strip()
        if not s:
            raise ValueError("用户名不能为空")
        return s

    @field_validator("password")
    @classmethod
    def _validate_login_password(cls, v: str) -> str:
        if not v:
            raise ValueError("密码不能为空")
        return v


class ProfileUpdateRequest(BaseModel):
    nickname: str = Field(min_length=1, max_length=50)
    preferred_style: str = ""
    preferred_category: str = ""
    budget_min: float | None = None
    budget_max: float | None = None

    @field_validator("nickname")
    @classmethod
    def _validate_profile_nickname(cls, v: str) -> str:
        s = v.strip()
        if len(s) < 2 or len(s) > 20:
            raise ValueError("昵称长度需为2-20位")
        return s


class UserProfileResponse(BaseModel):
    user_id: int
    username: str
    nickname: str
    preferred_style: str
    preferred_category: str
    budget_min: float | None = None
    budget_max: float | None = None


class AuthResponse(BaseModel):
    token: str
    expires_at: str
    profile: UserProfileResponse


class LogoutResponse(BaseModel):
    success: bool


def _profile(user: UserIdentity) -> UserProfileResponse:
    return UserProfileResponse(
        user_id=user.user_id,
        username=user.username,
        nickname=user.nickname,
        preferred_style=user.preferred_style,
        preferred_category=user.preferred_category,
        budget_min=user.budget_min,
        budget_max=user.budget_max,
    )


@router.post("/register", response_model=AuthResponse)
def register(req: RegisterRequest):
    if req.budget_min is not None and req.budget_max is not None and req.budget_min > req.budget_max:
        raise HTTPException(status_code=400, detail="预算区间不合法")

    store = get_user_store()
    try:
        user_id = store.create_user(
            username=req.username.strip(),
            password=req.password,
            nickname=req.nickname.strip(),
            preferred_style=req.preferred_style.strip(),
            preferred_category=req.preferred_category.strip(),
            budget_min=req.budget_min,
            budget_max=req.budget_max,
        )
    except sqlite3.IntegrityError:
        raise HTTPException(status_code=409, detail="用户名已存在")

    identity = store.verify_user(req.username.strip(), req.password)
    if identity is None:
        raise HTTPException(status_code=500, detail="账号创建失败")
    token, expires_at = store.create_session(user_id=user_id)
    return AuthResponse(token=token, expires_at=expires_at, profile=_profile(identity))


@router.post("/login", response_model=AuthResponse)
def login(req: LoginRequest):
    store = get_user_store()
    identity = store.verify_user(req.username.strip(), req.password)
    if identity is None:
        raise HTTPException(status_code=401, detail="用户名或密码错误")

    token, expires_at = store.create_session(user_id=identity.user_id)
    return AuthResponse(token=token, expires_at=expires_at, profile=_profile(identity))


@router.post("/logout", response_model=LogoutResponse)
def logout(authorization: str | None = Header(default=None)):
    token = extract_bearer_token(authorization)
    if token:
        get_user_store().revoke_session(token)
    return LogoutResponse(success=True)


@router.get("/me", response_model=UserProfileResponse)
def me(current_user: UserIdentity = Depends(require_current_user)):
    return _profile(current_user)


@router.put("/profile", response_model=UserProfileResponse)
def update_profile(req: ProfileUpdateRequest, current_user: UserIdentity = Depends(require_current_user)):
    if req.budget_min is not None and req.budget_max is not None and req.budget_min > req.budget_max:
        raise HTTPException(status_code=400, detail="预算区间不合法")

    identity = get_user_store().update_profile(
        user_id=current_user.user_id,
        nickname=req.nickname.strip(),
        preferred_style=req.preferred_style.strip(),
        preferred_category=req.preferred_category.strip(),
        budget_min=req.budget_min,
        budget_max=req.budget_max,
    )
    return _profile(identity)
