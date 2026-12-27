/**
 * Live delivery feed helpers for the demo scoreboard.
 *
 * The scoreboard is a pure function of the persisted deliveries: the WebSocket and the REST
 * replay both feed the same list, and a delivery is counted exactly once no matter how many
 * times the server (or a reconnect replay) sends it.
 */

export type LiveDelivery = {
  seq: number;
  innings: number;
  over: number;
  ball: number;
  runs: number;
  wickets: number;
  legal?: boolean;
  batsman?: string;
  bowler?: string;
  batsmanRuns?: number;
  commentary?: string;
  commentarySource?: string;
};

export type InningsScore = { runs: number; wickets: number; legalBalls: number };

/**
 * Deliveries kept in memory. Larger than a full 20-over innings cycle including extras, so the
 * current cycle is never truncated mid-replay (which would corrupt the strike reducer).
 */
export const MAX_DELIVERIES = 600;

/** Commentary can be upgraded (FALLBACK -> GEMINI) on an already-counted delivery. */
function mergeCommentary(existing: LiveDelivery, incoming: LiveDelivery): LiveDelivery | null {
  if (typeof incoming.commentary !== "string" || !incoming.commentary.trim()) return null;
  if (existing.commentarySource === "GEMINI" && incoming.commentarySource !== "GEMINI") return null;
  if (existing.commentary === incoming.commentary && existing.commentarySource === incoming.commentarySource) return null;
  return {
    ...existing,
    commentary: incoming.commentary,
    commentarySource: incoming.commentarySource ?? existing.commentarySource,
  };
}

/**
 * Adds a delivery to the feed, keeping it ordered by seq and counted exactly once.
 * A frame for a delivery already in the feed never re-adds its runs or wickets: only its
 * commentary may be upgraded. Returns the same array reference when nothing changed.
 */
export function mergeDelivery(
  current: LiveDelivery[],
  incoming: LiveDelivery,
  max: number = MAX_DELIVERIES,
): LiveDelivery[] {
  if (!Number.isFinite(incoming?.seq)) return current;
  const index = current.findIndex(existing => existing.seq === incoming.seq);
  if (index >= 0) {
    const upgraded = mergeCommentary(current[index], incoming);
    if (!upgraded) return current;
    const next = current.slice();
    next[index] = upgraded;
    return next;
  }
  const next = [...current, incoming].sort((a, b) => a.seq - b.seq);
  return next.length > max ? next.slice(next.length - max) : next;
}

/**
 * Totals of a delivery list. Mirrors MatchService.getScorecard: every delivery adds its total
 * runs, a legal delivery advances the over count, and a wicket ball adds a wicket.
 */
export function scoreFromDeliveries(deliveries: LiveDelivery[]): InningsScore {
  let runs = 0;
  let wickets = 0;
  let legalBalls = 0;
  for (const delivery of deliveries) {
    runs += Number(delivery.runs ?? 0);
    wickets += Number(delivery.wickets ?? 0);
    if (delivery.legal !== false) legalBalls++;
  }
  return { runs, wickets, legalBalls };
}
