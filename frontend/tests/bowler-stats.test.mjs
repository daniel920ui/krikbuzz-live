import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { stripTypeScriptTypes } from "node:module";
import { test } from "node:test";
import vm from "node:vm";

async function loadBowlerStats() {
  const source = stripTypeScriptTypes(
    readFileSync(new URL("../src/lib/bowlerStats.ts", import.meta.url), "utf8"),
    { mode: "strip" },
  );
  const context = vm.createContext({ console });
  const module = new vm.SourceTextModule(source, { context, identifier: "bowlerStats.ts" });
  await module.link(() => { throw new Error("bowlerStats.ts must have no runtime imports"); });
  await module.evaluate();
  return module.namespace;
}

function delivery(seq, bowler, runs, opts = {}) {
  return {
    seq,
    bowler,
    runs,
    wickets: opts.wicket ? 1 : 0,
    legal: opts.legal ?? true,
    batsmanRuns: runs,
  };
}

test("no deliveries means no current bowler", async () => {
  const { currentBowlerFigures } = await loadBowlerStats();
  assert.equal(currentBowlerFigures([]), null);
});

test("a blank bowler name yields no figures", async () => {
  const { currentBowlerFigures } = await loadBowlerStats();
  assert.equal(currentBowlerFigures([delivery(1, "  ", 1)]), null);
});

test("aggregates overs, runs conceded, wickets and economy from persisted deliveries", async () => {
  const { currentBowlerFigures } = await loadBowlerStats();
  const figures = currentBowlerFigures([
    delivery(1, "P. Cummins", 0),
    delivery(2, "P. Cummins", 1),
    delivery(3, "P. Cummins", 1, { legal: false }), // wide: charged to the bowler, not a legal ball
    delivery(4, "P. Cummins", 0, { wicket: true }),
    delivery(5, "P. Cummins", 4),
    delivery(6, "P. Cummins", 2),
  ]);
  assert.equal(figures.name, "P. Cummins");
  assert.equal(figures.legalBalls, 5);
  assert.equal(figures.overs, "0.5");
  assert.equal(figures.runsConceded, 8);
  assert.equal(figures.wickets, 1);
  assert.equal(figures.economy, "9.60", "8 runs from 5 legal balls is 9.60 per over");
});

test("a completed over reads as 1.0 and economy is runs per over", async () => {
  const { currentBowlerFigures } = await loadBowlerStats();
  const figures = currentBowlerFigures([
    delivery(1, "J. Bumrah", 1),
    delivery(2, "J. Bumrah", 0),
    delivery(3, "J. Bumrah", 4),
    delivery(4, "J. Bumrah", 0),
    delivery(5, "J. Bumrah", 1),
    delivery(6, "J. Bumrah", 0),
  ]);
  assert.equal(figures.overs, "1.0");
  assert.equal(figures.runsConceded, 6);
  assert.equal(figures.economy, "6.00");
});

test("only the latest bowler's deliveries count, even when another bowler bowled earlier", async () => {
  const { currentBowlerFigures } = await loadBowlerStats();
  const figures = currentBowlerFigures([
    delivery(1, "M. Starc", 4),
    delivery(2, "M. Starc", 6),
    delivery(3, "P. Cummins", 1),
    delivery(4, "P. Cummins", 6),
  ]);
  assert.equal(figures.name, "P. Cummins", "the bowler of the latest delivery is the current bowler");
  assert.equal(figures.legalBalls, 2);
  assert.equal(figures.overs, "0.2");
  assert.equal(figures.runsConceded, 7, "runs conceded by other bowlers must not leak in");
  assert.equal(figures.wickets, 0);
  assert.equal(figures.economy, "21.00");
});

test("extras only give zero overs but still count runs conceded", async () => {
  const { currentBowlerFigures } = await loadBowlerStats();
  const figures = currentBowlerFigures([
    delivery(1, "A. Zampa", 1, { legal: false }),
    delivery(2, "A. Zampa", 1, { legal: false }),
  ]);
  assert.equal(figures.legalBalls, 0);
  assert.equal(figures.overs, "0.0");
  assert.equal(figures.runsConceded, 2);
  assert.equal(figures.economy, "0.00", "no legal ball means no economy rate yet");
});

test("overs formatting matches MatchService.formatOvers", async () => {
  const { formatBowlerOvers } = await loadBowlerStats();
  assert.equal(formatBowlerOvers(0), "0.0");
  assert.equal(formatBowlerOvers(5), "0.5");
  assert.equal(formatBowlerOvers(6), "1.0");
  assert.equal(formatBowlerOvers(11), "1.5");
  assert.equal(formatBowlerOvers(12), "2.0");
  assert.equal(formatBowlerOvers(120), "20.0");
});
test("API/WebSocket delivery payloads produce the figures the scorecard bowler row shows", async () => {
  const { currentBowlerFigures } = await loadBowlerStats();
  // Shape exactly as GET /api/matches/demo/balls and the WebSocket "ball" frame send it.
  const payload = (seq, over, ball, runs, wickets, legal, batsman, bowler, batsmanRuns) => ({
    type: "ball", seq, matchId: "demo", innings: 1, over, ball, runs, wickets,
    commentary: "delivery", commentarySource: "FALLBACK", legal, batsman, bowler, batsmanRuns,
  });
  const cycle = [
    payload(10, 1, 1, 1, 0, true, "S. Gill", "M. Starc", 1),
    payload(11, 1, 1, 1, 0, false, "S. Gill", "M. Starc", 0), // wide: charged to the bowler, not a legal ball
    payload(12, 1, 2, 0, 1, true, "S. Gill", "M. Starc", 0),
    payload(13, 1, 3, 0, 0, true, "V. Kohli", "M. Starc", 0),
  ];
  const figures = currentBowlerFigures(cycle);
  assert.equal(figures.name, "M. Starc");
  assert.equal(figures.legalBalls, 3, "the wide is not a legal ball");
  assert.equal(figures.overs, "0.3");
  assert.equal(figures.runsConceded, 2, "the wide's run is charged to the bowler");
  assert.equal(figures.wickets, 1);
  assert.equal(figures.economy, "4.00");

  const withNextBowler = [...cycle, payload(14, 1, 4, 6, 0, true, "V. Kohli", "P. Cummins", 6)];
  const latest = currentBowlerFigures(withNextBowler);
  assert.equal(latest.name, "P. Cummins", "the bowler of the latest delivery is the current bowler");
  assert.equal(latest.overs, "0.1");
  assert.equal(latest.runsConceded, 6, "the previous bowler's runs do not leak in");
  assert.equal(latest.wickets, 0);
  assert.equal(latest.economy, "36.00");
});

