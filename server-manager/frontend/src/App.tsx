import { AnimatePresence, LayoutGroup, motion } from "motion/react";
import { useCallback, useEffect, useRef, useState } from "react";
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
  Archive, CalendarClock, ChevronDown, ChevronRight, ChevronsUpDown, Coins, Download, Ellipsis, Flag, FolderCog, LayoutDashboard,
  LogOut, Menu, MessagesSquare, Monitor, Moon, Search, Server, Settings as SettingsIcon, ShieldCheck, SquareTerminal, Star, StarOff,
  Sun, Users, Zap, type LucideIcon,
} from "lucide-react";
import {
  Sidebar, SidebarContent, SidebarFooter, SidebarGroup, SidebarGroupContent, SidebarGroupLabel, SidebarHeader, SidebarInput,
  SidebarInset, SidebarMenu, SidebarMenuAction, SidebarMenuBadge, SidebarMenuButton, SidebarMenuItem, SidebarMenuSub,
  SidebarMenuSubButton, SidebarMenuSubItem, SidebarProvider, SidebarRail, SidebarTrigger,
} from "@/components/ui/sidebar";
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from "@/components/ui/collapsible";
import {
  DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuLabel, DropdownMenuRadioGroup, DropdownMenuRadioItem,
  DropdownMenuSeparator, DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { Separator } from "@/components/ui/separator";
import { useIsMobile } from "@/hooks/use-mobile";

type Page = "overview" | "server" | "ops" | "console" | "players" | "chat" | "sanctions" | "update" | "economy" | "backups" | "tasks" | "files" | "activity" | "settings" | "more";
type Nav = { id: Page; label: string; icon: LucideIcon; emoji?: string; mobile?: boolean; desc?: string; admin?: boolean };
/** 관리자가 하려는 일 순서: 상태 보기 → 사람 → 게임 운영 → 서버 관리 → 시스템 */
const GROUPS: { label: string; items: Nav[] }[] = [
  { label: "모니터링", items: [
    { id: "overview", label: "대시보드", emoji: "📊", icon: LayoutDashboard, mobile: true },
    { id: "server", label: "서버", emoji: "🖥️", icon: Server, mobile: true },
    { id: "console", label: "콘솔", emoji: "⌨️", icon: SquareTerminal, mobile: true },
  ] },
  { label: "플레이어", items: [
    { id: "players", label: "플레이어", emoji: "👥", icon: Users, desc: "접속 중 · 최근 접속 · 강퇴 · 제재" },
    { id: "chat", label: "채팅", emoji: "💬", icon: MessagesSquare, desc: "게임 채팅만 따로 · 관리자 답장 · 금지어 감지" },
    { id: "sanctions", label: "제재", emoji: "🚩", icon: Flag, desc: "신고 처리 · 경고 · 채팅 금지 · 차단" },
  ] },
  { label: "운영 · WaveCore", items: [
    { id: "ops", label: "운영", emoji: "⚡", icon: Zap, mobile: true },
    { id: "economy", label: "경제", emoji: "💰", icon: Coins, desc: "캐시 이상 변동 감시 · 서버 전체 캐시" },
  ] },
  { label: "관리", items: [
    { id: "backups", label: "백업", emoji: "💾", icon: Archive, desc: "월드 · 플러그인 백업과 복원" },
    { id: "tasks", label: "예약", emoji: "⏰", icon: CalendarClock, desc: "정해진 시간에 재시작 · 공지 · 백업" },
    { id: "files", label: "파일", emoji: "📁", icon: FolderCog, desc: "설정 파일 편집 · 플러그인 교체", admin: true },
    { id: "update", label: "업데이트", emoji: "⬇️", icon: Download, desc: "Purpur · Paper 새 빌드 설치와 되돌리기" },
  ] },
  { label: "시스템", items: [
    { id: "activity", label: "활동 기록", emoji: "🛡️", icon: ShieldCheck, desc: "누가 언제 무엇을 했는지" },
    { id: "settings", label: "설정", emoji: "⚙️", icon: SettingsIcon, desc: "알림 · 내 기기 · 비밀번호 · 사용자" },
  ] },
];
const NAV = GROUPS.flatMap((g) => g.items);
/** sidebar-10 배치: 위 바로가기 · 즐겨찾기 · 접는 메뉴 묶음 · 아래 보조 메뉴 */
const TOP: Page[] = ["overview", "server", "console", "sanctions"];
const FOLDERS: { label: string; emoji: string; ids: Page[] }[] = [
  { label: "플레이어", emoji: "👥", ids: ["players", "chat", "sanctions"] },
  { label: "운영 · WaveCore", emoji: "🌊", ids: ["ops", "economy"] },
  { label: "관리", emoji: "🗂️", ids: ["backups", "tasks", "files", "update"] },
];
const BOTTOM: Page[] = ["activity", "settings"];
const nav = (id: Page) => NAV.find((n) => n.id === id)!;
function readFavs(): Page[] {
  try { const v = JSON.parse(localStorage.getItem("mcm.favs") ?? "null"); return Array.isArray(v) ? v.filter((id) => NAV.some((n) => n.id === id)) : ["chat", "economy", "tasks"]; }
  catch { return ["chat", "economy", "tasks"]; }
}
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
  const [favs, setFavs] = useState<Page[]>(readFavs);
  const [query, setQuery] = useState("");
  const [folders, setFolders] = useState<Record<string, boolean>>({});
  const searchRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    setUnauthorizedHandler(() => setMe(null));
    api.me().then(setMe).catch(() => setMe(null));
  }, []);
  useEffect(() => {
    history.replaceState(null, "", `#${page}`); window.scrollTo({ top: 0 });
    const f = FOLDERS.find((f) => f.ids.includes(page)); // 지금 페이지가 든 묶음은 펼쳐 둠
    if (f) setFolders((o) => (o[f.label] ? o : { ...o, [f.label]: true }));
  }, [page]);
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => { if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "k") { e.preventDefault(); searchRef.current?.focus(); } };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, []);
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
  // 사이드바 배지: 처리 안 한 신고 수 · 새 서버 빌드 (보기 전용도 읽을 수 있는 API, 실패하면 배지만 안 보임)
  useEffect(() => {
    if (!me) return;
    api.reports("open").then((r) => setOpenReports(r.length)).catch(() => {});
  }, [me, live.reportTick]);
  useEffect(() => {
    if (!me) return;
    api.update().then((u) => setNewBuild(!!u.last_check?.available)).catch(() => {});
  }, [me, live.update?.done]);

  const toggleFav = (id: Page) => setFavs((f) => {
    const next = f.includes(id) ? f.filter((x) => x !== id) : [...f, id];
    try { localStorage.setItem("mcm.favs", JSON.stringify(next)); } catch { /* 저장 못 해도 이번 화면에서는 유지 */ }
    return next;
  });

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
  const visible = (ids: Page[]) => ids.map(nav).filter((n) => !n.admin || me.role === "admin");
  const q = query.trim().toLowerCase();
  const hits = q ? NAV.filter((n) => (!n.admin || me.role === "admin") && (n.label + " " + (n.desc ?? "")).toLowerCase().includes(q)) : [];
  const badge = (id: Page) => id === "sanctions" && openReports > 0 ? String(openReports) : id === "update" && newBuild ? "N" : null;

  return (
    <SidebarProvider>
      <Wallpaper />
      <Island toasts={live.toasts} connected={live.connected} />
      {!mobile && (
        <Sidebar className="border-r-0">
          <SidebarHeader>
            <SidebarMenu>
              <SidebarMenuItem>
                <DropdownMenu>
                  <DropdownMenuTrigger asChild>
                    <SidebarMenuButton className="w-fit px-1.5">
                      <img src={logo} alt="" className="size-5 shrink-0 rounded-md" />
                      <span className="truncate font-semibold">Wave Online</span>
                      <ChevronDown className="opacity-50" />
                    </SidebarMenuButton>
                  </DropdownMenuTrigger>
                  <DropdownMenuContent align="start" className="w-64">
                    <DropdownMenuLabel className="flex items-center gap-2 font-normal">
                      <span className="dot" style={{ ["--c" as string]: STATE_LABEL[st].c }} />
                      {STATE_LABEL[st].text}{live.status?.online ? ` · ${live.status.players_online}명` : ""}{live.status?.tps != null ? ` · TPS ${live.status.tps.toFixed(1)}` : ""}
                    </DropdownMenuLabel>
                    <DropdownMenuSeparator />
                    <DropdownMenuItem onSelect={() => setPage("server")}><Server />서버 켜기 · 끄기 · 재시작</DropdownMenuItem>
                    <DropdownMenuItem onSelect={() => setPage("update")}><Download />서버 버전</DropdownMenuItem>
                  </DropdownMenuContent>
                </DropdownMenu>
              </SidebarMenuItem>
            </SidebarMenu>
            <div className="relative">
              <Search className="pointer-events-none absolute top-1/2 left-2 size-4 -translate-y-1/2 opacity-50" />
              <SidebarInput ref={searchRef} value={query} onChange={(e) => setQuery(e.target.value)} placeholder="메뉴 검색" aria-label="메뉴 검색"
                className="pl-8" onKeyDown={(e) => {
                  if (e.key === "Escape") setQuery("");
                  if (e.key === "Enter" && hits[0]) { setPage(hits[0].id); setQuery(""); }
                }} />
              {!query && <kbd className="pointer-events-none absolute top-1/2 right-2 -translate-y-1/2 rounded border px-1 text-[10px] text-muted-foreground">Ctrl K</kbd>}
            </div>
            {!query && (
              <SidebarMenu>
                {TOP.map((id) => {
                  const n = nav(id), b = badge(id);
                  return (
                    <SidebarMenuItem key={id}>
                      <SidebarMenuButton isActive={page === id} onClick={() => setPage(id)}><n.icon /><span>{id === "sanctions" ? "신고함" : n.label}</span></SidebarMenuButton>
                      {b && <SidebarMenuBadge>{b}</SidebarMenuBadge>}
                    </SidebarMenuItem>
                  );
                })}
              </SidebarMenu>
            )}
          </SidebarHeader>
          <SidebarContent>
            {query ? (
              <SidebarGroup>
                <SidebarGroupLabel>검색 결과</SidebarGroupLabel>
                <SidebarMenu>
                  {hits.map((n) => (
                    <SidebarMenuItem key={n.id}>
                      <SidebarMenuButton onClick={() => { setPage(n.id); setQuery(""); }} className="h-auto py-1.5">
                        <span className="w-4 text-center">{n.emoji}</span>
                        <span className="grid min-w-0"><span className="truncate">{n.label}</span>{n.desc && <span className="truncate text-xs text-muted-foreground">{n.desc}</span>}</span>
                      </SidebarMenuButton>
                    </SidebarMenuItem>
                  ))}
                  {!hits.length && <div className="px-2 py-1 text-xs text-muted-foreground">찾는 메뉴가 없습니다</div>}
                </SidebarMenu>
              </SidebarGroup>
            ) : (<>
              <SidebarGroup>
                <SidebarGroupLabel>즐겨찾기</SidebarGroupLabel>
                <SidebarMenu>
                  {visible(favs).map((n) => (
                    <SidebarMenuItem key={n.id}>
                      <SidebarMenuButton isActive={page === n.id} onClick={() => setPage(n.id)} title={n.desc}>
                        <span className="w-4 text-center">{n.emoji}</span><span>{n.label}</span>
                      </SidebarMenuButton>
                      <DropdownMenu>
                        <DropdownMenuTrigger asChild>
                          <SidebarMenuAction showOnHover><Ellipsis /><span className="sr-only">더보기</span></SidebarMenuAction>
                        </DropdownMenuTrigger>
                        <DropdownMenuContent side="right" align="start" className="w-48">
                          <DropdownMenuItem onSelect={() => toggleFav(n.id)}><StarOff className="text-muted-foreground" />즐겨찾기에서 빼기</DropdownMenuItem>
                        </DropdownMenuContent>
                      </DropdownMenu>
                    </SidebarMenuItem>
                  ))}
                  {!favs.length && <div className="px-2 py-1 text-xs text-muted-foreground">위쪽 ☆ 로 페이지를 추가하세요</div>}
                </SidebarMenu>
              </SidebarGroup>
              <SidebarGroup>
                <SidebarGroupLabel>메뉴</SidebarGroupLabel>
                <SidebarGroupContent>
                  <SidebarMenu>
                    {FOLDERS.map((f) => {
                      const items = visible(f.ids);
                      const open = !!folders[f.label];
                      const b = items.map((n) => badge(n.id)).find(Boolean);
                      return (
                        <Collapsible key={f.label} open={open} onOpenChange={(v) => setFolders((o) => ({ ...o, [f.label]: v }))}>
                          <SidebarMenuItem>
                            <CollapsibleTrigger asChild>
                              <SidebarMenuButton className="group/fold">
                                <span className="w-4 text-center group-hover/fold:hidden">{f.emoji}</span>
                                <ChevronRight className={`hidden transition-transform group-hover/fold:block ${open ? "rotate-90" : ""}`} />
                                <span>{f.label}</span>
                              </SidebarMenuButton>
                            </CollapsibleTrigger>
                            {!open && b && <SidebarMenuBadge>{b}</SidebarMenuBadge>}
                            <CollapsibleContent>
                              <SidebarMenuSub>
                                {items.map((n) => (
                                  <SidebarMenuSubItem key={n.id}>
                                    <SidebarMenuSubButton asChild isActive={page === n.id}>
                                      <button type="button" onClick={() => setPage(n.id)} title={n.desc} className="w-full">
                                        <span>{n.emoji}</span><span>{n.label}</span>
                                        {badge(n.id) && <span className="ml-auto text-xs font-semibold text-muted-foreground tabular-nums">{badge(n.id)}</span>}
                                      </button>
                                    </SidebarMenuSubButton>
                                  </SidebarMenuSubItem>
                                ))}
                              </SidebarMenuSub>
                            </CollapsibleContent>
                          </SidebarMenuItem>
                        </Collapsible>
                      );
                    })}
                  </SidebarMenu>
                </SidebarGroupContent>
              </SidebarGroup>
              <SidebarGroup className="mt-auto">
                <SidebarGroupContent>
                  <SidebarMenu>
                    {visible(BOTTOM).map((n) => (
                      <SidebarMenuItem key={n.id}>
                        <SidebarMenuButton size="sm" isActive={page === n.id} onClick={() => setPage(n.id)}><n.icon /><span>{n.label}</span></SidebarMenuButton>
                      </SidebarMenuItem>
                    ))}
                  </SidebarMenu>
                </SidebarGroupContent>
              </SidebarGroup>
            </>)}
          </SidebarContent>
          <SidebarFooter>
            <SidebarMenu>
              <SidebarMenuItem>
                <DropdownMenu>
                  <DropdownMenuTrigger asChild>
                    <SidebarMenuButton size="lg" className="data-[state=open]:bg-sidebar-accent">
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

      <SidebarInset className="min-w-0 bg-transparent">
        <header className="k-topbar">
          <div className="k-topbar-label flex min-w-0 items-center gap-2">
            {mobile
              ? <><img src={logo} alt="" className="size-6 rounded-md" /><span>Wave Online · {current?.label ?? "더보기"}</span></>
              : <><SidebarTrigger className="-ml-1" /><Separator orientation="vertical" className="mx-1 data-[orientation=vertical]:h-4" />
                  {group && <><span className="font-normal text-muted-foreground">{group}</span><span className="text-muted-foreground">›</span></>}<span>{current?.label ?? "더보기"}</span></>}
          </div>
          {!mobile && current && (
            <div className="flex shrink-0 items-center gap-1 text-sm">
              <span className="mr-1 hidden font-medium text-muted-foreground lg:inline">
                {STATE_LABEL[st].text}{live.status?.online ? ` · 접속 ${live.status.players_online}명` : ""}
              </span>
              <button type="button" className="grid size-7 place-items-center rounded-md hover:bg-accent" onClick={() => toggleFav(current.id)}
                aria-pressed={favs.includes(current.id)} title={favs.includes(current.id) ? "즐겨찾기에서 빼기" : "즐겨찾기에 추가"}>
                <Star className={`size-4 ${favs.includes(current.id) ? "fill-current text-[var(--orange)]" : ""}`} />
              </button>
              <DropdownMenu>
                <DropdownMenuTrigger asChild>
                  <button type="button" className="grid size-7 place-items-center rounded-md hover:bg-accent data-[state=open]:bg-accent" aria-label="바로가기"><Ellipsis className="size-4" /></button>
                </DropdownMenuTrigger>
                <DropdownMenuContent align="end" className="w-56">
                  <DropdownMenuItem onSelect={() => setPage("server")}><Server />서버 켜기 · 끄기 · 재시작</DropdownMenuItem>
                  <DropdownMenuItem onSelect={() => setPage("backups")}><Archive />백업</DropdownMenuItem>
                  <DropdownMenuSeparator />
                  <DropdownMenuItem onSelect={() => setPage("ops")}><Zap />전체 공지 · 핫타임</DropdownMenuItem>
                  <DropdownMenuItem onSelect={() => setPage("console")}><SquareTerminal />콘솔</DropdownMenuItem>
                  <DropdownMenuItem onSelect={() => setPage("players")}><Users />접속자</DropdownMenuItem>
                  <DropdownMenuSeparator />
                  <DropdownMenuItem onSelect={() => setPage("tasks")}><CalendarClock />예약 일정</DropdownMenuItem>
                  <DropdownMenuItem onSelect={() => setPage("activity")}><ShieldCheck />활동 기록</DropdownMenuItem>
                </DropdownMenuContent>
              </DropdownMenu>
            </div>
          )}
        </header>
        <div className="main w-full">
          <AnimatePresence mode="wait">
            <motion.div key={page} initial={{ opacity: 0, y: 10 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0, y: -6 }} transition={{ duration: 0.22 }}>
              {content}
            </motion.div>
          </AnimatePresence>
        </div>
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
