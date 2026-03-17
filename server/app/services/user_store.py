from __future__ import annotations

import base64
import hashlib
import json
import os
import secrets
import sqlite3
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from typing import Any, Optional

from app.config import settings


def _utcnow_iso() -> str:
    return datetime.now(timezone.utc).isoformat()


def _parse_iso(value: str) -> datetime:
    return datetime.fromisoformat(value)


@dataclass
class UserIdentity:
    user_id: int
    username: str
    nickname: str
    preferred_style: str
    preferred_category: str
    budget_min: Optional[float]
    budget_max: Optional[float]


class UserStore:
    def __init__(self, db_path: str):
        self.db_path = db_path

    def _connect(self) -> sqlite3.Connection:
        conn = sqlite3.connect(self.db_path, check_same_thread=False)
        conn.row_factory = sqlite3.Row
        return conn

    def init_db(self) -> None:
        os.makedirs(os.path.dirname(self.db_path), exist_ok=True)
        with self._connect() as conn:
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS users (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    username TEXT UNIQUE NOT NULL,
                    password_hash TEXT NOT NULL,
                    password_salt TEXT NOT NULL,
                    nickname TEXT NOT NULL,
                    preferred_style TEXT NOT NULL DEFAULT '',
                    preferred_category TEXT NOT NULL DEFAULT '',
                    budget_min REAL,
                    budget_max REAL,
                    created_at TEXT NOT NULL,
                    updated_at TEXT NOT NULL
                )
                """
            )
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS sessions (
                    token TEXT PRIMARY KEY,
                    user_id INTEGER NOT NULL,
                    created_at TEXT NOT NULL,
                    expires_at TEXT NOT NULL,
                    FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE
                )
                """
            )
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS history_records (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    user_id INTEGER NOT NULL,
                    action_type TEXT NOT NULL,
                    query_text TEXT NOT NULL,
                    result_json TEXT NOT NULL,
                    created_at TEXT NOT NULL,
                    FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE
                )
                """
            )

    def _hash_password(self, password: str, salt_bytes: bytes) -> str:
        digest = hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), salt_bytes, 200_000)
        return base64.b64encode(digest).decode("ascii")

    def create_user(
        self,
        username: str,
        password: str,
        nickname: str,
        preferred_style: str = "",
        preferred_category: str = "",
        budget_min: Optional[float] = None,
        budget_max: Optional[float] = None,
    ) -> int:
        salt_bytes = os.urandom(16)
        salt = base64.b64encode(salt_bytes).decode("ascii")
        password_hash = self._hash_password(password, salt_bytes)
        now = _utcnow_iso()

        with self._connect() as conn:
            cur = conn.execute(
                """
                INSERT INTO users (
                    username, password_hash, password_salt, nickname,
                    preferred_style, preferred_category, budget_min, budget_max,
                    created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    username,
                    password_hash,
                    salt,
                    nickname,
                    preferred_style,
                    preferred_category,
                    budget_min,
                    budget_max,
                    now,
                    now,
                ),
            )
            return int(cur.lastrowid)

    def verify_user(self, username: str, password: str) -> Optional[UserIdentity]:
        with self._connect() as conn:
            row = conn.execute(
                """
                SELECT id, username, password_hash, password_salt, nickname,
                       preferred_style, preferred_category, budget_min, budget_max
                FROM users WHERE username = ?
                """,
                (username,),
            ).fetchone()

            if row is None:
                return None

            salt_bytes = base64.b64decode(row["password_salt"].encode("ascii"))
            expected = row["password_hash"]
            actual = self._hash_password(password, salt_bytes)
            if not secrets.compare_digest(actual, expected):
                return None

            return UserIdentity(
                user_id=int(row["id"]),
                username=str(row["username"]),
                nickname=str(row["nickname"]),
                preferred_style=str(row["preferred_style"] or ""),
                preferred_category=str(row["preferred_category"] or ""),
                budget_min=float(row["budget_min"]) if row["budget_min"] is not None else None,
                budget_max=float(row["budget_max"]) if row["budget_max"] is not None else None,
            )

    def create_session(self, user_id: int) -> tuple[str, str]:
        token = secrets.token_urlsafe(32)
        now = datetime.now(timezone.utc)
        expires = now + timedelta(days=settings.auth_session_days)
        with self._connect() as conn:
            conn.execute(
                """
                INSERT INTO sessions (token, user_id, created_at, expires_at)
                VALUES (?, ?, ?, ?)
                """,
                (token, user_id, now.isoformat(), expires.isoformat()),
            )
        return token, expires.isoformat()

    def revoke_session(self, token: str) -> None:
        with self._connect() as conn:
            conn.execute("DELETE FROM sessions WHERE token = ?", (token,))

    def get_user_by_token(self, token: str) -> Optional[UserIdentity]:
        with self._connect() as conn:
            row = conn.execute(
                """
                SELECT s.user_id, s.expires_at, u.username, u.nickname,
                       u.preferred_style, u.preferred_category, u.budget_min, u.budget_max
                FROM sessions s
                JOIN users u ON u.id = s.user_id
                WHERE s.token = ?
                """,
                (token,),
            ).fetchone()

            if row is None:
                return None

            expires = _parse_iso(str(row["expires_at"]))
            if datetime.now(timezone.utc) > expires:
                conn.execute("DELETE FROM sessions WHERE token = ?", (token,))
                return None

            return UserIdentity(
                user_id=int(row["user_id"]),
                username=str(row["username"]),
                nickname=str(row["nickname"]),
                preferred_style=str(row["preferred_style"] or ""),
                preferred_category=str(row["preferred_category"] or ""),
                budget_min=float(row["budget_min"]) if row["budget_min"] is not None else None,
                budget_max=float(row["budget_max"]) if row["budget_max"] is not None else None,
            )

    def update_profile(
        self,
        user_id: int,
        nickname: str,
        preferred_style: str,
        preferred_category: str,
        budget_min: Optional[float],
        budget_max: Optional[float],
    ) -> UserIdentity:
        with self._connect() as conn:
            conn.execute(
                """
                UPDATE users
                SET nickname = ?, preferred_style = ?, preferred_category = ?,
                    budget_min = ?, budget_max = ?, updated_at = ?
                WHERE id = ?
                """,
                (
                    nickname,
                    preferred_style,
                    preferred_category,
                    budget_min,
                    budget_max,
                    _utcnow_iso(),
                    user_id,
                ),
            )
            row = conn.execute(
                """
                SELECT id, username, nickname, preferred_style, preferred_category, budget_min, budget_max
                FROM users WHERE id = ?
                """,
                (user_id,),
            ).fetchone()

            if row is None:
                raise ValueError("User not found")

            return UserIdentity(
                user_id=int(row["id"]),
                username=str(row["username"]),
                nickname=str(row["nickname"]),
                preferred_style=str(row["preferred_style"] or ""),
                preferred_category=str(row["preferred_category"] or ""),
                budget_min=float(row["budget_min"]) if row["budget_min"] is not None else None,
                budget_max=float(row["budget_max"]) if row["budget_max"] is not None else None,
            )

    def add_history_record(self, user_id: int, action_type: str, query_text: str, result: dict[str, Any]) -> int:
        with self._connect() as conn:
            cur = conn.execute(
                """
                INSERT INTO history_records (user_id, action_type, query_text, result_json, created_at)
                VALUES (?, ?, ?, ?, ?)
                """,
                (
                    user_id,
                    action_type,
                    query_text,
                    json.dumps(result, ensure_ascii=False),
                    _utcnow_iso(),
                ),
            )
            return int(cur.lastrowid)

    def list_history_records(self, user_id: int, limit: int = 50) -> list[dict[str, Any]]:
        with self._connect() as conn:
            rows = conn.execute(
                """
                SELECT id, action_type, query_text, result_json, created_at
                FROM history_records
                WHERE user_id = ?
                ORDER BY id DESC
                LIMIT ?
                """,
                (user_id, max(1, min(limit, 200))),
            ).fetchall()

        out: list[dict[str, Any]] = []
        for row in rows:
            try:
                payload = json.loads(str(row["result_json"]))
            except Exception:
                payload = {}
            out.append(
                {
                    "id": int(row["id"]),
                    "action_type": str(row["action_type"]),
                    "query_text": str(row["query_text"]),
                    "result": payload,
                    "created_at": str(row["created_at"]),
                }
            )
        return out

    def get_history_record(self, record_id: int, user_id: int) -> Optional[dict[str, Any]]:
        with self._connect() as conn:
            row = conn.execute(
                """
                SELECT id, action_type, query_text, result_json, created_at
                FROM history_records
                WHERE id = ? AND user_id = ?
                """,
                (record_id, user_id),
            ).fetchone()

        if row is None:
            return None

        try:
            payload = json.loads(str(row["result_json"]))
        except Exception:
            payload = {}

        return {
            "id": int(row["id"]),
            "action_type": str(row["action_type"]),
            "query_text": str(row["query_text"]),
            "result": payload,
            "created_at": str(row["created_at"]),
        }


_store: Optional[UserStore] = None


def get_user_store() -> UserStore:
    global _store
    if _store is None:
        _store = UserStore(settings.database_path)
    return _store
