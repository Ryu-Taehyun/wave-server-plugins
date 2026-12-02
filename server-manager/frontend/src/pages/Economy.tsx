import { motion } from "motion/react";
import { useEffect, useState } from "react";
import { api, type EconomyOverview, type EconomySettings, type Me } from "../lib/api";
import { ago, won } from "../lib/format";
import { Glass, fadeUp } from "../components/Glass";
import { AreaChart } from "../components/Chart";
import { Button, Toggle } from "../components/Controls";

const KIND = {
  gain: { t: "급증", c: "var(--orange)" },
  loss: { t: "급감", c: "var(--red)" },
  paid: { t: "유료 캐시", c: "var(--red)" },
  total: { t: "서버 전체", c: "var(--orange)" },
} as const;

const FIELDS: { k: keyof Omit<EconomySettings, "enabled">; label: string; hint: string; unit: string }[] = [
  { k: "gain", label: "늘어남 기준", hint: "한 사람이 기간 안에 이만큼 이상 늘면 알림", unit: "원" },
  { k: "loss", label: "줄어듦 기준", hint: "기간 안에 이만큼 이상 줄면 알림 (도박 · 해킹 · 버그)", unit: "원" },
  { k: "window_min", label: "기간", hint: "변동을 합쳐서 보는 시간", unit: "분" },
  { k: "paid", label: "유료 캐시 늘어남", hint: "관리자 지급 · 결제 말고는 늘 일이 없어서 작게", unit: "원" },
  { k: "total_pct", label: "서버 전체 증가율", hint: "기간 안에 서버 전체 캐시가 이만큼 늘면 알림", unit: "%" },
];

export function Economy({ me, toast, tick }: { me: Me; toast: (ok: boolean, t: string) => void; tick: number }) {
  const [d, setD] = useState<EconomyOverview | null>(null);
  const [form, setForm] = useState<Record<string, string>>({});
  const admin = me.role === "admin";

  const load = () => api.economy().then((x) => {
    setD(x);
    setForm(Object.fromEntries(FIELDS.map((f) => [f.k, String(x.settings[f.k])])));
  }).catch(() => {});
  useEffect(() => { load(); const t = setInterval(load, 30000); return () => clearInterval(t); }, [tick]);

  const save = async (patch: Partial<EconomySettings>) => {
    try { await api.saveEconomy(patch); toast(true, "저장했습니다"); load(); } catch (e) { toast(false, (e as Error).message); }
  };
  const last = d?.totals.at(-1);
  const first = d?.totals[0];

  return (
    <div>
      <motion.h1 className="page-title" {...fadeUp}>경제</motion.h1>
      <motion.p className="page-sub" {...fadeUp}>캐시가 갑자기 늘거나 줄면 알려 줍니다 · 복사 버그 · 해킹 · 도박 어뷰징 확인</motion.p>

      <div className="grid cols-3" style={{ marginBottom: 16 }}>
        {[
          { l: "서버 전체 캐시", v: won(last?.money), s: first && last ? `24시간 전보다 ${last.money - first.money >= 0 ? "+" : ""}${won(last.money - first.money)}` : "기록 쌓는 중" },
          { l: "유료 캐시 합계", v: won(last?.paid), s: `${won(last?.players)}명 기준` },
          { l: "최근 이상 변동", v: String(d?.events.filter((e) => e.ts > Date.now() / 1000 - 86400).length ?? "—"), s: "24시간 안" },
        ].map((x) => (
          <Glass key={x.l} className="card" {...fadeUp}>
            <div className="muted" style={{ fontSize: 13.5, fontWeight: 600 }}>{x.l}</div>
            <div className="tnum" style={{ fontSize: 26, fontWeight: 700, margin: "6px 0 2px" }}>{x.v}</div>
            <div className="faint" style={{ fontSize: 12.5 }}>{x.s}</div>
          </Glass>
        ))}
      </div>

      <Glass className="card" {...fadeUp} style={{ marginBottom: 16 }}>
        <div className="card-h"><div className="card-t">서버 전체 캐시 (24시간)</div><span className="faint" style={{ fontSize: 13 }}>5분마다 기록</span></div>
        <AreaChart data={(d?.totals ?? []).map((p) => ({ t: p.ts, v: p.money }))} color="var(--accent)" label="캐시" format={won} />
      </Glass>

      <div className="grid cols-2">
        <Glass className="card" {...fadeUp}>
          <div className="card-t" style={{ marginBottom: 6 }}>이상 변동 기록</div>
          <div className="faint" style={{ fontSize: 12.5, marginBottom: 8 }}>WaveCore 가 파일에 저장한 시점 기준이라 (접속 종료 · 자동 저장) 몇 분 늦게 보일 수 있습니다.</div>
          <div className="list">
            {d?.events.map((e) => (
              <div key={e.id} className="list-item" style={{ alignItems: "flex-start" }}>
                <span className="pill" style={{ ["--c" as string]: KIND[e.kind].c, flex: "none", minWidth: 62, justifyContent: "center" }}>{KIND[e.kind].t}</span>
                <div className="grow" style={{ minWidth: 0 }}>
                  <b>{e.name}</b> <span className="tnum" style={{ color: e.delta >= 0 ? "var(--green)" : "var(--red)", fontWeight: 650 }}>{e.delta >= 0 ? "+" : ""}{won(e.delta)}</span>
                  <div className="faint" style={{ fontSize: 12.5, overflowWrap: "anywhere" }}>{e.note} · {ago(e.ts)}</div>
                </div>
              </div>
            ))}
            {d && !d.events.length && <div className="empty">이상 변동이 없습니다 👍</div>}
          </div>
        </Glass>

        <Glass className="card" {...fadeUp}>
          <div className="card-h"><div className="card-t">감시 기준</div>
            <Toggle on={!!d?.settings.enabled} disabled={!admin} onChange={(v) => save({ enabled: v })} /></div>
          <div style={{ display: "grid", gap: 12 }}>
            {FIELDS.map((f) => (
              <div key={f.k}>
                <div className="row"><span className="grow" style={{ fontWeight: 600 }}>{f.label}</span>
                  <input className="field tnum" style={{ width: 130, height: 36, textAlign: "right" }} inputMode="numeric" disabled={!admin}
                    value={form[f.k] ?? ""} onChange={(e) => setForm({ ...form, [f.k]: e.target.value.replace(/\D/g, "") })} />
                  <span className="muted" style={{ width: 22 }}>{f.unit}</span></div>
                <div className="faint" style={{ fontSize: 12.5 }}>{f.hint}</div>
              </div>
            ))}
            <Button tint="var(--accent)" disabled={!admin} onClick={() => save(Object.fromEntries(FIELDS.map((f) => [f.k, Number(form[f.k] || 0)])))}>
              {admin ? "기준 저장" : "관리자만 바꿀 수 있습니다"}
            </Button>
          </div>
        </Glass>
      </div>
    </div>
  );
}
