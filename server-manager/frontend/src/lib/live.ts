// 실시간 연결 (WebSocket): 상태 · 로그 · 알림. 끊기면 점점 늦게 다시 연결
import { useEffect, useRef, useState } from "react";
import type { ChatRow, Status } from "./api";

export interface Toast { id: number; ok: boolean; text: string }
type Msg =
  | { type: "hello"; data: { status: Status; logs: string[] } }
  | { type: "status"; data: Status }
  | { type: "log"; data: string[] }
  | { type: "toast"; data: { ok: boolean; text: string } }
  | { type: "state"; data: { state: Status["state"] } }
  | { type: "audit"; data: unknown }
  | { type: "task"; data: { name: string; ok: boolean; output: string } }
  | { type: "backup"; data: { phase: string; pct: number | null } }
  | { type: "alert"; data: { kind: string; title: string; body: string } }
  | { type: "chat"; data: ChatRow }
  | { type: "report"; data: { id: number } }
  | { type: "update"; data: UpdateProgress };

export interface UpdateProgress { phase: string; pct: number | null; done: boolean; ok: boolean }

export interface BackupProgress { phase: string; pct: number | null }

const MAX_LOGS = 2000;

export function useLive(enabled: boolean) {
  const [status, setStatus] = useState<Status | null>(null);
  const [logs, setLogs] = useState<string[]>([]);
  const [connected, setConnected] = useState(false);
  const [toasts, setToasts] = useState<Toast[]>([]);
  const [auditTick, setAuditTick] = useState(0);
  const [backup, setBackup] = useState<BackupProgress | null>(null);
  const [chat, setChat] = useState<ChatRow[]>([]);
  const [reportTick, setReportTick] = useState(0);
  const [update, setUpdate] = useState<UpdateProgress | null>(null);
  const retry = useRef(0);

  const pushToast = (ok: boolean, text: string) => {
    const id = Date.now() + Math.random();
    setToasts((t) => [...t.slice(-3), { id, ok, text }]);
    setTimeout(() => setToasts((t) => t.filter((x) => x.id !== id)), 4200);
  };

  useEffect(() => {
    if (!enabled) return;
    let ws: WebSocket | null = null;
    let timer: ReturnType<typeof setTimeout> | undefined;
    let ping: ReturnType<typeof setInterval> | undefined;
    let closed = false;

    const connect = () => {
      const proto = location.protocol === "https:" ? "wss" : "ws";
      ws = new WebSocket(`${proto}://${location.host}/api/ws`);
      ws.onopen = () => {
        retry.current = 0;
        setConnected(true);
        ping = setInterval(() => ws?.readyState === 1 && ws.send("ping"), 25000);
      };
      ws.onmessage = (ev) => {
        const m = JSON.parse(ev.data) as Msg;
        switch (m.type) {
          case "hello":
            setStatus(m.data.status);
            setLogs(m.data.logs);
            break;
          case "status":
            setStatus(m.data);
            break;
          case "state":
            setStatus((s) => (s ? { ...s, state: m.data.state } : s));
            break;
          case "log":
            setLogs((l) => {
              const n = l.concat(m.data);
              return n.length > MAX_LOGS ? n.slice(n.length - MAX_LOGS) : n;
            });
            break;
          case "toast":
            pushToast(m.data.ok, m.data.text);
            break;
          case "task":
            pushToast(m.data.ok, `예약 작업 '${m.data.name}' ${m.data.ok ? "완료" : "실패"}`);
            break;
          case "audit":
            setAuditTick((x) => x + 1);
            break;
          case "backup":
            setBackup(m.data.phase === "끝" || m.data.phase === "완료" ? null : m.data);
            if (m.data.phase === "끝" || m.data.phase === "완료") setAuditTick((x) => x + 1);
            break;
          case "chat":
            setChat((c) => (c.length > 400 ? c.slice(-300) : c).concat(m.data));
            break;
          case "report":
            setReportTick((x) => x + 1);
            break;
          case "update":
            setUpdate(m.data);
            if (m.data.done) setTimeout(() => setUpdate(null), 6000);
            break;
          case "alert":
            pushToast(!["crash", "down", "backup_failed", "login_blocked", "disk", "tps", "chat_flag", "report", "economy"].includes(m.data.kind), m.data.title);
            break;
        }
      };
      ws.onclose = (ev) => {
        setConnected(false);
        clearInterval(ping);
        if (closed || ev.code === 4401) return;
        const delay = Math.min(15000, 600 * 2 ** retry.current++);
        timer = setTimeout(connect, delay);
      };
    };
    connect();
    return () => {
      closed = true;
      clearTimeout(timer);
      clearInterval(ping);
      ws?.close();
    };
  }, [enabled]);

  return { status, setStatus, logs, connected, toasts, pushToast, auditTick, backup, chat, reportTick, update };
}
