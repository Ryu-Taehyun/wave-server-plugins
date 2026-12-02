import { useEffect, useId, useState, type ReactNode } from "react";
import { api, type AuditRow, type HostInfo, type MetricPoint, type Status } from "../lib/api";
import { ACTION_LABEL, ago, duration, STATE_LABEL } from "../lib/format";
import { Glass as Panel, fadeUp } from "../components/Glass";
import { Button, Segmented, Sheet } from "../components/Controls";
import { I } from "../components/Icons";
import { metricColor, metricSeverity, SeverityGradient, SeverityLabel, USAGE_LIMITS } from "../components/MetricSeverity";
const locale = "ko-KR";

type Srv = { heap_mib?: number | null; port?: number; id: string; name: string; state: Status["state"]; version: string | null; cpu: number | null; mem_mb: number | null; players_online: number | null; players_max: number | null };
const ranges = [
  { value: "live", label: "실시간", span: 600 },
  { value: "1h", label: "1시간", span: 3600 },
  { value: "6h", label: "6시간", span: 21600 },
  { value: "24h", label: "24시간", span: 86400 },
] as const;
type Range = typeof ranges[number]["value"];
const pct = (value?: number | null) => value == null ? "—" : `${Math.floor(value)}%`;
const gb = (value?: number | null) => value == null ? "—" : `${value.toFixed(1)} GB`;
const diskUsed = (total?: number | null, free?: number | null) => total == null || free == null ? null : Math.max(0, total - free);

function Bar({ value }: { value?: number | null }) {
  return <span className="dash-meter" aria-hidden="true"><span style={{
    width: `${Math.max(0, Math.min(100, value ?? 0))}%`,
    background: metricColor(value, "var(--accent)"),
  }} /></span>;
}

function MetricCard({ title, icon, children, foot, value }: {
  title: string; icon: ReactNode; children: ReactNode; foot?: ReactNode; value?: number | null;
}) {
  return <Panel className="card dash-metric" {...fadeUp}>
    <div className="row dash-metric-label"><span className="dash-icon">{icon}</span>{title}<SeverityLabel severity={metricSeverity(value)} /></div>
    <div className="dash-metric-value tnum">{children}</div>
    {foot}
  </Panel>;
}

const plotW = 580, plotH = 122;
const timeFormat = new Intl.DateTimeFormat(locale, { hour: "2-digit", minute: "2-digit", hourCycle: "h23" });

function ResourceChart({ points, range, currentCpu, currentMemory }:
  { points: MetricPoint[]; range: Range; currentCpu?: number | null; currentMemory?: number | null }) {
  const id = useId();
  const now = Math.floor(Date.now() / 1000);
  const end = Math.max(now, points.at(-1)?.t ?? 0);
  const span = ranges.find((option) => option.value === range)?.span ?? 3600;
  const start = end - span;
  const scaleX = (t: number) => (t - start) / span * plotW;
  const scaleY = (value: number) => plotH - Math.min(100, Math.max(0, value)) / 100 * plotH;
  const values = (key: "sys_cpu" | "sys_mem") => points.flatMap((p) => p.t >= start && p[key] != null
    ? [[scaleX(p.t), scaleY(p[key]), p[key]]] : []);
  const cpu = values("sys_cpu"), memory = values("sys_mem");
  const line = (data: number[][]) => data.map(([x, y], i) => `${i ? "L" : "M"} ${x} ${y}`).join(" ");
  const shade = cpu.length > 1 ? `${line(cpu)} L ${cpu.at(-1)![0]} ${plotH} L ${cpu[0][0]} ${plotH} Z` : "";
  return <div className="dash-chart-layout">
    <div className="dash-plot-wrap">
      <div className="dash-chart-axis faint" aria-hidden="true">{[100, 75, 50, 25, 0].map((n) => <span key={n}>{n}%</span>)}</div>
      <div className="dash-plot">
        <svg viewBox={`0 0 ${plotW} ${plotH}`} preserveAspectRatio="none" role="img" aria-label={"전체 CPU와 메모리 사용률 추이"}>
          <defs>
            <linearGradient id={`host-${id}`} x2="0%" y2="100%"><stop stopColor="var(--accent)" stopOpacity=".20" /><stop offset="100%" stopColor="var(--accent)" stopOpacity="0" /></linearGradient>
            <SeverityGradient id={`cpu-${id}`} normal="var(--accent)" scaleY={scaleY} height={plotH} />
            <SeverityGradient id={`memory-${id}`} normal="var(--text-3)" scaleY={scaleY} height={plotH} />
          </defs>
          {[0, 1, 2, 3, 4].map((n) => <line key={n} x2={plotW} y1={n * plotH / 4} y2={n * plotH / 4} stroke="var(--stroke)" vectorEffect="non-scaling-stroke" />)}
          <path d={shade} fill={`url(#host-${id})`} />
          {[cpu, memory].map((data, i) => data.length === 1
            ? <circle key={i} cx={data[0][0]} cy={data[0][1]} r="3" fill={metricColor(data[0][2], i ? "var(--text-3)" : "var(--accent)")} />
            : <path key={i} d={line(data)} fill="none" stroke={`url(#${i ? "memory" : "cpu"}-${id})`} strokeWidth="2"
              strokeDasharray={i ? "5 4" : undefined} vectorEffect="non-scaling-stroke" strokeLinecap="round" strokeLinejoin="round" />)}
        </svg>
        {!cpu.length && !memory.length && <span className="dash-no-chart faint">{"리소스 기록을 수집 중입니다"}</span>}
        <div className="dash-chart-ticks faint">{[0, 1, 2, 3, 4].map((n) => <span key={n}>{timeFormat.format(new Date((start + span * n / 4) * 1000))}</span>)}</div>
      </div>
    </div>
    <div className="dash-chart-legend">
      <div><span className="dash-line" />CPU <b data-severity={metricSeverity(currentCpu)}>{pct(currentCpu)}</b></div>
      <div><span className="dash-line is-memory" />{"메모리"}{" "}<b data-severity={metricSeverity(currentMemory)}>{pct(currentMemory)}</b></div>
      <span className="dash-severity-key"><span data-severity="warning">{`주의 ${USAGE_LIMITS.warning}% 이상`}</span><span data-severity="danger">{`위험 ${USAGE_LIMITS.danger}% 이상`}</span></span>
    </div>
  </div>;
}

