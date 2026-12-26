import type { Details, Snapshot, Summary } from "@/lib/realMatches";

export function isRealSnapshot<T>(snapshot: Snapshot<T> | null | undefined, expectedId?: string) {
  if (!snapshot || typeof snapshot.syncedAt !== "string" || typeof snapshot.stale !== "boolean") return false;
  const summary = "match" in (snapshot.data as object)
    ? (snapshot.data as Details).match
    : (snapshot.data as Summary);
  if (summary?.mode !== "REAL_MATCH") return false;
  if (expectedId !== undefined && summary.id !== expectedId) return false;
  return Number.isFinite(Date.parse(snapshot.syncedAt));
}

export function isNewerSnapshot(incomingSyncedAt: string, currentSyncedAt: string) {
  return Date.parse(incomingSyncedAt) > Date.parse(currentSyncedAt);
}

export function applyRealScore(
  current: Snapshot<Details>,
  incoming: Snapshot<Summary>,
  expectedId: string,
) {
  if (!isRealSnapshot({ data: incoming.data, syncedAt: incoming.syncedAt, stale: incoming.stale }, expectedId)) return current;
  if (current.data.match.id !== expectedId || incoming.data.id !== expectedId) return current;
  if (!isNewerSnapshot(incoming.syncedAt, current.syncedAt)) return current;
  return {
    data: { ...current.data, match: incoming.data },
    syncedAt: incoming.syncedAt,
    stale: incoming.stale,
  };
}

export function applyRealDetail(current: Snapshot<Details>, incoming: Snapshot<Details>, expectedId: string) {
  if (!isRealSnapshot(incoming, expectedId)) return current;
  if (!isNewerSnapshot(incoming.syncedAt, current.syncedAt)) return current;
  return incoming;
}
