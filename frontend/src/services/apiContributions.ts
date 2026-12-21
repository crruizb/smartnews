import { ApiContribution } from "../types";

let API_URL = "https://api.cristianruiz.dev/sn/api";
const isLocalhost =
  window.location.hostname === "localhost" ||
  window.location.hostname === "127.0.0.1";
if (isLocalhost) {
  API_URL = "http://localhost:8080/api";
}

const AUTH_URL = API_URL.replace(/\/api$/, "/auth");

/**
 * Logout is a top-level navigation (not a fetch): the backend clears the
 * httpOnly auth cookies in the response and redirects back to the app. Cookie
 * clearing on a navigation is as reliable as it is on login.
 */
export function getLogoutUrl() {
  return `${AUTH_URL}/logout`;
}

export async function getLatestContributions(
  pageParam: number,
  sourceFilter: string
) {
  const queryParams = new URLSearchParams();
  queryParams.append("page", pageParam.toString());
  if (sourceFilter) {
    queryParams.append("source", sourceFilter);
  }

  const res = await fetch(`${API_URL}/latest?${queryParams.toString()}`, {
    credentials: "include",
  });

  if (!res.ok) throw Error("Could fetch latest contributions");

  const { data } = await res.json();
  return data;
}

export async function getContribution(id: number): Promise<ApiContribution> {
  const res = await fetch(`${API_URL}/contributions?id=${id}`, {
    credentials: "include",
  });
  if (!res.ok) throw Error(`Could fetch contribution id ${id}`);

  return res.json();
}

export async function getRatedContributions(pageParam: number) {
  const queryParams = new URLSearchParams();
  queryParams.append("page", pageParam.toString());

  const res = await fetch(`${API_URL}/rated?${queryParams.toString()}`, {
    credentials: "include",
  });

  if (!res.ok) throw Error("Could fetch rated contributions");

  const data = await res.json();
  return data;
}

interface RecommendationPage {
  visit: string;
  content: ApiContribution[];
  generatedAt: string;
  pending: boolean;
}

export async function getRecommendations(pageParam: number): Promise<RecommendationPage> {
  const queryParams = new URLSearchParams();
  queryParams.append("page", pageParam.toString());

  const res = await fetch(`${API_URL}/recommendations?${queryParams.toString()}`, {
    credentials: "include",
  });

  if (!res.ok) throw Error("Could fetch recommendations");

  const data = await res.json();
  return data;
}

export async function getRecommendationReasons(
  generatedAt: string,
  signal: AbortSignal,
): Promise<{ pending: boolean; reasons: Record<number, string> }> {
  const params = new URLSearchParams({ generatedAt });
  const res = await fetch(`${API_URL}/recommendations/reasons?${params}`, {
    credentials: "include",
    signal,
  });
  if (!res.ok) throw Error("Could not fetch recommendation reasons");
  return res.json();
}

export async function searchContributions(query: string, pageParam: number) {
  const queryParams = new URLSearchParams();
  queryParams.append("q", query);
  queryParams.append("page", pageParam.toString());

  const res = await fetch(`${API_URL}/search?${queryParams.toString()}`, {
    credentials: "include",
  });

  if (!res.ok) throw Error("Could not search contributions");

  const data = await res.json();
  return data;
}

export async function voteContribution(id: number, rating: number, visit?: string) {
  const query = visit ? "?" + new URLSearchParams({ visit }) : "";
  const res = await fetch(`${API_URL}/contributions/${id}${query}`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
    },
    body: JSON.stringify(rating),
    credentials: "include",
  });

  if (!res.ok) throw Error(`Could not vote contribution id ${id}`);
}

export interface RecommendationEvent {
  visit: string;
  article: number;
  kind: "impression" | "click";
}

export async function sendRecommendationEvents(events: RecommendationEvent[]) {
  const res = await fetch(`${API_URL}/recommendations/events`, {
    method: "POST",
    credentials: "include",
    keepalive: true,
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(events),
  });
  if (!res.ok) throw Error("Could not save interactions");
}

export async function canViewAnalytics(): Promise<boolean> {
  const res = await fetch(`${API_URL}/admin/access`, { credentials: "include" });
  return res.ok && (await res.json()) === true;
}

type Counts = Record<string, number>;
export type ReportRow = Record<string, string | number | null>;
export interface Report {
  runs: Counts;
  previous: Counts;
  month: Counts;
  engagement: Counts;
  ai: Counts;
  storage: Counts;
  workers: Counts;
  series: ReportRow[];
  models: ReportRow[];
  breakdown: ReportRow[];
  feeds: ReportRow[];
  articles: ReportRow[];
  ignored: ReportRow[];
  categories: ReportRow[];
}

export async function getAnalytics(from: Date, to: Date, signal: AbortSignal): Promise<Report> {
  const params = new URLSearchParams({ from: from.toISOString(), to: to.toISOString() });
  const res = await fetch(`${API_URL}/admin/analytics?${params}`, {
    credentials: "include", cache: "no-store", signal,
  });
  if (!res.ok) throw Error([401, 403].includes(res.status) ? "denied" : "failed");
  return res.json();
}
