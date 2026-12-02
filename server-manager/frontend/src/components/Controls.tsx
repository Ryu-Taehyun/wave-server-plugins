import { AnimatePresence, motion } from "motion/react";
import { useEffect, useId, useRef, useState, type ReactNode } from "react";
import { I } from "./Icons";

import GradientButton from "./kokonutui/GradientButton";
import KokonutHoldButton from "./kokonutui/HoldButton";
export { SwipeTabs as Segmented } from "./kokonutui/SwipeTabs";

export function Button({ tint, style, className = "", type = "button", ...props }: React.ButtonHTMLAttributes<HTMLButtonElement> & { tint?: string }) {
  return tint
    ? <GradientButton {...props} type={type} className={`${className}${tint === "var(--accent)" ? " k-primary" : ""}`} style={{ ...style, ["--action" as string]: tint }} />
    : <button {...props} type={type} className={`btn ${className}`} style={style} />;
}

export function Toggle({ on, onChange, disabled }: { on: boolean; onChange: (v: boolean) => void; disabled?: boolean }) {
  return (
    <button
      type="button"
      role="switch"
      aria-checked={on}
      disabled={disabled}
      onClick={() => onChange(!on)}
      style={{ width: 52, height: 32, borderRadius: 999, border: 0, padding: 3, display: "flex", justifyContent: on ? "flex-end" : "flex-start",
        background: on ? "var(--green)" : "color-mix(in srgb, var(--text-3) 45%, transparent)", transition: "background .25s", opacity: disabled ? 0.4 : 1,
        boxShadow: "inset 0 0 0 1px rgba(255,255,255,.12)" }}
    >
      <motion.span layout transition={{ type: "spring", stiffness: 700, damping: 32 }}
        style={{ width: 26, height: 26, borderRadius: 999, background: "#fff", boxShadow: "0 3px 8px rgba(0,0,0,.3), 0 0 0 .5px rgba(0,0,0,.04)" }} />
    </button>
  );
}

// ---------------- 길게 눌러 확인 (끄기 · 재시작처럼 되돌리기 어려운 동작) ----------------
export function HoldButton({ children, onConfirm, tint, ms = 900, disabled, icon }: {
  children: ReactNode; onConfirm: () => void; tint: string; ms?: number; disabled?: boolean; icon?: ReactNode;
}) {
  return <KokonutHoldButton icon={icon} holdDuration={ms} disabled={disabled} onHoldComplete={onConfirm}
    style={{ flex: 1, minWidth: 0, ["--action" as string]: tint }}>{children}</KokonutHoldButton>;
}

// ---------------- 시트 (아래에서 올라오는 창, 아래로 끌어 닫기) ----------------
export function Sheet({ open, onClose, title, children, footer }: { open: boolean; onClose: () => void; title: string; children: ReactNode; footer?: ReactNode }) {
  const dialog = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  useEffect(() => {
    const element = dialog.current;
    if (open && !element?.open) element?.showModal();
    else if (!open && element?.open) element.close();
  }, [open]);
  return <dialog ref={dialog} className="k-dialog" aria-labelledby={titleId}
    onClick={(event) => { if (event.target === event.currentTarget) onClose(); }}
    onCancel={(event) => { event.preventDefault(); onClose(); }}>
    {open && <div className="k-dialog-frame">
      <div className="k-dialog-head">
        <h2 className="card-t grow" id={titleId}>{title}</h2>
        <button type="button" className="btn icon ghost" onClick={onClose} aria-label={"닫기"}><I.xmark size={20} /></button>
      </div>
      <div className="k-dialog-body">{children}</div>
      {footer && <div className="k-dialog-footer">{footer}</div>}
    </div>}
  </dialog>;
}

// ---------------- 숫자 (바뀔 때 부드럽게) ----------------
export function Num({ value, digits = 0, suffix = "" }: { value: number | null | undefined; digits?: number; suffix?: string }) {
  const text = value == null ? "—" : value.toFixed(digits) + suffix;
  return (
    <span className="tnum" style={{ display: "inline-block", position: "relative" }}>
      <AnimatePresence mode="popLayout" initial={false}>
        <motion.span key={text} initial={{ y: 10, opacity: 0, filter: "blur(4px)" }} animate={{ y: 0, opacity: 1, filter: "blur(0px)" }}
          exit={{ y: -10, opacity: 0, filter: "blur(4px)" }} transition={{ type: "spring", stiffness: 400, damping: 32 }} style={{ display: "inline-block" }}>
          {text}
        </motion.span>
      </AnimatePresence>
    </span>
  );
}

// ---------------- 플레이어 얼굴 ----------------
export function Avatar({ name, size = 34 }: { name: string; size?: number }) {
  const [err, setErr] = useState(false);
  const hue = [...name].reduce((a, c) => a + c.charCodeAt(0), 0) % 360;
  return err ? (
    <div style={{ width: size, height: size, borderRadius: 10, display: "grid", placeItems: "center", fontWeight: 700, fontSize: size * 0.42,
      background: `linear-gradient(140deg, hsl(${hue} 70% 55%), hsl(${(hue + 40) % 360} 70% 40%))`, color: "#fff", flex: "none" }}>
      {name[0]?.toUpperCase()}
    </div>
  ) : (
    <img src={`https://mc-heads.net/avatar/${encodeURIComponent(name)}/${size * 2}`} alt="" width={size} height={size} loading="lazy"
      onError={() => setErr(true)} style={{ borderRadius: 10, imageRendering: "pixelated", flex: "none", boxShadow: "0 2px 8px rgba(0,0,0,.3)" }} />
  );
}