function ServerState({ servers }: { servers: Srv[] }) {
  const running = servers.filter((s) => s.state === "running").length;
  const pending = servers.filter((s) => s.state === "starting" || s.state === "stopping").length;
  const crashed = servers.filter((s) => s.state === "crashed").length;
  const stopped = servers.length - running - pending - crashed;
  const ratio = servers.length ? running / servers.length * 100 : 0;
  const busyEnd = servers.length ? ratio + pending / servers.length * 100 : 0;
  const crashEnd = servers.length ? busyEnd + crashed / servers.length * 100 : 0;
  const ring = `conic-gradient(var(--green) 0% ${ratio}%, var(--orange) ${ratio}% ${busyEnd}%, var(--red) ${busyEnd}% ${crashEnd}%, var(--stroke) ${crashEnd}% 100%)`;
  return <div className="dash-state">
    <div className="dash-ring" style={{ background: ring }}>
      <div><strong>{Math.round(ratio)}%</strong><span className="faint">{"실행 중"}</span></div>
    </div>
    <div className="dash-state-legend">
      <div><span className="dot" />{"실행 중"}{" "}<b>{running}</b></div>
      <div><span className="dot" style={{ ["--c" as string]: "var(--stroke)" }} />{"중지됨"}{" "}<b>{stopped}</b></div>
      <div data-severity={pending ? "warning" : undefined}><span className="dot" style={{ "--c": "var(--orange)" } as React.CSSProperties} />{"전환 중"}{" "}<b>{pending}</b></div>
      {crashed > 0 && <div data-severity="danger"><span className="dot" style={{ "--c": "var(--red)" } as React.CSSProperties} />{"비정상 종료"}{" "}<b>{crashed}</b></div>}
    </div>
  </div>;
}

function SingleServer({ server, onOpen }: { server: Srv; onOpen: () => void }) {
  const state = STATE_LABEL[server.state] ?? STATE_LABEL.stopped;
  const memory = server.mem_mb == null ? "—" : gb(server.mem_mb / 1024);
  const allocation = server.heap_mib == null ? "" : ` / ${gb(server.heap_mib / 1024)}`;
  return <button type="button" className="dash-server-row" onClick={onOpen} style={{ width: "100%", textAlign: "left" }}>
    <div className="row dash-server-name">
      <span className="dash-icon"><I.cube size={21} /></span>
      <div><strong>{server.name}</strong><small className="faint">{server.version || (server.port ? `TCP ${server.port}` : "Minecraft Java")}</small></div>
    </div>
    <span className="pill" style={{ ["--c" as string]: state.c }}><span className="dot" />{state.text}</span>
    <span className="dash-row-stat" title={"서버 프로세스 CPU"}><I.cpu size={15} />{pct(server.cpu)}</span>
    <span className="dash-row-stat" title={"사용 중인 메모리 / 할당량"}><I.memory size={16} />{memory}{allocation}</span>
    <span className="dash-row-stat" title={"접속자 / 최대 인원"}><I.people size={16} />{server.players_online ?? "—"}{server.players_max == null ? "" : ` / ${server.players_max}`}</span>
    <span className="fleet-server-arrow" aria-hidden="true">›</span>
  </button>;
}

