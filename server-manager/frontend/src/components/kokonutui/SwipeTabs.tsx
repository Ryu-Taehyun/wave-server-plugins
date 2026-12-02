/**
 * Swipe Tabs indicator adapted from KokonutUI by @dorianbaffier (MIT).
 * https://github.com/kokonut-labs/kokonutui/blob/main/components/kokonutui/smooth-tab.tsx
 */
import { motion } from "motion/react";
import { useLayoutEffect, useRef, useState, type ReactNode } from "react";

const SPRING = { type: "spring", stiffness: 420, damping: 38 } as const;

export function SwipeTabs<T extends string>({ value, options, onChange, size = "md", label }: {
  value: T; options: { value: T; label: ReactNode }[]; onChange: (value: T) => void;
  size?: "sm" | "md"; label?: string;
}) {
  const list = useRef<HTMLDivElement>(null);
  const [rect, setRect] = useState({ x: 0, width: 0 });
  useLayoutEffect(() => {
    const element = list.current;
    if (!element) return;
    const measure = () => {
      const active = element.querySelector<HTMLButtonElement>('[aria-selected="true"]');
      if (active) setRect({ x: active.offsetLeft, width: active.offsetWidth });
    };
    measure();
    const observer = new ResizeObserver(measure);
    observer.observe(element);
    for (const button of element.querySelectorAll("button")) observer.observe(button);
    return () => observer.disconnect();
  }, [value, options.length]);

  return <div className={`k-tabs k-tabs-${size}`} ref={list} role="tablist" aria-label={label}
    onKeyDown={(event) => {
      if (!["ArrowLeft", "ArrowRight", "Home", "End"].includes(event.key)) return;
      const current = options.findIndex((option) => option.value === value);
      const next = event.key === "Home" ? 0 : event.key === "End" ? options.length - 1 :
        (current + (event.key === "ArrowLeft" ? -1 : 1) + options.length) % options.length;
      if (!options[next]) return;
      event.preventDefault();
      onChange(options[next].value);
      list.current?.querySelectorAll("button")[next]?.focus();
    }}>
    <motion.span aria-hidden="true" className="k-tab-indicator" initial={false} animate={rect} transition={SPRING} />
    {options.map((option) => <button key={option.value} type="button" role="tab" onClick={() => onChange(option.value)}
      aria-selected={value === option.value} tabIndex={value === option.value ? 0 : -1}>{option.label}</button>)}
  </div>;
}
