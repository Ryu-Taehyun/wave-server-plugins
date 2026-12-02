"""
백업에서 플레이어 한 명만 되돌리기 (서버 전체를 되돌리지 않음)
- WaveCore 데이터: plugins/WaveCore/playerdata/<uuid>.yml (캐시 · 레벨 · 우편함 · 칭호 …)
- 인벤토리 · 엔더 상자: <월드>/playerdata/<uuid>.dat (바닐라)
순서: 접속 중이면 강퇴 → 지금 파일을 data/player-restore 에 보관 → 백업 파일로 교체 → WaveCore 에게 낡은 캐시 버리라고 알림
"""
from __future__ import annotations

import asyncio
import re
import shutil
import time
import zipfile
from pathlib import Path

from .backup import BackupError, BackupManager
from .config import Config
from .wave import Wave, parse_player

NAME = re.compile(r"^[A-Za-z0-9_]{3,16}$")
UUID = re.compile(r"^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
SHOW = ("money", "exmoney", "level", "kills", "attend-total", "last-seen")


class PlayerRestoreError(Exception):
    pass


class PlayerRestore:
    def __init__(self, cfg: Config, wave: Wave, backups: BackupManager, server, rcon):
        self.cfg, self.wave, self.backups, self.server, self.rcon = cfg, wave, backups, server, rcon

    @property
    def root(self) -> Path:
        return self.cfg.path(self.cfg.server.dir)

    @property
    def wave_dir(self) -> str:
        return self.cfg.wave.plugin_dir.strip("/\\").replace("\\", "/")

    # ---------------- 백업 안 찾기 ----------------

    def _members(self, z: zipfile.ZipFile, uuid: str) -> dict:
        wave_name = f"{self.wave_dir}/playerdata/{uuid}.yml"
        names = set(z.namelist())
        vanilla = sorted(n for n in names if re.fullmatch(rf"[^/]+/playerdata/{uuid}\.dat", n))
        return {"wave": wave_name if wave_name in names else None, "vanilla": vanilla}

    def uuid_of(self, name: str, z: zipfile.ZipFile) -> str:
        if not NAME.match(name):
            raise PlayerRestoreError("닉네임이 올바르지 않습니다")
        for p in self.wave.players(max_age=5):
            if str(p.get("name", "")).lower() == name.lower() and UUID.match(str(p.get("uuid"))):
                return p["uuid"]
        prefix = f"{self.wave_dir}/playerdata/"           # 이제 서버에 없는 사람이면 백업 안의 파일에서 찾음
        for n in z.namelist():
            if n.startswith(prefix) and n.endswith(".yml") and UUID.match(n[len(prefix):-4]):
                if str(parse_player(z.read(n).decode("utf-8", "replace")).get("name", "")).lower() == name.lower():
                    return n[len(prefix):-4]
        raise PlayerRestoreError(f"{name} 님의 데이터를 찾지 못했습니다")

    def preview(self, bid: int, name: str) -> dict:
        try:
            path = self.backups.file_of(bid)
        except BackupError as e:
            raise PlayerRestoreError(str(e))
        with zipfile.ZipFile(path) as z:
            uuid = self.uuid_of(name, z)
            m = self._members(z, uuid)
            old = parse_player(z.read(m["wave"]).decode("utf-8", "replace")) if m["wave"] else None
            vanilla = [{"path": n, "size": z.getinfo(n).file_size} for n in m["vanilla"]]
        now = next((p for p in self.wave.players(max_age=5) if p.get("uuid") == uuid), None)
        if not old and not vanilla:
            raise PlayerRestoreError(f"이 백업에는 {name} 님의 데이터가 없습니다")
        cur_vanilla = [n["path"] for n in vanilla if (self.root / n["path"]).exists()]
        return {"name": name, "uuid": uuid, "wave": bool(old), "vanilla": vanilla, "vanilla_current": cur_vanilla,
                "fields": [{"key": k, "backup": (old or {}).get(k), "now": (now or {}).get(k)} for k in SHOW if old or now],
                "titles": [len((old or {}).get("titles") or []), len((now or {}).get("titles") or [])]}

    # ---------------- 되돌리기 ----------------

    async def _online(self) -> set[str]:
        try:
            out = await self.rcon.command("list")
        except Exception:
            return set()
        return {n.strip().lower() for n in out.split(":", 1)[-1].replace("\n", ",").split(",") if n.strip()}

    async def restore(self, bid: int, name: str, wave: bool, vanilla: bool, kick: bool, by: str | None = None) -> dict:
        if not (wave or vanilla):
            raise PlayerRestoreError("되돌릴 것을 하나 이상 고르세요")
        if self.backups.lock.locked():
            raise PlayerRestoreError(f"백업이 진행 중입니다: {self.backups.busy}")
        path = self.backups.file_of(bid)
        notes: list[str] = []
        running = self.server.state in ("running", "starting") or await self.server.reachable()
        if running and self.rcon.configured:
            if name.lower() in await self._online():
                if not kick:
                    raise PlayerRestoreError(f"{name} 님이 접속 중입니다. '강퇴하고 되돌리기'를 고르세요")
                await self.rcon.command(f"kick {name} 관리자가 데이터를 복구하는 중입니다. 잠시 후 다시 접속하세요")
                for _ in range(8):
                    await asyncio.sleep(1)
                    if name.lower() not in await self._online():
                        break
                else:
                    raise PlayerRestoreError(f"{name} 님이 아직 접속 중입니다")
                await asyncio.sleep(2)   # 나가면서 저장하는 시간
        elif running:
            raise PlayerRestoreError("서버가 켜져 있는데 RCON 연결이 없어 접속 중인지 확인할 수 없습니다")
        with zipfile.ZipFile(path) as z:
            uuid = self.uuid_of(name, z)
            m = self._members(z, uuid)
            todo = ([m["wave"]] if wave and m["wave"] else []) + (m["vanilla"] if vanilla else [])
            if not todo:
                raise PlayerRestoreError("이 백업에는 고른 데이터가 없습니다")
            keep = self.cfg.path("data/player-restore") / f"{time.strftime('%Y%m%d-%H%M%S')}-{name}"
            written = []
            for member in todo:
                target = self.root / member
                if target.exists():
                    (keep / member).parent.mkdir(parents=True, exist_ok=True)
                    shutil.copy2(target, keep / member)
                target.parent.mkdir(parents=True, exist_ok=True)
                tmp = target.with_name(target.name + ".restore")
                tmp.write_bytes(z.read(member))
                tmp.replace(target)
                written.append(member)
        self.wave._scan_at = 0
        reloaded = False
        if running and wave and m["wave"]:
            out = await self.wave.cmd(f"wave reloadplayer {uuid}")
            reloaded = "다시 읽" in out
            if not reloaded:
                notes.append("WaveCore 가 낡은 데이터를 들고 있을 수 있습니다. WaveCore 를 새 버전으로 바꾸거나 서버를 재시작하세요")
        return {"ok": True, "uuid": uuid, "restored": written, "saved_current": str(keep) if keep.exists() else None, "reloaded": reloaded, "notes": notes}
