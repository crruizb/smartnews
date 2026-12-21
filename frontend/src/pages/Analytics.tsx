import { useState } from "react";
import { useTranslation } from "react-i18next";
import { RefreshCw, LockKeyhole, Activity, ChartNoAxesCombined, Cpu, Newspaper } from "lucide-react";
import Header from "../ui/Header";
import { EmptyState } from "../features/contributions/FeedStates";
import { day, useAnalytics } from "../features/analytics/useAnalytics";
import { History, panel, Table } from "../features/analytics/Charts";
import type { Report } from "../services/apiContributions";

const tabs = [
  ["overview", ChartNoAxesCombined], ["ai", Cpu], ["quality", Newspaper], ["system", Activity],
] as const;
const iso = (date: number) => new Date(date).toISOString().slice(0, 10);
const button = "cursor-pointer rounded-full px-3 py-2 text-sm font-medium hover:bg-surface-2 aria-pressed:bg-ink aria-pressed:text-paper";

export default function Analytics() {
  const { t } = useTranslation();
  const [tab, setTab] = useState("overview");
  const [period, setPeriod] = useState(7);
  const [start, setStart] = useState(() => iso(Date.now() - 6 * day));
  const [end, setEnd] = useState(() => iso(Date.now()));
  const query = useAnalytics(period, start, end);
  const denied = query.error?.message === "denied";
  return (
    <>
      <Header />
      <main className="container-page flex-1 space-y-6 py-8 md:py-10">
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div>
            <p className="mb-1 text-xs font-semibold tracking-widest text-accent-strong uppercase">{t("analytics.admin")}</p>
            <h1 className="font-display text-4xl font-semibold md:text-5xl">{t("analytics.heading")}</h1>
          </div>
          {!denied && <div className="flex flex-wrap items-center gap-2">
            <div className="flex rounded-full border border-line bg-surface p-1">
              {[1, 7, 30, 0].map(n => <button key={n} className={button} aria-pressed={period === n} onClick={() => setPeriod(n)}>
                {n === 1 ? "24 h" : n ? t("analytics.days", { count: n }) : t("analytics.range")}
              </button>)}
            </div>
            <button type="button" className="cursor-pointer rounded-full border border-line bg-surface p-3 hover:text-accent"
              aria-label={t("analytics.refresh")} disabled={query.isFetching || !query.valid} onClick={() => query.refetch()}>
              <RefreshCw size={17} className={query.isFetching ? "animate-spin" : ""} />
            </button>
          </div>}
        </div>
        {!period && <div className="flex flex-wrap justify-end gap-3 text-sm">
          <label>{t("analytics.from")} <input type="date" className="rounded-lg border border-line p-2" value={start}
            onChange={e => setStart(e.target.value)} max={end} /></label>
          <label>{t("analytics.to")} <input type="date" className="rounded-lg border border-line p-2" value={end}
            onChange={e => setEnd(e.target.value)} min={start} max={iso(Date.now())} /></label>
        </div>}
        {denied ? <EmptyState title={t("analytics.denied")} icon={<LockKeyhole />} description={t("analytics.access")} /> :
          !query.valid ? <p role="alert">{t("analytics.invalid")}</p> :
          query.isError ? <p role="alert">{t("analytics.failed")}</p> :
          query.isPending ? <div className="h-72 animate-pulse rounded-2xl bg-surface-2" aria-busy="true" /> :
          <>
            <div className="flex flex-wrap items-center justify-between gap-3 border-b border-line">
              <nav className="flex w-full justify-between gap-2 sm:w-auto sm:gap-7">
                {tabs.map(([key, Icon]) => <button key={key} aria-pressed={tab === key} onClick={() => setTab(key)}
                  className="flex cursor-pointer items-center gap-2 border-b-2 border-transparent pb-3 text-xs sm:text-sm font-medium text-ink-2 hover:text-accent aria-pressed:border-accent aria-pressed:text-accent-strong">
                  <Icon className="hidden sm:block" size={16} />{t("analytics." + key)}
                </button>)}
              </nav>
              <p className="hidden pb-3 text-xs text-muted md:block">{t("analytics.updated")} {new Date(query.dataUpdatedAt).toISOString().slice(11, 16)} UTC</p>
            </div>
            <Details report={query.data} tab={tab} />
          </>}
      </main>
    </>
  );
}

