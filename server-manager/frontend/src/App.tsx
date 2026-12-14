import { AnimatePresence, LayoutGroup, motion } from "motion/react";
import { useCallback, useEffect, useState } from "react";
import { api, setUnauthorizedHandler, type Me } from "./lib/api";
import { useLive } from "./lib/live";
import { STATE_LABEL } from "./lib/format";
import { Wallpaper } from "./components/Wallpaper";
import { Island } from "./components/Island";
import { Glass } from "./components/Glass";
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
import logo from "./assets/logo.png";
import {
  Archive, CalendarClock, ChevronsUpDown, Coins, Download, Flag, FolderCog, LayoutDashboard, LogOut, Menu, MessagesSquare,
  Monitor, Moon, Server, Settings as SettingsIcon, ShieldCheck, SquareTerminal, Sun, Users, Zap, type LucideIcon,
} from "lucide-react";
import {
  Sidebar, SidebarContent, SidebarFooter, SidebarGroup, SidebarGroupLabel, SidebarHeader, SidebarInset, SidebarMenu,
  SidebarMenuBadge, SidebarMenuButton, SidebarMenuItem, SidebarProvider, SidebarRail, SidebarTrigger,
} from "@/components/ui/sidebar";
import {
  DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuLabel, DropdownMenuRadioGroup, DropdownMenuRadioItem,
  DropdownMenuSeparator, DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { Separator } from "@/components/ui/separator";
import { useIsMobile } from "@/hooks/use-mobile";

type Page = "overview" | "server" | "ops" | "console" | "players" | "chat" | "sanctions" | "update" | "economy" | "backups" | "tasks" | "files" | "activity" | "settings" | "more";
type Nav = { id: Page; label: string; icon: LucideIcon; mobile?: boolean; desc?: string; admin?: boolean };
/** 관리자가 하려는 일 순서: 상태 보기 → 사람 → 게임 운영 → 서버 관리 → 시스템 */
const GROUPS: { label: string; items: Nav[] }[] = [
  { label: "모니터링", items: [
    { id: "overview", label: "대시보드", icon: LayoutDashboard, mobile: true },
    { id: "server", label: "서버", icon: Server, mobile: true },
    { id: "console", label: "콘솔", icon: SquareTerminal, mobile: true },
  ] },
  { label: "플레이어", items: [
    { id: "players", label: "플레이어", icon: Users, desc: "접속 중 · 최근 접속 · 강퇴 · 제재" },
    { id: "chat", label: "채팅", icon: MessagesSquare, desc: "게임 채팅만 따로 · 관리자 답장 · 금지어 감지" },
    { id: "sanctions", label: "제재", icon: Flag, desc: "신고 처리 · 경고 · 채팅 금지 · 차단" },
  ] },
  { label: "운영 · WaveCore", items: [
    { id: "ops", label: "운영", icon: Zap, mobile: true },
    { id: "economy", label: "경제", icon: Coins, desc: "캐시 이상 변동 감시 · 서버 전체 캐시" },
  ] },
  { label: "관리", items: [
    { id: "backups", label: "백업", icon: Archive, desc: "월드 · 플러그인 백업과 복원" },
    { id: "tasks", label: "예약", icon: CalendarClock, desc: "정해진 시간에 재시작 · 공지 · 백업" },
    { id: "files", label: "파일", icon: FolderCog, desc: "설정 파일 편집 · 플러그인 교체", admin: true },
    { id: "update", label: "업데이트", icon: Download, desc: "Purpur · Paper 새 빌드 설치와 되돌리기" },
  ] },
  { label: "시스템", items: [
    { id: "activity", label: "활동 기록", icon: ShieldCheck, desc: "누가 언제 무엇을 했는지" },
    { id: "settings", label: "설정", icon: SettingsIcon, desc: "알림 · 내 기기 · 비밀번호 · 사용자" },
  ] },
];
const NAV = GROUPS.flatMap((g) => g.items);
const MOBILE_TABS: Page[] = ["overview", "server", "ops", "console"];
const MORE_TAB: Nav = { id: "more", label: "더보기", icon: Menu };
const ROLE_LABEL: Record<string, string> = { admin: "관리자", operator: "운영자", viewer: "보기 전용" };

type Theme = "auto" | "dark" | "light";
function readTheme(): Theme {
  try { return (localStorage.getItem("mcm.theme") as Theme) || "auto"; } catch { return "auto"; }
}

export default function App() {
  const [me, setMe] = useState<Me | null | undefined>(undefined);
  const [page, setPage] = useState<Page>(() => (location.hash.slice(1) as Page) || "overview");
  const [theme, setThemeState] = useState<Theme>(readTheme);
  const live = useLive(!!me);
  const mobile = useIsMobile();
  const [openReports, setOpenReports] = useState(0);
  const [newBuild, setNewBuild] = useState(false);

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
      document.querySelector('meta[name="theme-color"]')?.setAttribute("content", resolved === "dark" ? "#050913" : "#ffffff");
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
  // 사이드바 배지: 처리 안 한 신고 수 · 새 서버 빌드 (보기 전용도 읽을 수 있는 API, 실패하면 배지만 안 보임)
  useEffect(() => {
    if (!me) return;
    api.reports("open").then((r) => setOpenReports(r.length)).catch(() => {});
  }, [me, live.reportTick]);
  useEffect(() => {
    if (!me) return;
    api.update().then((u) => setNewBuild(!!u.last_check?.available)).catch(() => {});
  }, [me, live.update?.done]);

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
              {NAV.filter((n) => !n.mobile && (!n.admin || me.role === "admin")).map((n) => (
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

  const current = NAV.find((n) => n.id === page);
  const group = GROUPS.find((g) => g.items.some((n) => n.id === page))?.label;
  const badge = (id: Page) => id === "sanctions" && openReports > 0 ? String(openReports) : id === "update" && newBuild ? "N" : null;

  return (
    <SidebarProvider>
      <Wallpaper />
      <Island toasts={live.toasts} connected={live.connected} />
      {!mobile && (
        <Sidebar variant="inset" collapsible="icon">
          <SidebarHeader>
            <SidebarMenu>
              <SidebarMenuItem>
                <SidebarMenuButton size="lg" tooltip="서버" onClick={() => setPage("server")}>
                  <img src={logo} alt="" className="size-8 shrink-0 rounded-lg ring-1 ring-sidebar-border" />
                  <div className="grid min-w-0 flex-1 text-left leading-tight">
                    <span className="truncate font-semibold text-sidebar-accent-foreground">Wave Online</span>
                    <span className="flex items-center gap-1.5 truncate text-xs text-muted-foreground">
                      <span className="dot" style={{ ["--c" as string]: STATE_LABEL[st].c }} />
                      {STATE_LABEL[st].text}{live.status?.online ? ` · ${live.status.players_online}명` : ""}{live.status?.tps != null ? ` · TPS ${live.status.tps.toFixed(1)}` : ""}
                    </span>
                  </div>
                </SidebarMenuButton>
              </SidebarMenuItem>
            </SidebarMenu>
          </SidebarHeader>
          <SidebarContent>
            <LayoutGroup id="side">
              {GROUPS.map((g) => (
                <SidebarGroup key={g.label} className="py-1">
                  <SidebarGroupLabel className="group-data-[collapsible=icon]:pointer-events-none">{g.label}</SidebarGroupLabel>
                  <SidebarMenu>
                    {g.items.filter((n) => !n.admin || me.role === "admin").map((n) => {
                      const active = page === n.id;
                      const b = badge(n.id);
                      return (
                        <SidebarMenuItem key={n.id}>
                          <SidebarMenuButton isActive={active} tooltip={n.label} onClick={() => setPage(n.id)}
                            className="relative isolate data-[active=true]:bg-transparent data-[active=true]:font-semibold">
                            {active && <motion.span layoutId="side-active" className="absolute inset-0 -z-10 rounded-md bg-sidebar-accent ring-1 ring-sidebar-border"
                              transition={{ type: "spring", stiffness: 420, damping: 38 }} />}
                            <n.icon className={active ? "text-primary" : undefined} />
                            <span>{n.label}</span>
                          </SidebarMenuButton>
                          {b && <SidebarMenuBadge className="rounded-full bg-primary px-1.5 text-[11px] font-bold text-primary-foreground peer-hover/menu-button:text-primary-foreground peer-data-[active=true]/menu-button:text-primary-foreground">{b}</SidebarMenuBadge>}
                        </SidebarMenuItem>
                      );
                    })}
                  </SidebarMenu>
                </SidebarGroup>
              ))}
            </LayoutGroup>
          </SidebarContent>
          <SidebarFooter>
            <SidebarMenu>
              <SidebarMenuItem>
                <DropdownMenu>
                  <DropdownMenuTrigger asChild>
                    <SidebarMenuButton size="lg" tooltip={me.username} className="data-[state=open]:bg-sidebar-accent">
                      <span className="grid size-8 shrink-0 place-items-center rounded-lg bg-sidebar-accent font-semibold text-sidebar-accent-foreground">{me.username.slice(0, 1).toUpperCase()}</span>
                      <div className="grid min-w-0 flex-1 text-left leading-tight">
                        <span className="truncate font-semibold text-sidebar-accent-foreground">{me.username}</span>
                        <span className="truncate text-xs text-muted-foreground">{ROLE_LABEL[me.role] ?? me.role} · {live.connected ? "실시간 연결됨" : "연결 중…"}</span>
                      </div>
                      <ChevronsUpDown className="ml-auto" />
                    </SidebarMenuButton>
                  </DropdownMenuTrigger>
                  <DropdownMenuContent side="right" align="end" sideOffset={8} className="w-56">
                    <DropdownMenuLabel className="text-xs font-normal text-muted-foreground">테마</DropdownMenuLabel>
                    <DropdownMenuRadioGroup value={theme} onValueChange={(v) => setTheme(v as Theme)}>
                      <DropdownMenuRadioItem value="auto"><Monitor />자동</DropdownMenuRadioItem>
                      <DropdownMenuRadioItem value="light"><Sun />라이트</DropdownMenuRadioItem>
                      <DropdownMenuRadioItem value="dark"><Moon />다크</DropdownMenuRadioItem>
                    </DropdownMenuRadioGroup>
                    <DropdownMenuSeparator />
                    <DropdownMenuItem onSelect={() => setPage("settings")}><SettingsIcon />설정 · 내 기기</DropdownMenuItem>
                    <DropdownMenuItem variant="destructive" onSelect={logout}><LogOut />로그아웃</DropdownMenuItem>
                  </DropdownMenuContent>
                </DropdownMenu>
              </SidebarMenuItem>
            </SidebarMenu>
          </SidebarFooter>
          <SidebarRail />
        </Sidebar>
      )}

      <SidebarInset className="min-w-0 bg-transparent md:peer-data-[variant=inset]:bg-background md:peer-data-[variant=inset]:shadow-[0_0_0_1px_var(--stroke)]">
        <header className="k-topbar">
          <div className="k-topbar-label flex min-w-0 items-center gap-2">
            {mobile
              ? <><img src={logo} alt="" className="size-6 rounded-md" /><span>Wave Online · {current?.label ?? "더보기"}</span></>
              : <><SidebarTrigger className="-ml-1" /><Separator orientation="vertical" className="mx-1 data-[orientation=vertical]:h-4" />
                  {group && <><span className="font-normal text-muted-foreground">{group}</span><span className="text-muted-foreground">›</span></>}<span>{current?.label ?? "더보기"}</span></>}
          </div>
        </header>
        <main className="main w-full">
          <AnimatePresence mode="wait">
            <motion.div key={page} initial={{ opacity: 0, y: 10 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0, y: -6 }} transition={{ duration: 0.22 }}>
              {content}
            </motion.div>
          </AnimatePresence>
        </main>
      </SidebarInset>

      {mobile && (
        <nav className="tabbar" aria-label="모바일 메뉴">
          <LayoutGroup id="tab">
            {[...MOBILE_TABS.map((id) => NAV.find((n) => n.id === id)!), MORE_TAB].map((n) => {
              const active = page === n.id || (n.id === "more" && !MOBILE_TABS.includes(page));
              return <button key={n.id} type="button" className="k-tab-item" data-active={active || undefined} aria-current={active ? "page" : undefined} onClick={() => setPage(n.id)}>
                {active && <motion.span layoutId="tab-active" className="k-nav-active" transition={{ type: "spring", stiffness: 420, damping: 38 }} />}
                <n.icon size={20} />{n.label}
              </button>;
            })}
          </LayoutGroup>
        </nav>
      )}
    </SidebarProvider>
  );
}
