from __future__ import annotations

from typing import Any

from fastapi import APIRouter, Depends
from pydantic import BaseModel, Field

from app.routers.auth_common import require_current_user
from app.services.user_store import UserIdentity, get_user_store


router = APIRouter()


class HistoryCreateRequest(BaseModel):
    action_type: str = Field(min_length=1, max_length=50)
    query_text: str = Field(min_length=1, max_length=500)
    result: dict[str, Any] = {}


class HistoryItemResponse(BaseModel):
    id: int
    action_type: str
    query_text: str
    result: dict[str, Any]
    created_at: str


class HistoryListResponse(BaseModel):
    items: list[HistoryItemResponse]


@router.post("", response_model=HistoryItemResponse)
def create_history(
    request: HistoryCreateRequest,
    current_user: UserIdentity = Depends(require_current_user),
):
    store = get_user_store()
    record_id = store.add_history_record(
        user_id=current_user.user_id,
        action_type=request.action_type,
        query_text=request.query_text,
        result=request.result,
    )
    item = store.get_history_record(record_id=record_id, user_id=current_user.user_id)
    if item is None:
        raise RuntimeError("History record was not found after creation")
    return HistoryItemResponse(**item)


@router.get("", response_model=HistoryListResponse)
def list_history(
    limit: int = 50,
    current_user: UserIdentity = Depends(require_current_user),
):
    items = [HistoryItemResponse(**x) for x in get_user_store().list_history_records(current_user.user_id, limit=limit)]
    return HistoryListResponse(items=items)