function HostSpecs() {
  const [info, setInfo] = useState<HostInfo | null>(null);
  const [error, setError] = useState("");
  useEffect(() => { api.hostInfo().then(setInfo).catch((e: Error) => setError(e.message)); }, []);
  const cpu = info?.cpu;
  const rows: [string, string][] = info && cpu ? [
    ["컴퓨터 이름", info.hostname],
    ["운영체제", info.os],
    ["CPU", cpu.name],
    ["코어 / 스레드", `${cpu.cores ?? "—"}코어 / ${cpu.threads ?? "—"}스레드${cpu.mhz ? ` · 최대 ${(cpu.mhz / 1000).toFixed(2)} GHz` : ""}`],
    ["메모리", `${info.memory.total_gb} GB${info.memory.swap_gb ? ` (스왑 ${info.memory.swap_gb} GB)` : ""}`],
    ["구조", info.arch],
    ["켜진 지", `${duration(Math.floor(Date.now() / 1000) - info.boot_time)}째`],
    ["내부 IP", info.networks.map((n) => `${n.address} (${n.name})`).join(", ") || "—"],
  ] : [];
  return <>
    {error && <p role="alert" className="status-notice" data-severity="danger">{error}</p>}
    {info ? <>
      <dl className="dash-host">{rows.map(([label, value]) => <div key={label}><dt className="faint">{label}</dt><dd>{value}</dd></div>)}</dl>
      <div className="dash-host-disks">{info.disks.map((d) => <div key={d.name}>
        <div className="row"><b>{d.name}</b><small className="faint">{d.fstype}</small>
          <span className="grow" /><span className="tnum">{d.used_gb} / {d.total_gb} GB · {pct(d.percent)}</span></div>
        <Bar value={d.percent} />
      </div>)}</div>
    </> : !error && <div className="empty">{"정보를 불러오는 중입니다"}</div>}
  </>;
}

function HostInfo() {
  const [open, setOpen] = useState(false);
  return <>
    <Button onClick={() => setOpen(true)}><I.cpu size={16} />{"컴퓨터 정보"}</Button>
    <Sheet open={open} title={"서버 컴퓨터 정보"} onClose={() => setOpen(false)}>
      <HostSpecs />   {/* 창이 열릴 때만 만들어져서 열 때마다 새로 읽음 */}
    </Sheet>
  </>;
}

function EventIcon({ action }: { action: string }) {
  if (action === "server.start") return <I.play size={16} />;
  if (action === "server.stop") return <I.stop size={14} />;
  if (action.startsWith("backup.")) return <I.download size={17} />;
  if (action.startsWith("user.") || action.startsWith("login")) return <I.people size={17} />;
  return <I.gear size={17} />;
}

