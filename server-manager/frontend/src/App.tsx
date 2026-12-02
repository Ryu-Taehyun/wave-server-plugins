import { AnimatePresence, LayoutGroup, motion } from "motion/react";
import { useCallback, useEffect, useState } from "react";
import { api, setUnauthorizedHandler, type Me } from "./lib/api";
import { useLive } from "./lib/live";
import { STATE_LABEL } from "./lib/format";
import { Wallpaper } from "./components/Wallpaper";
import { Island } from "./components/Island";
import { Glass } from "./components/Glass";
import { Segmented } from "./components/Controls";
import { I } from "./components/Icons";
import { Login } from "./pages/Login";
import { Overview } from "./pages/Overview";
import { Dashboard } from "./pages/Dashboard";
import { Console } from "./pages/Console";
import { Players } from "./pages/Players";
import { Tasks } from "./pages/Tasks";
import { Activity, Settings } from "./pages/Settings";
import { Backups } from "./pages/Backups";
import { Files } from "./pages/Files";
import { Operations } from "./pages/Operations";
import { Chat } from "./pages/Chat";
import { Sanctions } from "./pages/Sanctions";
import { Update } from "./pages/Update";
import { Economy } from "./pages/Economy";

type Page = "overview" | "server" | "ops" | "console" | "players" | "chat" | "sanctions" | "update" | "economy" | "backups" | "tasks" | "files" | "activity" | "settings" | "more";
const NAV: { id: Page; label: string; icon: (p: { size?: number }) => React.ReactNode; mobile: boolean; desc?: string }[] = [
  { id: "overview", label: "대시보드", icon: I.home, mobile: true },
  { id: "server", label: "서버", icon: I.cube, mobile: true },
  { id: "ops", label: "운영", icon: I.bolt, mobile: true },
  { id: "console", label: "콘솔", icon: I.terminal, mobile: true },
  { id: "players", label: "플레이어", icon: I.people, mobile: false, desc: "접속 중 · 최근 접속 · 강퇴 · 제재" },
  { id: "chat", label: "채팅", icon: I.chat, mobile: false, desc: "게임 채팅만 따로 · 관리자 답장 · 금지어 감지" },
  { id: "sanctions", label: "제재", icon: I.flag, mobile: false, desc: "신고 처리 · 경고 · 채팅 금지 · 차단" },
  { id: "economy", label: "경제", icon: I.coin, mobile: false, desc: "캐시 이상 변동 감시 · 서버 전체 캐시" },
  { id: "backups", label: "백업", icon: I.cube, mobile: false, desc: "월드 · 플러그인 백업과 복원" },
  { id: "tasks", label: "예약", icon: I.clock, mobile: false, desc: "정해진 시간에 재시작 · 공지 · 백업" },
  { id: "files", label: "파일", icon: I.list, mobile: false, desc: "설정 파일 편집 · 플러그인 교체" },
  { id: "update", label: "업데이트", icon: I.download, mobile: false, desc: "Purpur · Paper 새 빌드 설치와 되돌리기" },
  { id: "activity", label: "활동", icon: I.shield, mobile: false, desc: "누가 언제 무엇을 했는지" },
  { id: "settings", label: "설정", icon: I.gear, mobile: false, desc: "알림 · 내 기기 · 비밀번호 · 사용자" },
];
const MORE_TAB = { id: "more" as Page, label: "더보기", icon: I.list };

type Theme = "auto" | "dark" | "light";
function readTheme(): Theme {
  try { return (localStorage.getItem("mcm.theme") as Theme) || "auto"; } catch { return "auto"; }
}

