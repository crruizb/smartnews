import { Area, AreaChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from "recharts";
import type { ReportRow } from "../../services/apiContributions";
import { useTranslation } from "react-i18next";

export const panel = "min-w-0 rounded-2xl border border-line bg-surface p-5 shadow-card";
const colors = ["var(--accent)", "#0d9488", "#9874db"];

export function History({ rows, fields, title }: {
  rows: ReportRow[]; fields: string[]; title: string;
}) {
  const { t } = useTranslation();
  const hourly = rows.some((r) => !String(r.label).endsWith("00:00"));
  return (
    <section className={panel}>
      <div className="mb-6 flex flex-wrap items-center justify-between gap-3">
        <h2 className="font-display text-2xl">{title}</h2>
        <div className="flex flex-wrap gap-3 text-xs text-ink-2">
          {fields.map((field, i) => <span key={field} className="flex items-center gap-1.5">
            <span className="size-2 rounded-full" style={{ background: colors[i] }} />
            {t("analytics." + field)}
          </span>)}
        </div>
      </div>
      <div className="h-64 text-xs">
        <ResponsiveContainer width="100%" height="100%">
          <AreaChart data={rows} margin={{ left: 0, right: 12, top: 8 }}>
            <defs>
              {fields.map((field, i) => <linearGradient id={field} key={field} x1="0" y1="0" x2="0" y2="1">
                <stop offset="0%" stopColor={colors[i]} stopOpacity={0.25} />
                <stop offset="100%" stopColor={colors[i]} stopOpacity={0.01} />
              </linearGradient>)}
            </defs>
            <CartesianGrid vertical={false} stroke="var(--line)" strokeDasharray="3 4" />
            <XAxis dataKey="label" minTickGap={24} tickLine={false} axisLine={false} stroke="var(--muted)"
              tickFormatter={(v: string) => hourly ? v.slice(11) : v.slice(5, 10)} />
            <YAxis width={58} tickLine={false} axisLine={false} stroke="var(--muted)" />
            <Tooltip contentStyle={{ background: "var(--surface)", borderColor: "var(--line)", borderRadius: 12 }} />
            {fields.map((field, i) => <Area key={field} name={t("analytics." + field)} dataKey={field}
              stroke={colors[i]} fill={`url(#${field})`} strokeWidth={2.2} type="monotone" isAnimationActive={false}
              dot={rows.length < 3} />)}
          </AreaChart>
        </ResponsiveContainer>
      </div>
    </section>
  );
}

export function Table({ title, rows, columns }: { title: string; rows: ReportRow[]; columns: string[] }) {
  const { t, i18n } = useTranslation();
  function cell(row: ReportRow, key: string) {
    if (key === "ctr") return row.impressions ? (100 * Number(row.matched) / Number(row.impressions)).toFixed(1) + "%" : "—";
    const value = row[key];
    if (value == null) return "—";
    if (key === "last_success") return new Date(value).toLocaleString(i18n.language);
    if (key === "operation") return t("analytics." + value);
    return typeof value === "number" ? value.toLocaleString(i18n.language, { maximumFractionDigits: key === "cost" ? 7 : 2 }) : value;
  }
  return (
    <section className={panel}>
      <h2 className="mb-4 font-display text-2xl">{title}</h2>
      {!rows.length ? <p className="text-sm text-muted">{t("analytics.empty")}</p> :
        <div className="max-h-96 overflow-auto">
          <table className="w-full text-right text-sm tabular-nums">
            <thead className="sticky top-0 bg-surface text-xs text-muted">
              <tr>{columns.map(key => <th key={key} className="px-3 py-2 whitespace-nowrap font-medium first:pl-0 first:text-left">{t("analytics." + key)}</th>)}</tr>
            </thead>
            <tbody>{rows.map((row, i) => <tr key={i} className="border-t border-line hover:bg-paper">
              {columns.map(key => <td key={key} className="px-3 py-3 whitespace-nowrap first:pl-0 first:text-left first:font-medium">
                <div className={key === "title" ? "min-w-52 max-w-lg whitespace-normal" : ""}>{cell(row, key)}</div>
              </td>)}
            </tr>)}</tbody>
          </table>
        </div>}
    </section>
  );
}