export function Dashboard({ status, admin, tick, onServer, onActivity }:
  { status: Status | null; admin: boolean; tick: number; onServer: () => void; onActivity: () => void }) {
  const [range, setRange] = useState<Range>("live");
  const sparkId = useId();
  const [metrics, setMetrics] = useState<MetricPoint[]>([]);
  const [audit, setAudit] = useState<AuditRow[]>([]);
  useEffect(() => {
    let active = true;
    const load = () => api.metrics(range).then((rows) => { if (active) setMetrics(rows); }).catch(() => {});
    setMetrics([]);
    void load();
    const timer = setInterval(load, 10000);
    return () => { active = false; clearInterval(timer); };
  }, [range]);
  useEffect(() => {
    let active = true;
    const load = () => api.audit().then((rows) => { if (active) setAudit(rows.slice(0, 5)); }).catch(() => {});
    void load();
    const timer = setInterval(load, 12000);
    return () => { active = false; clearInterval(timer); };
  }, [tick]);

  const servers: Srv[] = status ? [{
    id: "main", name: "마인크래프트 서버", state: status.state, version: status.version, cpu: status.cpu, mem_mb: status.mem_mb,
    players_online: status.online ? status.players_online : null, players_max: status.online ? status.players_max : null,
  }] : [];
  const host = status;
  const running = servers.filter((server) => server.state === "running").length;
  const disk = diskUsed(host?.disk_total_gb, host?.disk_free_gb);
  const diskPercent = disk != null && host?.disk_total_gb ? disk / host.disk_total_gb * 100 : null;
  const cpuValues = metrics.filter((p) => p.sys_cpu != null).slice(-16).map((p) => p.sys_cpu!);
  const sparkY = (v: number) => 30 - v * .3;
  const spark = cpuValues.map((v, i) => `${i * 100 / Math.max(1, cpuValues.length - 1)},${sparkY(v)}`).join(" ");

  return <div className="dashboard">
    <div className="dash-heading">
      <div className="row"><span className="k-brand-mark"><I.cube size={23} /></span><h1 className="page-title">대시보드</h1></div>
      <div className="row dash-heading-actions">{admin && <HostInfo />}</div>
    </div>
    <div className="dash-metrics">
      <MetricCard title="실행 중인 서버" icon={<I.cube size={19} />}>
        {running}<small> / {servers.length}</small>
      </MetricCard>
      <MetricCard title="전체 CPU 사용량" icon={<I.cpu size={19} />} value={host?.sys_cpu}>
        <span data-severity={metricSeverity(host?.sys_cpu)}>{pct(host?.sys_cpu)}</span>
        {cpuValues.length > 1 && <svg className="dash-spark" viewBox="0 0 100 30" aria-hidden="true">
          <defs><SeverityGradient id={`spark-${sparkId}`} normal="var(--accent)" scaleY={sparkY} height={30} /></defs>
          <polyline points={spark} fill="none" stroke={`url(#spark-${sparkId})`} strokeWidth="2" strokeLinejoin="round" />
        </svg>}
      </MetricCard>
      <MetricCard title="전체 메모리 사용량" icon={<I.memory size={19} />} value={host?.sys_mem} foot={<Bar value={host?.sys_mem} />}>
        {gb(host?.mem_used_gb)} <small>/ {gb(host?.mem_total_gb)}</small><small className="dash-ratio" data-severity={metricSeverity(host?.sys_mem)}>{pct(host?.sys_mem)}</small>
      </MetricCard>
      <MetricCard title="사용 중인 저장공간" icon={<I.download size={19} />} value={diskPercent} foot={<Bar value={diskPercent} />}>
        {gb(disk)} <small>/ {gb(host?.disk_total_gb)}</small><small className="dash-ratio" data-severity={metricSeverity(diskPercent)}>{pct(diskPercent)}</small>
      </MetricCard>
    </div>
    <div className="dash-columns dash-chart-row">
      <Panel className="card" {...fadeUp}>
        <div className="card-h"><h2 className="card-t">리소스 사용량 (전체)</h2>
          <Segmented size="sm" label="리소스 기간" value={range} onChange={setRange} options={ranges.map((option) => ({ ...option }))} />
        </div>
        <ResourceChart points={metrics} range={range} currentCpu={host?.sys_cpu} currentMemory={host?.sys_mem} />
      </Panel>
      <Panel className="card" {...fadeUp}><h2 className="card-t">서버 상태</h2><ServerState servers={servers} /></Panel>
    </div>
    <div className="dash-columns dash-lists-row">
      <Panel className="card" {...fadeUp}>
        <div className="card-h"><h2 className="card-t">내 서버</h2><button type="button" className="dash-link" onClick={onServer}>서버 관리 →</button></div>
        <div className="dash-server-list">{servers.map((server) => <SingleServer key={server.id} server={server} onOpen={onServer} />)}</div>
        {!servers.length && <div className="empty">서버 상태를 확인하는 중입니다</div>}
      </Panel>
      <Panel className="card" {...fadeUp}>
        <div className="card-h"><h2 className="card-t">최근 활동</h2><button type="button" className="dash-link" onClick={onActivity}>모두 보기 →</button></div>
        <div className="dash-events">
          {audit.map((entry) => <div className="dash-event" key={entry.id}>
            <span className="dash-icon"><EventIcon action={entry.action} /></span>
            <div className="grow"><strong>{ACTION_LABEL[entry.action] ?? entry.action}</strong>
              <small className="faint">{entry.username}</small></div>
            <time className="faint" dateTime={new Date(entry.ts * 1000).toISOString()}>{ago(entry.ts)}</time>
          </div>)}
          {!audit.length && <div className="empty">활동 기록이 없습니다</div>}
        </div>
      </Panel>
    </div>
  </div>;
}
