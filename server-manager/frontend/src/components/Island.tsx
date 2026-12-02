// 알림 한 줄 + 연결 상태 (Opium Tasker 와 같은 모양)
import { AnimatePresence, motion } from "motion/react";
import type { Toast } from "../lib/live";
import { I } from "./Icons";

export function Island({ toasts, connected }: { toasts: Toast[]; connected: boolean }) {
  const latest = toasts.at(-1);
  return <div className="k-toast-stack" role="status" aria-live="polite">
    <AnimatePresence initial={false}>
      {(latest || !connected) && <motion.div className="k-toast" key={latest?.id ?? "connecting"}
        data-severity={!latest ? "warning" : latest.ok ? undefined : "danger"}
        initial={{ y: -6, opacity: 0 }} animate={{ y: 0, opacity: 1 }} exit={{ opacity: 0 }}
        style={{ ["--action" as string]: latest ? (latest.ok ? "var(--green)" : "var(--red)") : "var(--orange)" }}>
        {latest ? latest.ok ? <I.check size={17} /> : <I.xmark size={17} /> : <I.wifi size={17} />}
        <span>{latest?.text ?? "실시간 연결 끊김 · 다시 연결하는 중"}</span>
      </motion.div>}
    </AnimatePresence>
  </div>;
}
