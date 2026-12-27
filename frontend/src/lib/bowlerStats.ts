export type BowlerDelivery = {
  legal?: boolean;
  runs?: number;
  wickets?: number;
  batsmanRuns?: number;
  bowler?: string;
};

export type BowlerFigures = {
  name: string;
  legalBalls: number;
  overs: string;
  runsConceded: number;
  wickets: number;
  economy: string;
};

/** Overs notation from legal deliveries: 11 -> "1.5". Matches MatchService.formatOvers. */
export function formatBowlerOvers(legalBalls: number): string {
  const safe = Math.max(0, Math.floor(legalBalls));
  return `${Math.floor(safe / 6)}.${safe % 6}`;
}

function deliveryRuns(delivery: BowlerDelivery): number {
  if (typeof delivery.runs === "number") return delivery.runs;
  return Number(delivery.batsmanRuns ?? 0);
}

function deliveryLegal(delivery: BowlerDelivery): boolean {
  return delivery.legal !== false;
}

type Running = { name: string; legalBalls: number; runsConceded: number; wickets: number };

function toFigures(running: Running): BowlerFigures {
  const completedOvers = running.legalBalls / 6;
  const economy = completedOvers === 0 ? "0.00" : (running.runsConceded / completedOvers).toFixed(2);
  return {
    name: running.name,
    legalBalls: running.legalBalls,
    overs: formatBowlerOvers(running.legalBalls),
    runsConceded: running.runsConceded,
    wickets: running.wickets,
    economy,
  };
}

/**
 * Figures of every bowler who has bowled, in order of first appearance, aggregated from the
 * supplied current-cycle deliveries. Mirrors MatchService.getScorecard:
 * - overs count legal deliveries only;
 * - runs conceded are the total runs of the bowler's deliveries (wides/no-balls are charged to him);
 * - wickets are his dismissals, and only on a legal delivery (a wicket off a wide/no-ball is not
 *   credited to the bowler);
 * - economy is runs conceded per over.
 *
 * Each bowler keeps an independent running total, so a change of bowler never resets or transfers
 * another bowler's figures. Every value comes from persisted delivery rows, never invented.
 */
export function aggregateBowlers(cycleBalls: BowlerDelivery[]): BowlerFigures[] {
  const byName = new Map<string, Running>();
  for (const delivery of cycleBalls) {
    const name = (delivery.bowler ?? "").trim();
    if (!name) continue;
    let running = byName.get(name);
    if (!running) {
      running = { name, legalBalls: 0, runsConceded: 0, wickets: 0 };
      byName.set(name, running);
    }
    const legal = deliveryLegal(delivery);
    if (legal) running.legalBalls++;
    running.runsConceded += deliveryRuns(delivery);
    if (legal) running.wickets += Number(delivery.wickets ?? 0);
  }
  return Array.from(byName.values(), toFigures);
}

/**
 * Figures of the bowler who delivered the most recent bowl of the supplied current-cycle
 * deliveries (the last bowler to have bowled).
 */
export function currentBowlerFigures(cycleBalls: BowlerDelivery[]): BowlerFigures | null {
  const bowlers = aggregateBowlers(cycleBalls);
  if (bowlers.length === 0) return null;
  return bowlers[bowlers.length - 1];
}
