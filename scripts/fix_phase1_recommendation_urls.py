#!/usr/bin/env python3
"""Batch-fix historical Phase1 recommendation product URLs.

Normalizes candidate product_url values in:
  outputs/phase1/**/recommendations.json

to canonical Amazon product links:
  https://www.amazon.com/dp/<ASIN>

Usage:
  python scripts/fix_phase1_recommendation_urls.py --dry-run
  python scripts/fix_phase1_recommendation_urls.py
  python scripts/fix_phase1_recommendation_urls.py --root outputs/phase1
"""

from __future__ import annotations

import argparse
import json
import re
from pathlib import Path
from typing import Optional
from urllib.parse import parse_qs, unquote, urlparse


ASIN_PATTERNS = [
    re.compile(r"/dp/([A-Z0-9]{10})(?:[/?]|$)", re.IGNORECASE),
    re.compile(r"/gp/product/([A-Z0-9]{10})(?:[/?]|$)", re.IGNORECASE),
    re.compile(r"\b([A-Z0-9]{10})\b"),
]
AMAZON_DOMAIN_RE = re.compile(r"(?:^|\.)amazon\.[a-z.]+$", re.IGNORECASE)


def _extract_asin(text: str) -> str:
    if not text:
        return ""
    for pattern in ASIN_PATTERNS:
        m = pattern.search(text)
        if m:
            val = m.group(1).upper()
            if re.fullmatch(r"[A-Z0-9]{10}", val):
                return val
    return ""


def _extract_amazon_host(url: str) -> str:
    """Best-effort amazon host detection (fallback amazon.com)."""
    candidates = [url]

    try:
        parsed = urlparse(url)
        qs = parse_qs(parsed.query)
        nested = qs.get("url")
        if nested:
            nested_url = unquote(str(nested[0]))
            if nested_url.startswith("/"):
                nested_url = f"https://www.amazon.com{nested_url}"
            candidates.append(nested_url)

        if "/https://www.amazon." in parsed.path:
            idx = parsed.path.find("/https://")
            if idx >= 0:
                embedded = unquote(parsed.path[idx + 1 :])
                candidates.append(embedded)
    except Exception:
        pass

    for c in candidates:
        try:
            host = (urlparse(c).hostname or "").lower().strip()
            if not host:
                continue
            host = host[4:] if host.startswith("www.") else host
            if AMAZON_DOMAIN_RE.search(host):
                return host
        except Exception:
            continue

    return "amazon.com"


def _normalize_product_url(url: str) -> Optional[str]:
    text = (url or "").strip()
    if not text:
        return None

    # Try direct ASIN extraction first.
    asin = _extract_asin(text)
    if asin:
        host = _extract_amazon_host(text)
        return f"https://www.{host}/dp/{asin}"

    # Try nested URL in query/path for ad redirect links.
    try:
        parsed = urlparse(text)
        qs = parse_qs(parsed.query)
        nested = qs.get("url")
        if nested:
            nested_url = unquote(str(nested[0]))
            if nested_url.startswith("/"):
                nested_url = f"https://www.amazon.com{nested_url}"
            asin = _extract_asin(nested_url)
            if asin:
                host = _extract_amazon_host(nested_url)
                return f"https://www.{host}/dp/{asin}"

        if "/https://www.amazon." in parsed.path:
            idx = parsed.path.find("/https://")
            if idx >= 0:
                embedded = unquote(parsed.path[idx + 1 :])
                asin = _extract_asin(embedded)
                if asin:
                    host = _extract_amazon_host(embedded)
                    return f"https://www.{host}/dp/{asin}"
    except Exception:
        return None

    return None


def _process_file(path: Path, dry_run: bool) -> tuple[int, int]:
    """Returns (candidates_seen, candidates_changed)."""
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except Exception:
        return 0, 0

    candidates = data.get("candidates")
    if not isinstance(candidates, list):
        return 0, 0

    seen = 0
    changed = 0

    for item in candidates:
        if not isinstance(item, dict):
            continue
        seen += 1

        old_url = str(item.get("product_url") or "").strip()
        if not old_url:
            continue

        new_url = _normalize_product_url(old_url)
        if not new_url:
            continue

        if new_url != old_url:
            item["product_url"] = new_url
            changed += 1

    if changed > 0 and not dry_run:
        path.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")

    return seen, changed


def main() -> int:
    parser = argparse.ArgumentParser(description="Fix old phase1 recommendations product_url to canonical /dp/ASIN URLs.")
    parser.add_argument("--root", default="outputs/phase1", help="Root directory to scan.")
    parser.add_argument("--dry-run", action="store_true", help="Preview changes without writing files.")
    args = parser.parse_args()

    root = Path(args.root).resolve()
    if not root.exists():
        print(f"[ERR] Root not found: {root}")
        return 1

    files = sorted(root.rglob("recommendations.json"))
    if not files:
        print(f"[OK] No recommendations.json found under: {root}")
        return 0

    files_changed = 0
    total_seen = 0
    total_changed = 0

    for fp in files:
        seen, changed = _process_file(fp, args.dry_run)
        total_seen += seen
        total_changed += changed
        if changed > 0:
            files_changed += 1
            print(f"[FIX] {fp}  changed={changed}")

    mode = "DRY-RUN" if args.dry_run else "WRITE"
    print("-" * 72)
    print(f"[{mode}] files_scanned={len(files)} files_changed={files_changed} candidates_seen={total_seen} candidates_changed={total_changed}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