test("the scorecard bowler row renders the live figures instead of hardcoded dashes", () => {
  const page = readFileSync(new URL("../src/app/page.tsx", import.meta.url), "utf8");
  assert.ok(page.includes('import { aggregateBowlers, currentBowlerFigures } from "@/lib/bowlerStats"'));
  assert.ok(page.includes("currentBowlerFigures(cycleBalls)"));
  assert.ok(page.includes("aggregateBowlers(cycleBalls)"));
  for (const field of ["overs", "runsConceded", "wickets", "economy"]) {
    assert.ok(page.includes(`bowlerFigures?.${field}`), `the bowler row renders ${field}`);
  }
  assert.ok(page.includes('className="batsman-row bowler-row"'));
  assert.ok(page.includes('data-testid="bowler-row"'));
  assert.ok(
    !page.includes("<div>Bowler: {bowler}</div><div>—</div><div>—</div><div>—</div><div>—</div><div>—</div>"),
    "no hardcoded missing-stat dashes remain in the bowler row",
  );
});
test("multiple bowlers keep independent figures and a bowler change after an over preserves the previous bowler", async () => {
  const { aggregateBowlers, currentBowlerFigures } = await loadBowlerStats();
  const over0 = [
    delivery(1, "M. Starc", 1),
    delivery(2, "M. Starc", 0),
    delivery(3, "M. Starc", 4),
    delivery(4, "M. Starc", 0),
    delivery(5, "M. Starc", 1, { legal: false }), // wide
    delivery(6, "M. Starc", 0),
    delivery(7, "M. Starc", 2),
  ];
  const over1 = [
    delivery(8, "P. Cummins", 3),
    delivery(9, "P. Cummins", 0, { wicket: true }),
    delivery(10, "P. Cummins", 6),
  ];
  const bowlers = aggregateBowlers([...over0, ...over1]);
  assert.equal(bowlers.length, 2, "both bowlers who have bowled are listed");
  assert.deepEqual([...bowlers].map(b => b.name), ["M. Starc", "P. Cummins"], "listed in order of appearance");

  const starc = bowlers[0];
  assert.equal(starc.legalBalls, 6, "the wide is not a legal ball for the bowler");
  assert.equal(starc.overs, "1.0");
  assert.equal(starc.runsConceded, 8);
  assert.equal(starc.wickets, 0, "the next bowler's wicket is not credited to the previous bowler");
  assert.equal(starc.economy, "8.00", "1 completed over, 8 runs conceded");

  const cummins = bowlers[1];
  assert.equal(cummins.legalBalls, 3);
  assert.equal(cummins.overs, "0.3");
  assert.equal(cummins.runsConceded, 9, "the previous bowler's runs do not leak in");
  assert.equal(cummins.wickets, 1);
  assert.equal(cummins.economy, "18.00");

  assert.equal(currentBowlerFigures([...over0, ...over1]).name, "P. Cummins",
    "the bowler of the latest delivery is the current bowler");
});

test("a wicket taken off a wide or no-ball is not credited to the bowler", async () => {
  const { aggregateBowlers } = await loadBowlerStats();
  const bowlers = aggregateBowlers([
    delivery(1, "J. Bumrah", 0),
    delivery(2, "J. Bumrah", 1, { legal: false, wicket: true }), // no-ball dismissal
    delivery(3, "J. Bumrah", 1, { legal: false, wicket: true }), // wide dismissal
    delivery(4, "J. Bumrah", 2, { wicket: true }),               // legal delivery wicket
  ]);
  assert.equal(bowlers.length, 1);
  assert.equal(bowlers[0].legalBalls, 2, "only legal deliveries count as balls bowled");
  assert.equal(bowlers[0].runsConceded, 4, "wides and no-balls are charged to the bowler");
  assert.equal(bowlers[0].wickets, 1, "only the legal-delivery wicket is the bowler's");
});

test("the scorecard lists every bowler who has bowled", () => {
  const page = readFileSync(new URL("../src/app/page.tsx", import.meta.url), "utf8");
  assert.ok(page.includes("bowlingFigures.map("), "the scorecard renders a row per bowler");
  assert.ok(page.includes("data-testid={isCurrent?\"bowler-row\":`bowler-row-${i}`}"),
    "every bowler is rendered, with the current bowler keeping the bowler-row test id");
});