export default function App() {
  const [me, setMe] = useState<Me | null | undefined>(undefined);
  const [page, setPage] = useState<Page>(() => (location.hash.slice(1) as Page) || "overview");
  const [theme, setThemeState] = useState<Theme>(readTheme);
  const live = useLive(!!me);

  useEffect(() => {
    setUnauthorizedHandler(() => setMe(null));
    api.me().then(setMe).catch(() => setMe(null));
  }, []);
  useEffect(() => { history.replaceState(null, "", `#${page}`); window.scrollTo({ top: 0 }); }, [page]);
  useEffect(() => {
    const system = window.matchMedia("(prefers-color-scheme: dark)");
    const apply = () => {
      const resolved = theme === "auto" ? (system.matches ? "dark" : "light") : theme;
      document.documentElement.dataset.theme = resolved;
      document.querySelector('meta[name="theme-color"]')?.setAttribute("content", resolved === "dark" ? "#101010" : "#ffffff");
    };
    apply();
    if (theme !== "auto") return;
    system.addEventListener("change", apply);
    return () => system.removeEventListener("change", apply);
  }, [theme]);

  const setTheme = (t: Theme) => {
    setThemeState(t);
    try { localStorage.setItem("mcm.theme", t); } catch { /* 저장 못 해도 괜찮음 */ }
  };
  const logout = useCallback(async () => {
    await api.logout().catch(() => {});
    setMe(null);
  }, []);

  if (me === undefined) return <Wallpaper />;
  if (!me) return (<><Wallpaper /><Login onLogin={setMe} /></>);

  const st = live.status?.state ?? "stopped";
  const content = (() => {
    switch (page) {
      case "overview": return <Dashboard status={live.status} admin={me.role === "admin"} tick={live.auditTick} onServer={() => setPage("server")} onActivity={() => setPage("activity")} />;
      case "server": return <Overview me={me} status={live.status} setStatus={live.setStatus} toast={live.pushToast} />;
      case "console": return <Console me={me} logs={live.logs} toast={live.pushToast} />;
      case "players": return <Players me={me} status={live.status} toast={live.pushToast} />;
      case "chat": return <Chat me={me} live={live.chat} online={!!live.status?.online} toast={live.pushToast} />;
      case "sanctions": return <Sanctions me={me} toast={live.pushToast} reportTick={live.reportTick} />;
      case "economy": return <Economy me={me} toast={live.pushToast} tick={live.auditTick} />;
      case "update": return <Update me={me} progress={live.update} toast={live.pushToast} />;
      case "tasks": return <Tasks me={me} toast={live.pushToast} />;
      case "ops": return <Operations me={me} status={live.status} toast={live.pushToast} />;
      case "backups": return <Backups me={me} progress={live.backup} tick={live.auditTick} toast={live.pushToast} />;
      case "files": return <Files me={me} toast={live.pushToast} />;
      case "activity": return <Activity tick={live.auditTick} />;
      case "settings": return <Settings me={me} onLogout={logout} toast={live.pushToast} theme={theme} setTheme={setTheme} />;
      case "more": return (
        <div>
          <motion.h1 className="page-title" initial={{ opacity: 0, y: 10 }} animate={{ opacity: 1, y: 0 }}>더보기</motion.h1>
          <p className="page-sub">{me.username} · {live.connected ? "실시간 연결됨" : "연결 중…"}</p>
          <Glass className="card" style={{ padding: "6px 16px" }}>
            <div className="list">
              {NAV.filter((n) => !n.mobile).map((n) => (
                <motion.button key={n.id} whileTap={{ scale: 0.98 }} className="list-item" onClick={() => setPage(n.id)}
                  style={{ border: 0, background: "transparent", width: "100%", textAlign: "left", borderTop: "1px solid color-mix(in srgb, var(--stroke) 55%, transparent)" }}>
                  <div className="dash-icon"><n.icon size={18} /></div>
                  <div className="grow"><div style={{ fontWeight: 600 }}>{n.label}</div><div className="faint" style={{ fontSize: 12.5 }}>{n.desc}</div></div>
                  <span className="faint">›</span>
                </motion.button>
              ))}
            </div>
          </Glass>
        </div>
      );
    }
  })();

  return (
    <>
      <Wallpaper />
      <Island toasts={live.toasts} connected={live.connected} />
      <div className="shell">
        <aside className="side">
          <div className="side-inner">
            <div className="k-brand">
              <span className="k-brand-mark"><I.cube size={21} /></span>
              <div>
                <div className="k-brand-name">서버 관리</div>
                <div className="row faint" style={{ gap: 6, fontSize: 12 }}><span className="dot" style={{ ["--c" as string]: STATE_LABEL[st].c }} />{STATE_LABEL[st].text}</div>
              </div>
            </div>
            <nav className="dash-sidebar-nav" aria-label="메뉴">
              {NAV.map((n) => {
                const active = page === n.id;
                return <button key={n.id} type="button" className="k-nav-item" data-active={active || undefined} aria-current={active ? "page" : undefined} onClick={() => setPage(n.id)}>
                  {active && <motion.span layoutId="side-active" className="k-nav-active" transition={{ type: "spring", stiffness: 420, damping: 38 }} />}
                  <n.icon size={19} />{n.label}
                </button>;
              })}
            </nav>
            <div className="k-profile">
              <div className="grow"><b>{me.username}</b><div className="faint" style={{ fontSize: 12 }}>{live.connected ? "실시간 연결됨" : "연결 중…"}</div></div>
              <button type="button" className="btn icon ghost" onClick={logout} aria-label="로그아웃"><I.logout size={18} /></button>
            </div>
          </div>
        </aside>

        <div className="k-workspace">
          <header className="k-topbar">
            <div className="k-topbar-label"><span className="mobile-only">서버 관리 <small className="faint">v{me.version}</small> · </span>{NAV.find((n) => n.id === page)?.label ?? "더보기"}</div>
            <div className="row dash-header-actions">
              <Segmented size="sm" value={theme} onChange={setTheme} options={[{ value: "auto", label: "자동" }, { value: "dark", label: "다크" }, { value: "light", label: "라이트" }]} />
              <button type="button" className="btn icon dash-profile-icon" aria-label="계정 설정 열기" onClick={() => setPage("settings")}>{me.username.slice(0, 1).toUpperCase()}</button>
            </div>
          </header>
          <main className="main">
          <AnimatePresence mode="wait">
            <motion.div key={page} initial={{ opacity: 0, y: 10 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0, y: -6 }} transition={{ duration: 0.22 }}>
              {content}
            </motion.div>
          </AnimatePresence>
          </main>
        </div>
      </div>

      <nav className="tabbar" aria-label="모바일 메뉴">
        <LayoutGroup id="tab">
          {[...NAV.filter((n) => n.mobile), MORE_TAB].map((n) => {
            const active = page === n.id || (n.id === "more" && NAV.some((x) => !x.mobile && x.id === page));
            return <button key={n.id} type="button" className="k-tab-item" data-active={active || undefined} aria-current={active ? "page" : undefined} onClick={() => setPage(n.id)}>
              {active && <motion.span layoutId="tab-active" className="k-nav-active" transition={{ type: "spring", stiffness: 420, damping: 38 }} />}
              <n.icon size={20} />{n.label}
            </button>;
          })}
        </LayoutGroup>
      </nav>
    </>
  );
}
