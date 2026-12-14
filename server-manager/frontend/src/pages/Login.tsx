import { motion, useAnimationControls } from "motion/react";
import { useState } from "react";
import { api, type Me } from "../lib/api";
import { Glass } from "../components/Glass";
import { Button } from "../components/Controls";
import logo from "../assets/logo.png";

export function Login({ onLogin }: { onLogin: (me: Me) => void }) {
  const [u, setU] = useState("");
  const [p, setP] = useState("");
  const [err, setErr] = useState("");
  const [busy, setBusy] = useState(false);
  const shake = useAnimationControls();

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    setBusy(true);
    setErr("");
    try {
      onLogin(await api.login(u, p));
    } catch (ex) {
      setErr((ex as Error).message);
      shake.start({ x: [0, -12, 10, -8, 6, -3, 0], transition: { duration: 0.45 } });
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="k-auth-frame">
      <motion.div animate={shake} className="k-auth-panel">
        <Glass className="card" strong initial={{ opacity: 0, y: 24, scale: 0.97 }} animate={{ opacity: 1, y: 0, scale: 1 }} transition={{ type: "spring", stiffness: 220, damping: 26 }}
          style={{ padding: "34px 28px 28px" }}>
          <img src={logo} alt="" className="k-auth-icon" style={{ display: "block", border: "1px solid var(--stroke)" }} />
          <h1 className="page-title" style={{ fontSize: 28 }}>Wave Online</h1>
          <div className="page-sub">서버 관리 대시보드에 로그인하세요</div>
          <form onSubmit={submit} style={{ display: "grid", gap: 12 }}>
            <input className="field" aria-label="아이디" placeholder="아이디" autoComplete="username" autoCapitalize="none" value={u} onChange={(e) => setU(e.target.value)} required />
            <input className="field" aria-label="비밀번호" placeholder="비밀번호" type="password" autoComplete="current-password" value={p} onChange={(e) => setP(e.target.value)} required />
            <motion.div initial={false} animate={{ height: err ? "auto" : 0, opacity: err ? 1 : 0 }} style={{ overflow: "hidden", color: "var(--red)", fontSize: 13.5, textAlign: "center" }}>
              {err}
            </motion.div>
            <Button tint="var(--accent)" type="submit" disabled={busy || !u || !p} style={{ height: 50, marginTop: 6, fontSize: 16 }}>
              {busy ? "확인 중…" : "로그인"}
            </Button>
          </form>
        </Glass>
        <p className="faint" style={{ textAlign: "center", fontSize: 12.5, marginTop: 16 }}>로그인한 기기는 설정 → 내 기기에서 관리할 수 있습니다</p>
      </motion.div>
    </div>
  );
}
