import type { Snapshot, Summary } from "@/lib/realMatches";
import { api } from "@/lib/api";

const LIST_TTL_MS = 15000;
const MAX_STALE_MS = 5 * 60 * 1000;
type Cached = { value: Snapshot<Summary>[]; savedAt: number };
let cache: Cached | null = null;
let pending: Promise<Snapshot<Summary>[]> | null = null;

export function cachedRealMatches(): Cached | null {
  if (!cache || Date.now() - cache.savedAt > MAX_STALE_MS) return null;
  return cache;
}

export function clearRealMatchesCache() {
  cache = null;
  pending = null;
}

export function loadRealMatches(force = false): Promise<Snapshot<Summary>[]> {
  if (!force && cache && Date.now() - cache.savedAt < LIST_TTL_MS) return Promise.resolve(cache.value);
  if (pending && !force) return pending;
  const request = api<Snapshot<Summary>[]>("/api/cricket/matches").then(value => {
    cache = { value, savedAt: Date.now() };
    return value;
  }).finally(() => {
    if (pending === request) pending = null;
  });
  pending = request;
  return request;
}

export function mergeRealMatchList(current: Snapshot<Summary>[], incoming: Snapshot<Summary>) {
  let changed = false;
  const list = current.map(row => {
    if (row.data.id !== incoming.data.id || row.data.mode !== "REAL_MATCH" || incoming.data.mode !== "REAL_MATCH") return row;
    if (Date.parse(incoming.syncedAt) <= Date.parse(row.syncedAt)) return row;
    changed = true;
    return incoming;
  });
  return { list, changed };
}
