import type { Task } from "./api";

/** Monday-first 6-week grid (42 local midnights) covering the month of `month`. */
export function monthGrid(month: Date): Date[] {
  const first = new Date(month.getFullYear(), month.getMonth(), 1);
  const start = new Date(first.getFullYear(), first.getMonth(), 1 - ((first.getDay() + 6) % 7));
  return Array.from({ length: 42 }, (_, i) => new Date(start.getFullYear(), start.getMonth(), start.getDate() + i));
}

/** Run times (unix sec) of a task on the local day `day`. Interval tasks are not placed on the grid.
 *  Daily tasks are shown from `today` on only, since past days were not recorded per occurrence. */
export function occurrences(t: Pick<Task, "schedule" | "at_time" | "days" | "run_at">, day: Date, today: Date): number[] {
  const start = day.getTime() / 1000, end = start + 86400;
  if (t.schedule === "once") return t.run_at && t.run_at >= start && t.run_at < end ? [t.run_at] : [];
  if (t.schedule !== "daily" || day < today) return [];
  const days = t.days || 127;
  if (!(days & (1 << ((day.getDay() + 6) % 7)))) return [];
  const [hh, mm] = (t.at_time || "04:00").split(":").map(Number);
  return [new Date(day.getFullYear(), day.getMonth(), day.getDate(), hh, mm).getTime() / 1000];
}