function Details({ report, tab }: { report: Report; tab: string }) {
  const { t, i18n } = useTranslation();
  const label = (key: string) => t("analytics." + key);
  const { engagement: e, previous, runs, ai, month, storage, breakdown, series } = report;
  const num = (n: number, digits = 1) => n == null ? "—" : n.toLocaleString(i18n.language, { maximumFractionDigits: digits });
  const pct = (n: number, total: number) => total ? num(100 * n / total) + "%" : "—";
  const usd = (n: number) => n == null ? "—" : "$" + num(n, 7);
  const delta = (key: string) => {
    if (!previous[key]) return "";
    const change = 100 * (e[key] / previous[key] - 1);
    return (change > 0 ? "+" : "") + num(change) + "% " + label("comparison");
  };
  const metrics = (...values: [string, string, string?][]) => (
    <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
      {values.map(([key, value, note]) => <section key={key} className={panel}>
        <p className="text-sm font-medium text-ink-2">{label(key)}</p>
        <p className="mt-2 text-2xl font-semibold tracking-tight break-words tabular-nums md:text-3xl">{value}</p>
        {note && <p className="mt-1 text-xs text-muted">{note}</p>}
      </section>)}
    </div>
  );
  const performance = ["delivered", "impressions", "clicks", "ctr", "votes", "rating"];
  const now = new Date();
  const first = Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), 1);
  const next = Date.UTC(now.getUTCFullYear(), now.getUTCMonth() + 1, 1);
  const projection = month.cost == null ? "—" : usd(month.cost * (next - first) / (now.getTime() - first));
  if (tab === "ai") return <>
    {metrics(["cost", usd(ai.cost), label("estimate")], ["tokens", num((ai.input ?? 0) + (ai.output ?? 0))],
      ["calls", num(ai.calls), num(ai.errors) + " " + label("errors")], ["p95", num(ai.p95)])}
    <History rows={series} title={label("spend")} fields={["cost"]} />
    {metrics(["month", usd(month.cost)], ["projection", projection],
      ["perUser", runs.readers && ai.cost != null ? usd(ai.cost / runs.readers) : "—"],
      ["perList", runs.generated && ai.cost != null ? usd(ai.cost / runs.generated) : "—"])}
    <p className="text-xs text-ink-2">{label("pricing")} {label("unpriced")} · {ai.unpriced}</p>
    <Table title={label("models")} rows={report.models} columns={["model","operation","calls","input","output","retries","errors","avg_ms","p95","cost"]} />
    <History rows={series} title={label("traffic")} fields={["calls","errors"]} />
  </>;
  if (tab === "system") return <>
    {metrics(["p50", num(runs.p50)], ["p95", num(runs.p95)], ["p99", num(runs.p99)], ["avg_ms", num(runs.avg_ms)])}
    {metrics(["cache", pct(runs.visits - runs.generated, runs.visits)], ["fallback", num(runs.fallback)],
      ["indexed", num(storage.indexed), num(storage.bytes / 1048576) + " MiB"], ["pending", num(storage.pending)])}
    {metrics(["active", report.workers.active + " / " + report.workers.max],
      ["queue", report.workers.queued + " / " + report.workers.capacity])}
    <Table title={label("rss")} rows={report.feeds} columns={["feed","runs","articles","errors","avg_ms","last_success"]} />
    <p className="text-xs text-muted">{label("live")}</p>
  </>;
  if (tab === "quality") return <>
    {metrics(["rating", num(e.rating, 2)], ["positive", pct(e.positive, e.votes)], ["negative", pct(e.negative, e.votes)], ["age", num(e.age)])}
    {["algorithm","source","pos"].map(key => <Table key={key} title={label(key)} rows={breakdown.filter(row => row[key] != null)} columns={[key,...performance]} />)}
    <Table title={label("top")} rows={report.articles} columns={["title","source",...performance]} />
    <div className="grid gap-5 lg:grid-cols-2">
      <Table title={label("ignored")} rows={report.ignored} columns={["title","missed"]} />
      <Table title={label("categories")} rows={report.categories} columns={["label","total"]} />
    </div>
  </>;
  return <>
    {metrics(["readers", num(runs.readers), num(runs.visits) + " " + label("visits")],
      ["impressions", num(e.impressions), delta("impressions")], ["ctr", pct(e.matched, e.impressions), num(e.matched) + " " + label("matched")],
      ["cost", usd(ai.cost), label("estimate")])}
    {!runs.visits && <p className="rounded-xl bg-accent-soft p-4 text-sm text-accent-strong">{label("welcome")}</p>}
    <div className="grid gap-5 lg:grid-cols-[2fr_1fr]">
      <History rows={series} fields={["impressions","clicks","votes"]} title={label("activity")} />
      <section className={panel}>
        <h2 className="mb-5 font-display text-2xl">{label("journey")}</h2>
        {["delivered","impressions","clicks","votes","positive"].map(key => <div key={key} className="mb-4">
          <div className="mb-1 flex justify-between text-sm"><span>{label(key)}</span><strong>{num(e[key])}</strong></div>
          <div className="h-1.5 rounded-full bg-surface-2"><div className="h-full rounded-full bg-accent" style={{width: e.delivered ? e[key] / e.delivered * 100 + "%" : "0%"}} /></div>
        </div>)}
      </section>
    </div>
    {metrics(["generated", num(runs.generated)], ["rating", num(e.rating, 2), num(e.votes) + " " + label("votes")],
      ["sources", num(e.sources)], ["avg_ms", num(runs.avg_ms)])}
    <p className="text-xs leading-relaxed text-ink-2">{label("definition")}</p>
  </>;
}
