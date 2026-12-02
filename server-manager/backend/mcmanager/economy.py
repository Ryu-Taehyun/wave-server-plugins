"""
캐시 이상 변동 감시: WaveCore 플레이어 파일의 캐시(money) · 유료 캐시(exmoney)를 1분마다 비교해서
- 짧은 시간(기본 10분)에 한 사람이 너무 많이 늘거나 줄면
- 유료 캐시가 늘면 (관리자 지급 · 결제 말고는 늘 일이 없음)
- 서버 전체 합계가 갑자기 늘면
폰으로 알림. 복사 버그 · 해킹 · 도박 어뷰징을 빨리 알아채기 위한 것.
한계: WaveCore 가 파일에 저장한 시점 기준이라 (접속 종료 · 자동 저장) 변동이 늦게 보일 수 있음.
"""
from __future__ import annotations

import asyncio
import collections
import json
import time

from .db import DB
from .wave import Wave

DEFAULTS = {"enabled": True, "gain": 5_000_000, "loss": 5_000_000, "window_min": 10, "paid": 10_000, "total_pct": 20}
LIMITS = {"gain": (1, 10**12), "loss": (1, 10**12), "window_min": (1, 120), "paid": (1, 10**12), "total_pct": (1, 1000)}
COOLDOWN = 1800   # 같은 사람 · 같은 종류는 30분에 한 번만 기록 · 알림
LABEL = {"gain": "캐시가 짧은 시간에 크게 늘었습니다", "loss": "캐시가 짧은 시간에 크게 줄었습니다",
         "paid": "유료 캐시가 늘었습니다", "total": "서버 전체 캐시가 갑자기 늘었습니다"}


class Economy:
    def __init__(self, db: DB, wave: Wave, on_alert=None, on_event=None):
        self.db, self.wave, self.on_alert, self.on_event = db, wave, on_alert, on_event
        self.last: dict[str, tuple[int, int]] = {}                       # uuid → (money, exmoney)
        self.moves: dict[str, collections.deque] = collections.defaultdict(collections.deque)   # uuid → (ts, d_money)
        self.flagged: dict[tuple[str, str], float] = {}
        self._totals_at = 0.0

    # ---------------- 설정 ----------------

    def settings(self) -> dict:
        raw = json.loads(self.db.setting("economy", "{}") or "{}")
        return {**DEFAULTS, **{k: raw[k] for k in DEFAULTS if k in raw}}

    def save_settings(self, data: dict) -> dict:
        cur = self.settings()
        if "enabled" in data:
            cur["enabled"] = bool(data["enabled"])
        for k, (lo, hi) in LIMITS.items():
            if k in data:
                try:
                    cur[k] = max(lo, min(hi, int(data[k])))
                except (TypeError, ValueError):
                    raise ValueError(f"{k} 는 숫자여야 합니다")
        self.db.set_setting("economy", json.dumps(cur))
        return cur

    # ---------------- 감시 ----------------

    @staticmethod
    def _n(v) -> int:
        return int(v) if isinstance(v, (int, float)) else 0

    async def scan(self, now: float | None = None) -> list[dict]:
        """한 번 비교. 새로 기록한 이상 변동 목록"""
        now = now or time.time()
        s = self.settings()
        players = await asyncio.to_thread(self.wave.players, 0)
        events: list[dict] = []
        first = not self.last
        window = s["window_min"] * 60
        total = paid_total = 0
        for p in players:
            uid, name = p.get("uuid"), str(p.get("name", "?"))
            money, paid = self._n(p.get("money")), self._n(p.get("exmoney"))
            total += money
            paid_total += paid
            prev = self.last.get(uid)
            self.last[uid] = (money, paid)
            if prev is None or first:
                continue
            dq = self.moves[uid]
            if money != prev[0]:
                dq.append((now, money - prev[0]))
            while dq and now - dq[0][0] > window:
                dq.popleft()
            gains = sum(d for _, d in dq if d > 0)
            losses = -sum(d for _, d in dq if d < 0)
            if s["enabled"]:
                if gains >= s["gain"]:
                    events += self._flag(now, uid, name, "gain", gains, money, f"{s['window_min']}분 동안 +{gains:,}")
                if losses >= s["loss"]:
                    events += self._flag(now, uid, name, "loss", -losses, money, f"{s['window_min']}분 동안 -{losses:,}")
                if paid - prev[1] >= s["paid"]:
                    events += self._flag(now, uid, name, "paid", paid - prev[1], paid, f"유료 캐시 +{paid - prev[1]:,} (잔액 {paid:,})")
        if not first and s["enabled"]:
            events += self._check_total(now, total, s)
        if now - self._totals_at >= 300 and players:
            self._totals_at = now
            self.db.x("INSERT OR REPLACE INTO economy_totals (ts, money, paid, players) VALUES (?, ?, ?, ?)", (int(now), total, paid_total, len(players)))
            self.db.x("DELETE FROM economy_totals WHERE ts < ?", (int(now) - 14 * 86400,))
            self.db.x("DELETE FROM economy_events WHERE ts < ?", (int(now) - 90 * 86400,))
        for e in events:
            if self.on_event:
                await self.on_event("economy", e)
            if self.on_alert:
                await self.on_alert("economy", f"캐시 이상 · {e['name']}", f"{LABEL[e['kind']]}\n{e['note']}")
        return events

    def _flag(self, now: float, uid: str, name: str, kind: str, delta: int, balance: int, note: str) -> list[dict]:
        key = (uid, kind)
        if now - self.flagged.get(key, 0) < COOLDOWN:
            return []
        self.flagged[key] = now
        eid = self.db.x("INSERT INTO economy_events (ts, name, kind, delta, balance, note) VALUES (?, ?, ?, ?, ?, ?)", (int(now), name, kind, delta, balance, note))
        return [{"id": eid, "ts": int(now), "name": name, "kind": kind, "delta": delta, "balance": balance, "note": note}]

    def _check_total(self, now: float, total: int, s: dict) -> list[dict]:
        old = self.db.one("SELECT money FROM economy_totals WHERE ts <= ? ORDER BY ts DESC LIMIT 1", (int(now) - s["window_min"] * 60,))
        if not old or old["money"] <= 0 or (total - old["money"]) * 100 < old["money"] * s["total_pct"]:
            return []
        return self._flag(now, "*", "서버 전체", "total", total - old["money"], total, f"{s['window_min']}분 전 {old['money']:,} → {total:,}")

    # ---------------- 조회 ----------------

    def overview(self) -> dict:
        since = int(time.time()) - 86400
        return {"settings": self.settings(), "events": self.db.q("SELECT * FROM economy_events ORDER BY id DESC LIMIT 100"),
                "totals": self.db.q("SELECT ts, money, paid, players FROM economy_totals WHERE ts >= ? ORDER BY ts", (since,))}

    async def run(self) -> None:
        await asyncio.sleep(20)
        while True:
            try:
                if self.wave.available:
                    await self.scan()
            except Exception:
                pass
            await asyncio.sleep(60)
