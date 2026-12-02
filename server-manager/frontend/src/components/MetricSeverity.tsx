export type MetricLimits = { warning: number; danger: number };
type Severity = "warning" | "danger";

export const USAGE_LIMITS: MetricLimits = { warning: 75, danger: 90 };
export const TPS_LIMITS: MetricLimits = { warning: 18, danger: 15 };

const colors = { warning: "var(--orange)", danger: "var(--red)" };
const labels = { warning: "주의", danger: "위험" };

export function metricSeverity(value: number | null | undefined, limits = USAGE_LIMITS): Severity | undefined {
  if (value == null || !Number.isFinite(value)) return undefined;
  if (limits.danger > limits.warning) {
    if (value >= limits.danger) return "danger";
    if (value >= limits.warning) return "warning";
  } else {
    if (value < limits.danger) return "danger";
    if (value < limits.warning) return "warning";
  }
}

export function metricColor(value: number | null | undefined, fallback: string, limits = USAGE_LIMITS) {
  const severity = metricSeverity(value, limits);
  return severity ? colors[severity] : fallback;
}

export function SeverityLabel({ severity }: { severity?: Severity }) {
  return severity && <span className="metric-severity-label" data-severity={severity}>{labels[severity]}</span>;
}

export function SeverityGradient({ id, normal, limits = USAGE_LIMITS, scaleY, height }: {
  id: string;
  normal: string;
  limits?: MetricLimits;
  scaleY: (value: number) => number;
  height: number;
}) {
  const highIsDanger = limits.danger > limits.warning;
  const topColor = highIsDanger ? colors.danger : normal;
  const bottomColor = highIsDanger ? normal : colors.danger;
  const offset = (value: number) => Math.min(1, Math.max(0, scaleY(value) / height));
  const top = offset(Math.max(limits.warning, limits.danger));
  const bottom = offset(Math.min(limits.warning, limits.danger));

  return <linearGradient id={id} gradientUnits="userSpaceOnUse" x1="0" x2="0" y1="0" y2={height}>
    <stop offset="0" stopColor={topColor} />
    <stop offset={top} stopColor={topColor} />
    <stop offset={top} stopColor={colors.warning} />
    <stop offset={bottom} stopColor={colors.warning} />
    <stop offset={bottom} stopColor={bottomColor} />
    <stop offset="1" stopColor={bottomColor} />
  </linearGradient>;
}
