import { useQuery } from "@tanstack/react-query";
import { getAnalytics } from "../../services/apiContributions";

export const day = 86_400_000;

export function useAnalytics(period: number, start: string, end: string) {
  const from = Date.parse(start);
  const until = Date.parse(end) + day;
  const valid = period !== 0 || (until > from && until - from <= 90 * day);
  const query = useQuery({
    queryKey: ["analytics", period, start, end],
    queryFn: ({ signal }) => {
      const now = Date.now();
      return getAnalytics(
        new Date(period ? now - period * day : from),
        new Date(period ? now : until),
        signal,
      );
    },
    enabled: valid,
    retry: false,
    gcTime: 0,
    refetchInterval: 60_000,
  });
  return { ...query, valid };
}
