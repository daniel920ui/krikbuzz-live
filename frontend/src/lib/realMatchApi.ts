import { api } from "@/lib/api";
import type { Details, Insight, Snapshot, Summary } from "@/lib/realMatches";

export function fetchRealMatch(id: string, signal?: AbortSignal) {
  return api<Snapshot<Details>>(`/api/cricket/matches/${encodeURIComponent(id)}`, { signal });
}

export function fetchRealMatchInsight(id: string) {
  return api<Insight>(`/api/cricket/matches/${encodeURIComponent(id)}/insight`, {
    method: "POST",
    cache: "no-store",
  });
}

export type RealSummary = Snapshot<Summary>;
