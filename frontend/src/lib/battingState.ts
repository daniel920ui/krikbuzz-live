export type BallLike = {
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
};

export type BatsmanStatus = "OUT" | "BATTING" | "NOT OUT";

export type BatsmanStats = {
  name: string;
  runs: number;
  balls: number;
  fours: number;
  sixes: number;
  strikeRate: string;
  striker: boolean;
  out: boolean;
  /** True once at least one persisted delivery of the cycle has been credited to this batsman. */
  batted: boolean;
  status: BatsmanStatus;
};

export type BattingState = {
  striker: BatsmanStats | null;
  nonStriker: BatsmanStats | null;
  batters: BatsmanStats[];
};

type Internal = { name: string; runs: number; balls: number; fours: number; sixes: number; out: boolean; batted: boolean };

const NAMED_CHAR_REFERENCES: Record<string, string> = {
  amp: "&", apos: "'", quot: "\"", lt: "<", gt: ">", nbsp: " ",
  ndash: "–", mdash: "—", hellip: "…",
};

const CHAR_REFERENCE = /&(?:#x([0-9a-f]+)|#(\d+)|([a-z][a-z0-9]*));/gi;

function decodeCharReference(hex: string | undefined, decimal: string | undefined, name: string | undefined, original: string): string {
  const codePoint = hex !== undefined ? parseInt(hex, 16) : decimal !== undefined ? parseInt(decimal, 10) : Number.NaN;
  if (Number.isFinite(codePoint) && codePoint >= 0 && codePoint <= 0x10ffff) return String.fromCodePoint(codePoint);
  const named = name !== undefined ? NAMED_CHAR_REFERENCES[name.toLowerCase()] : undefined;
  return named ?? original;
}

/**
 * Plain-text player name. Names that reach the app HTML-entity encoded and with the Markdown
 * escaping an earlier card renderer baked into them (`R. Sharm&#x61;**&#x20;\***`) are decoded
 * back to their real value. Only text is produced: markup is never interpreted as HTML, and the
 * striker marker stays a separate React element rather than being part of the name.
 */
export function normalizePlayerName(raw: string | null | undefined): string {
  if (typeof raw !== "string") return "";
  let text = raw;
  for (let pass = 0; pass < 3; pass++) {
    const decoded = text.replace(CHAR_REFERENCE, (match, hex, decimal, name) =>
      decodeCharReference(hex, decimal, name, match));
    if (decoded === text) break;
    text = decoded;
  }
  // Markdown escapes and emphasis markers are rendering artefacts, not part of a name.
  text = text.replace(/\\([\\`*_{}()[\]<>#+\-.!|])/g, "$1");
  text = text.replace(/[*_`~]/g, "");
  return text.replace(/\s+/g, " ").trim();
}

/**
 * Pure strike-rotation reducer mirroring the backend BattingState rules:
 * - the opening pair starts at the crease;
 * - odd batsman runs rotate the strike;
 * - a completed over (six legal deliveries) rotates the strike;
 * - a wicket replaces only the dismissed batsman with the next in the order.
 *
 * Statistics are taken only from the persisted deliverables (no invented numbers).
 */
export function deriveBattingState(balls: BallLike[], battingOrder: string[]): BattingState {
  // Order and delivery names are matched on their plain-text form so an entity-encoded legacy
  // delivery still credits the real batsman instead of creating a duplicate entry.
  const order = battingOrder.map(name => normalizePlayerName(name)).filter(name => name.length > 0);
  const index = new Map<string, number>();
  order.forEach((n, i) => index.set(n, i));

  const batters: Internal[] = order.map(name => ({ name, runs: 0, balls: 0, fours: 0, sixes: 0, out: false, batted: false }));
  const ensure = (name: string) => {
    if (!index.has(name)) { index.set(name, order.length); order.push(name); batters.push({ name, runs: 0, balls: 0, fours: 0, sixes: 0, out: false, batted: false }); }
    return batters[index.get(name)!];
  };

  let strikerIdx = 0;
  let nonStrikerIdx = order.length > 1 ? 1 : -1;
  let nextBatsman = 2;
  let legalInOver = 0;

  const swapStrike = () => {
    if (strikerIdx < 0 || nonStrikerIdx < 0) return;
    const t = strikerIdx; strikerIdx = nonStrikerIdx; nonStrikerIdx = t;
  };

  const takeNext = (): number => {
    while (nextBatsman < order.length) {
      const idx = nextBatsman++;
      if (idx !== strikerIdx && idx !== nonStrikerIdx) return idx;
    }
    return -1;
  };

  for (const b of balls) {
    const name = normalizePlayerName(b.batsman);
    if (!name) continue;
    ensure(name);
    const batterIdx = index.get(name)!;
    const st = batters[batterIdx];
    const br = Number(b.batsmanRuns ?? 0);
    const legal = b.legal !== false;
    const wicket = Number(b.wickets ?? 0) > 0 || (b as { wicket?: boolean }).wicket === true;

    st.batted = true;
    st.runs += br;
    if (legal) st.balls++;
    if (br === 4) st.fours++;
    if (br === 6) st.sixes++;

    // Legacy cycles may have persisted a batsman who is not one of the two at the crease.
    // A dismissed batsman is never put back at the crease.
    if (batterIdx !== strikerIdx && batterIdx !== nonStrikerIdx && !st.out) strikerIdx = batterIdx;
    const onStrike = batterIdx === strikerIdx;
    // Only a batsman who is still in can be dismissed: legacy cycles repeated wicket balls for an
    // already dismissed batsman, and those must not consume the rest of the batting order.
    const dismissal = wicket && !st.out;

    if (dismissal) {
      st.out = true;
      const incoming = takeNext();
      // Vacated end stays vacant (-1) when the order is exhausted, so the two crease positions
      // can never collapse onto the same batsman.
      if (onStrike) strikerIdx = incoming;
      else nonStrikerIdx = incoming;
      if (legal) legalInOver++;
    } else {
      if (onStrike && br % 2 === 1) swapStrike();
      if (legal) legalInOver++;
    }

    if (legal && legalInOver === 6) {
      legalInOver = 0;
      swapStrike();
    }
  }

  // Once an end is vacant the batting order is exhausted and the innings is over, so the
  // surviving batsman is NOT OUT rather than still batting.
  const inningsOver = strikerIdx < 0 || nonStrikerIdx < 0;
  const statusOf = (idx: number, out: boolean): BatsmanStatus => {
    if (out) return "OUT";
    const atCrease = idx === strikerIdx || idx === nonStrikerIdx;
    return atCrease && !inningsOver ? "BATTING" : "NOT OUT";
  };

  const toStats = (idx: number, isStriker: boolean): BatsmanStats => {
    const b = batters[idx];
    return {
      name: b.name,
      runs: b.runs,
      balls: b.balls,
      fours: b.fours,
      sixes: b.sixes,
      strikeRate: b.balls === 0 ? "0.0" : ((b.runs * 100) / b.balls).toFixed(1),
      striker: isStriker,
      out: b.out,
      batted: b.batted,
      status: statusOf(idx, b.out),
    };
  };

  return {
    striker: strikerIdx >= 0 && strikerIdx < batters.length ? toStats(strikerIdx, true) : null,
    nonStriker: nonStrikerIdx >= 0 && nonStrikerIdx < batters.length ? toStats(nonStrikerIdx, false) : null,
    batters: batters.map((_, i) => toStats(i, i === strikerIdx)),
  };
}

/** Only the current innings' deliveries from the latest contiguous seq block. */
export function currentCycleBalls(balls: BallLike[], innings: number): BallLike[] {
  const list = balls.filter(b => b.innings === innings).sort((a, b) => a.seq - b.seq);
  if (list.length === 0) return [];
  let start = list.length - 1;
  let prev = list[start].seq;
  for (let i = start - 1; i >= 0; i--) {
    if (prev - list[i].seq > 1) break;
    start = i;
    prev = list[i].seq;
  }
  return list.slice(start);
}

/**
 * Deliveries of the over in progress: the current innings cycle (latest contiguous seq block)
 * narrowed to the over of its newest delivery. Earlier overs and earlier demo cycles are
 * excluded. Extras carry the over number of the over they belong to (the simulator derives the
 * over from legal deliveries only), so they stay with their over.
 */
export function currentOverBalls(balls: BallLike[], innings: number): BallLike[] {
  const cycle = currentCycleBalls(balls, innings);
  if (cycle.length === 0) return [];
  const currentOver = cycle[cycle.length - 1].over;
  return cycle.filter(b => b.over === currentOver);
}

// Full elevens (positions 1-11), matching the backend BattingOrder.
export const DEMO_BATTING_ORDERS: Record<string, string[]> = {
  India: ["R. Sharma", "S. Gill", "V. Kohli", "S. Iyer", "K. Rahul", "H. Pandya", "R. Pant", "R. Jadeja", "K. Yadav", "J. Bumrah", "M. Shami"],
  Australia: ["D. Warner", "T. Head", "M. Marsh", "S. Smith", "G. Maxwell", "M. Wade", "M. Stoinis", "P. Cummins", "M. Starc", "A. Zampa", "J. Hazlewood"],
};

export function battingOrderForTeam(team: string | undefined): string[] {
  if (!team) return ["R. Sharma"];
  return DEMO_BATTING_ORDERS[team] ?? ["R. Sharma"];
}
