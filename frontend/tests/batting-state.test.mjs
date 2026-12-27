import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { stripTypeScriptTypes } from "node:module";
import { test } from "node:test";
import vm from "node:vm";

async function loadBattingState() {
  const source = stripTypeScriptTypes(
    readFileSync(new URL("../src/lib/battingState.ts", import.meta.url), "utf8"),
    { mode: "strip" },
  );
  const context = vm.createContext({ console });
  const module = new vm.SourceTextModule(source, { context, identifier: "battingState.ts" });
  await module.link(() => { throw new Error("battingState.ts must have no runtime imports"); });
  await module.evaluate();
  return module.namespace;
}

const ORDER = ["A. One", "B. Two", "C. Three", "D. Four", "E. Five", "F. Six"];

let seq = 0;
function ball(batsman, batsmanRuns, opts = {}) {
  seq++;
  return {
    seq: opts.seq ?? seq,
    innings: 1,
    over: opts.over ?? Math.floor((seq - 1) / 6),
    ball: opts.ball ?? ((seq - 1) % 6) + 1,
    runs: batsmanRuns + (opts.extras ?? 0),
    wickets: opts.wicket ? 1 : 0,
    legal: opts.legal ?? true,
    batsman,
    batsmanRuns,
  };
}

test("opening pair: first batsman is striker, second is non-striker", async () => {
  const { deriveBattingState } = await loadBattingState();
  const state = deriveBattingState([], ORDER);
  assert.equal(state.striker.name, "A. One");
  assert.equal(state.nonStriker.name, "B. Two");
  assert.equal(state.striker.striker, true);
  assert.equal(state.nonStriker.striker, false);
});

test("each batsman shows name, runs, balls, fours, sixes and strike rate", async () => {
  const { deriveBattingState } = await loadBattingState();
  seq = 0;
  // Over: A. One takes a single (rotates to B. Two), then B. Two faces the rest of the over.
  const balls = [
    ball("A. One", 1),
    ball("B. Two", 0),
    ball("B. Two", 4),
    ball("B. Two", 0),
    ball("B. Two", 6),
    ball("B. Two", 2),
  ];
  const state = deriveBattingState(balls, ORDER);
  // End of over rotates strike back to A. One.
  assert.equal(state.striker.name, "A. One");
  assert.equal(state.nonStriker.name, "B. Two");

  const one = state.batters.find(b => b.name === "A. One");
  assert.equal(one.runs, 1);
  assert.equal(one.balls, 1);
  assert.equal(one.fours, 0);
  assert.equal(one.sixes, 0);
  assert.equal(one.strikeRate, "100.0");

  const two = state.batters.find(b => b.name === "B. Two");
  assert.equal(two.runs, 12);
  assert.equal(two.balls, 5);
  assert.equal(two.fours, 1);
  assert.equal(two.sixes, 1);
  assert.equal(two.strikeRate, "240.0");
});

test("odd runs rotate strike; even runs do not", async () => {
  const { deriveBattingState } = await loadBattingState();
  seq = 0;
  const single = deriveBattingState([ball("A. One", 1)], ORDER);
  assert.equal(single.striker.name, "B. Two");
  assert.equal(single.nonStriker.name, "A. One");

  seq = 0;
  const two = deriveBattingState([ball("A. One", 2)], ORDER);
  assert.equal(two.striker.name, "A. One");
  assert.equal(two.nonStriker.name, "B. Two");
});

test("end of over rotates strike after six legal deliveries", async () => {
  const { deriveBattingState } = await loadBattingState();
  seq = 0;
  const balls = Array.from({ length: 6 }, () => ball("A. One", 0));
  const state = deriveBattingState(balls, ORDER);
  assert.equal(state.striker.name, "B. Two");
  assert.equal(state.nonStriker.name, "A. One");
});

test("wicket replaces only the dismissed batsman with the incoming batsman", async () => {
  const { deriveBattingState } = await loadBattingState();
  seq = 0;
  const state = deriveBattingState([ball("A. One", 0, { wicket: true })], ORDER);
  assert.equal(state.striker.name, "C. Three");
  assert.equal(state.nonStriker.name, "B. Two", "the non-striker must not change on a wicket");
  const one = state.batters.find(b => b.name === "A. One");
  assert.equal(one.out, true);
  const two = state.batters.find(b => b.name === "B. Two");
  assert.equal(two.out, false);
});

test("incoming batsman accumulates his own persisted stats", async () => {
  const { deriveBattingState } = await loadBattingState();
  seq = 0;
  const state = deriveBattingState([
    ball("A. One", 0, { wicket: true }),
    ball("C. Three", 4),
  ], ORDER);
  const three = state.batters.find(b => b.name === "C. Three");
  assert.equal(three.runs, 4);
  assert.equal(three.balls, 1);
  assert.equal(three.fours, 1);
  assert.equal(state.striker.name, "C. Three");
  assert.equal(state.nonStriker.name, "B. Two");
});

test("statistics come only from persisted deliveries, never invented", async () => {
  const { deriveBattingState } = await loadBattingState();
  seq = 0;
  const state = deriveBattingState([ball("A. One", 4), ball("A. One", 6)], ORDER);
  const two = state.batters.find(b => b.name === "B. Two");
  assert.equal(two.runs, 0);
  assert.equal(two.balls, 0);
  assert.equal(two.strikeRate, "0.0");
});

test("currentCycleBalls isolates the latest contiguous innings seq block", async () => {
  const { currentCycleBalls } = await loadBattingState();
  const balls = [
    { seq: 1, innings: 1, over: 0, ball: 1, runs: 4, wickets: 0, legal: true, batsman: "Old", batsmanRuns: 4 },
    { seq: 50, innings: 1, over: 0, ball: 1, runs: 1, wickets: 0, legal: true, batsman: "A. One", batsmanRuns: 1 },
    { seq: 51, innings: 1, over: 0, ball: 2, runs: 0, wickets: 0, legal: true, batsman: "B. Two", batsmanRuns: 0 },
  ];
  const cycle = currentCycleBalls(balls, 1);
  assert.deepEqual(Array.from(cycle, b => b.seq), [50, 51]);
});

test("batting order is provided for both demo teams without hardcoded stats", async () => {
  const { battingOrderForTeam } = await loadBattingState();
  const india = [...battingOrderForTeam("India")];
  assert.deepEqual(india.slice(0, 6), ["R. Sharma", "S. Gill", "V. Kohli", "S. Iyer", "K. Rahul", "H. Pandya"]);
  assert.equal(india.length, 11, "A T20 batting order has eleven batsmen");
  assert.equal(new Set(india).size, 11, "No duplicate names in the batting order");

  const australia = [...battingOrderForTeam("Australia")];
  assert.deepEqual(australia.slice(0, 6), ["D. Warner", "T. Head", "M. Marsh", "S. Smith", "G. Maxwell", "M. Wade"]);
  assert.equal(australia.length, 11, "A T20 batting order has eleven batsmen");
  assert.equal(new Set(australia).size, 11, "No duplicate names in the batting order");

  assert.deepEqual([...battingOrderForTeam("Unknown")], ["R. Sharma"]);
});

test("striker and non-striker are never the same batsman", async () => {
  const { deriveBattingState, battingOrderForTeam } = await loadBattingState();
  const order = battingOrderForTeam("India");
  seq = 0;
  // Wickets fall to whichever batsman is actually on strike, ten times (all out).
  const balls = [];
  for (let i = 0; i < 10; i++) {
    const before = deriveBattingState(balls, order);
    assert.ok(before.striker, `a striker is on strike before wicket ${i + 1}`);
    balls.push({ seq: i + 1, innings: 1, over: 0, ball: 1, runs: 0, wickets: 1, legal: true, batsman: before.striker.name, batsmanRuns: 0 });
    const state = deriveBattingState(balls, order);
    if (state.striker && state.nonStriker) {
      assert.notEqual(state.striker.name, state.nonStriker.name, `striker and non-striker must differ after wicket ${i + 1}`);
    }
  }
  const afterAllOut = deriveBattingState(balls, order);
  assert.equal(afterAllOut.striker, null, "the vacated striker end has no batsman once the order is exhausted");
  assert.ok(afterAllOut.nonStriker, "the surviving batsman remains at the other end");
  assert.equal(afterAllOut.nonStriker.out, false, "the surviving non-striker is not out");
  assert.equal(afterAllOut.batters.filter(b => !b.out).length, 1, "exactly one batsman is not out");
});

test("repeat wicket balls for an already dismissed batsman do not consume the order", async () => {
  const { deriveBattingState } = await loadBattingState();
  const order = ["A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K"];
  const wkt = (i) => ({ seq: i, innings: 1, over: 0, ball: i, runs: 0, wickets: 1, legal: true, batsman: "A", batsmanRuns: 0 });
  // Legacy pre-fix cycle: the same dismissal was persisted several times.
  const state = deriveBattingState([wkt(1), wkt(2), wkt(3), wkt(4)], order);
  assert.equal(state.batters.find(b => b.name === "A").out, true);
  assert.equal(state.striker.name, "C", "the incoming batsman stays at the crease");
  assert.equal(state.nonStriker.name, "B");
});

test("a dismissed batsman is never put back at the crease", async () => {
  const { deriveBattingState } = await loadBattingState();
  seq = 0;
  const state = deriveBattingState([
    ball("A. One", 0, { wicket: true }),
    ball("A. One", 4),
  ], ORDER);
  assert.equal(state.batters.find(b => b.name === "A. One").runs, 4, "persisted runs stay credited");
  assert.equal(state.striker.name, "C. Three", "a dismissed batsman never returns to the crease");
  assert.equal(state.nonStriker.name, "B. Two");
});
test("currentOverBalls keeps only the latest over of the current cycle", async () => {
  const { currentOverBalls } = await loadBattingState();
  const deliveries = [];
  for (let i = 0; i < 9; i++) {
    deliveries.push({
      seq: i + 1, innings: 1, over: Math.floor(i / 6), ball: (i % 6) + 1,
      runs: 1, wickets: 0, legal: true, batsman: "A. One", bowler: "B. One",
    });
  }
  const over = currentOverBalls(deliveries, 1);
  assert.deepEqual(over.map(b => b.seq), [7, 8, 9], "the completed over 0 is excluded");
});

test("currentOverBalls keeps extras in the over they belong to", async () => {
  const { currentOverBalls } = await loadBattingState();
  const legalOver0 = [1, 2, 3, 4, 5, 6].map(i => ({
    seq: i, innings: 1, over: 0, ball: i, runs: 0, wickets: 0, legal: true, batsman: "A. One", bowler: "B. One",
  }));
  const over1 = [
    { seq: 7, innings: 1, over: 1, ball: 1, runs: 1, wickets: 0, legal: false, batsman: "A. One", bowler: "B. One" },
    { seq: 8, innings: 1, over: 1, ball: 1, runs: 1, wickets: 0, legal: false, batsman: "A. One", bowler: "B. One" },
    { seq: 9, innings: 1, over: 1, ball: 1, runs: 1, wickets: 0, legal: true, batsman: "A. One", bowler: "B. One" },
  ];
  const over = currentOverBalls([...legalOver0, ...over1], 1);
  assert.deepEqual(over.map(b => b.seq), [7, 8, 9], "wides/no-balls stay in the current over");
});

test("currentOverBalls never mixes an earlier demo cycle with the same over number", async () => {
  const { currentOverBalls } = await loadBattingState();
  const earlierCycleInnings1 = [1, 2, 3, 4, 5, 6].map(i => ({
    seq: i, innings: 1, over: 0, ball: i, runs: 1, wickets: 0, legal: true, batsman: "A. One", bowler: "B. One",
  }));
  const earlierCycleInnings2 = [7, 8].map(seq => ({
    seq, innings: 2, over: 0, ball: seq - 6, runs: 1, wickets: 0, legal: true, batsman: "X. One", bowler: "Y. One",
  }));
  const currentCycle = [9, 10, 11].map((seq, i) => ({
    seq, innings: 1, over: 0, ball: i + 1, runs: 0, wickets: 0, legal: true, batsman: "A. One", bowler: "C. One",
  }));
  const over = currentOverBalls(
    [...earlierCycleInnings1, ...earlierCycleInnings2, ...currentCycle],
    1,
  );
  assert.deepEqual(over.map(b => b.seq), [9, 10, 11], "only the current cycle's over 0 is shown");
});

test("currentOverBalls ignores the other innings", async () => {
  const { currentOverBalls } = await loadBattingState();
  const deliveries = [
    { seq: 1, innings: 1, over: 0, ball: 1, runs: 1, wickets: 0, legal: true, batsman: "A. One", bowler: "B. One" },
    { seq: 2, innings: 2, over: 0, ball: 1, runs: 1, wickets: 0, legal: true, batsman: "X. One", bowler: "Y. One" },
  ];
  const over = currentOverBalls(deliveries, 2);
  assert.deepEqual(over.map(b => b.seq), [2]);
});
test("entity-encoded and Markdown-escaped batsman names decode to plain text", async () => {
  const { normalizePlayerName } = await loadBattingState();
  // Legacy card renderers wrote the striker marker into the name with Markdown plus HTML entities.
  assert.equal(normalizePlayerName("R. Sharm&#x61;**&#x20;\\***"), "R. Sharma");
  assert.equal(normalizePlayerName("R. Sharma"), "R. Sharma");
  assert.equal(normalizePlayerName("  R.   Sharma  "), "R. Sharma");
  assert.equal(normalizePlayerName("D. O&#x27;Brien"), "D. O'Brien");
  assert.equal(normalizePlayerName("R. Sharm&#97;"), "R. Sharma");
  assert.equal(normalizePlayerName("R. Sharma &" + "amp; S. Gill"), "R. Sharma & S. Gill");
  assert.equal(normalizePlayerName("**R. Sharma**"), "R. Sharma");
  assert.equal(normalizePlayerName("R. Sharma\\*"), "R. Sharma");
  assert.equal(normalizePlayerName(""), "");
  assert.equal(normalizePlayerName(null), "");
  for (const raw of ["R. Sharm&#x61;**&#x20;\\***", "**R. Sharma**", "R. Sharma\\*"]) {
    const name = normalizePlayerName(raw);
    assert.ok(!name.includes("&"), `no HTML entities leak into the name: ${name}`);
    assert.ok(!name.includes("*"), `no Markdown markers leak into the name: ${name}`);
    assert.ok(!name.includes("\\"), `no Markdown escapes leak into the name: ${name}`);
  }
});

test("an entity-encoded legacy delivery credits the real batsman, not a duplicate", async () => {
  const { deriveBattingState } = await loadBattingState();
  const legacy = {
    seq: 1, innings: 1, over: 0, ball: 1, runs: 4, wickets: 0, legal: true,
    batsman: "R. Sharm&#x61;**&#x20;\\***", batsmanRuns: 4,
  };
  const state = deriveBattingState([legacy], ["R. Sharma", "S. Gill"]);
  assert.equal(state.striker.name, "R. Sharma", "the striker name is the clean order name");
  assert.equal(state.striker.runs, 4, "the delivery still counts for the real batsman");
  assert.equal(state.striker.striker, true);
  assert.equal(state.nonStriker.name, "S. Gill");
  assert.equal(state.batters.filter(b => b.name.includes("Sharm")).length, 1, "no duplicate batsman row is created");
});

test("the scorecard renders decoded names as React text with the striker marker outside the name", () => {
  const page = readFileSync(new URL("../src/app/page.tsx", import.meta.url), "utf8");
  assert.ok(!page.includes("dangerouslySetInnerHTML"), "no unsafe HTML rendering of player names");
  assert.ok(page.includes("normalizePlayerName(striker?.name)"));
  assert.ok(page.includes("normalizePlayerName(nonStriker?.name)"));
  assert.ok(page.includes("normalizePlayerName(b!.name)"));
  assert.ok(page.includes('<span className="striker-star" aria-label="on strike">*</span>'));
  assert.ok(!/strikerName\s*\+/.test(page), "the striker marker is a React element, not concatenated into the name");
});
test("six legal deliveries make one over; the next legal delivery starts the next over at ball 1", async () => {
  const { currentOverBalls } = await loadBattingState();
  const over0 = Array.from({ length: 6 }, (_, i) => ({
    seq: i + 1, innings: 1, over: 0, ball: i + 1, runs: 0, wickets: 0, legal: true, batsman: "A. One", bowler: "B. One",
  }));
  assert.deepEqual(over0.map(b => b.ball), [1, 2, 3, 4, 5, 6], "six legal deliveries are ball numbers 1 to 6");
  const over1 = [{ seq: 7, innings: 1, over: 1, ball: 1, runs: 2, wickets: 0, legal: true, batsman: "A. One", bowler: "B. Two" }];
  const strip = currentOverBalls([...over0, ...over1], 1);
  assert.deepEqual(strip.map(b => b.seq), [7], "the completed over is replaced by the new over");
  assert.deepEqual(strip.map(b => b.ball), [1], "the next legal delivery after ball 6 is ball 1 of the next over");
  assert.ok(strip.every(b => b.ball >= 1 && b.ball <= 6), "ball numbers never exceed 6");
});

test("a wide does not increment the legal ball number and stays in its over", async () => {
  const { currentOverBalls } = await loadBattingState();
  const deliveries = [
    { seq: 1, innings: 1, over: 0, ball: 1, runs: 0, wickets: 0, legal: true, batsman: "A. One", bowler: "B. One" },
    { seq: 2, innings: 1, over: 0, ball: 2, runs: 0, wickets: 0, legal: true, batsman: "A. One", bowler: "B. One" },
    // Wide: illegal, still tagged with the next legal ball number (3) and the same over.
    { seq: 3, innings: 1, over: 0, ball: 3, runs: 1, wickets: 0, legal: false, batsman: "A. One", bowler: "B. One" },
    { seq: 4, innings: 1, over: 0, ball: 3, runs: 1, wickets: 0, legal: true, batsman: "A. One", bowler: "B. One" },
  ];
  const strip = currentOverBalls(deliveries, 1);
  assert.deepEqual(strip.map(b => b.seq), [1, 2, 3, 4], "the wide belongs to over 0");
  assert.deepEqual(strip.map(b => b.ball), [1, 2, 3, 3], "a wide does not increment the legal ball number");
  assert.ok(strip.every(b => b.ball <= 6));
});

test("a no-ball does not increment the legal ball number and stays in its over", async () => {
  const { currentOverBalls } = await loadBattingState();
  const deliveries = [
    { seq: 1, innings: 1, over: 0, ball: 1, runs: 0, wickets: 0, legal: true, batsman: "A. One", bowler: "B. One" },
    { seq: 2, innings: 1, over: 0, ball: 2, runs: 0, wickets: 0, legal: true, batsman: "A. One", bowler: "B. One" },
    { seq: 3, innings: 1, over: 0, ball: 3, runs: 0, wickets: 0, legal: true, batsman: "A. One", bowler: "B. One" },
    { seq: 4, innings: 1, over: 0, ball: 4, runs: 0, wickets: 0, legal: true, batsman: "A. One", bowler: "B. One" },
    { seq: 5, innings: 1, over: 0, ball: 5, runs: 0, wickets: 0, legal: true, batsman: "A. One", bowler: "B. One" },
    // No-ball: illegal, ball number stays 6 and the over does not change.
    { seq: 6, innings: 1, over: 0, ball: 6, runs: 1, wickets: 0, legal: false, batsman: "A. One", bowler: "B. One" },
    { seq: 7, innings: 1, over: 0, ball: 6, runs: 0, wickets: 0, legal: true, batsman: "A. One", bowler: "B. One" },
  ];
  const strip = currentOverBalls(deliveries, 1);
  assert.deepEqual(strip.map(b => b.seq), [1, 2, 3, 4, 5, 6, 7], "the no-ball belongs to over 0");
  assert.deepEqual(strip.map(b => b.ball), [1, 2, 3, 4, 5, 6, 6], "a no-ball does not increment the legal ball number");
  // Only now, after the sixth legal delivery, does over 1 begin at ball 1.
  const next = currentOverBalls([...deliveries, { seq: 8, innings: 1, over: 1, ball: 1, runs: 0, wickets: 0, legal: true, batsman: "A. One", bowler: "B. Two" }], 1);
  assert.deepEqual(next.map(b => [b.over, b.ball]), [[1, 1]]);
});

test("This over never mixes a previous demo cycle's deliveries with the current over", async () => {
  const { currentOverBalls } = await loadBattingState();
  // Reproduces the live bug: the demo loop replays the same innings/over numbers, so the old
  // cycle's over 11 (seq 101..108) and the current cycle's over 11 (seq 201..204) shared an over.
  const previousCycleOver11 = Array.from({ length: 8 }, (_, i) => ({
    seq: 101 + i, innings: 1, over: 11, ball: Math.min(6, i + 1), runs: 1, wickets: 0, legal: true,
    batsman: "Old cycle", bowler: "B. One",
  }));
  const currentCycleOver11 = [
    { seq: 201, innings: 1, over: 11, ball: 1, runs: 0, wickets: 0, legal: true, batsman: "A. One", bowler: "C. One" },
    { seq: 202, innings: 1, over: 11, ball: 2, runs: 1, wickets: 0, legal: true, batsman: "A. One", bowler: "C. One" },
    { seq: 203, innings: 1, over: 11, ball: 3, runs: 0, wickets: 0, legal: true, batsman: "A. One", bowler: "C. One" },
    { seq: 204, innings: 1, over: 11, ball: 4, runs: 4, wickets: 0, legal: true, batsman: "A. One", bowler: "C. One" },
  ];
  const strip = currentOverBalls([...previousCycleOver11, ...currentCycleOver11], 1);
  assert.deepEqual(strip.map(b => b.seq), [201, 202, 203, 204],
    "only the current cycle's over 11 is shown, never the old cycle's 12 deliveries");
  assert.deepEqual(strip.map(b => b.ball), [1, 2, 3, 4]);
  assert.ok(!strip.some(b => b.batsman === "Old cycle"));
});

test("the live 'This over' strip is derived from currentOverBalls, not an innings-wide over filter", () => {
  const page = readFileSync(new URL("../src/app/page.tsx", import.meta.url), "utf8");
  assert.ok(page.includes("currentOverBalls(balls, match?.innings??1)"),
    "page.tsx must scope This over to the current cycle's over via currentOverBalls");
  assert.ok(!page.includes("currentInningsBalls.filter(b=>b.over===latestBall.over)"),
    "the old innings-wide over filter mixed deliveries from earlier demo cycles");
});
// A full phase of play: three batsmen dismissed, two not out, rest did not bat.
const ORDER_11 = ["A. One", "B. Two", "C. Three", "D. Four", "E. Five", "F. Six"];
function phaseOfPlay() {
  seq = 0;
  return [
    ball("A. One", 4),                  // 1: A four
    ball("A. One", 6),                  // 2: A six
    ball("A. One", 1),                  // 3: single -> strike to B. Two
    ball("B. Two", 0, { wicket: true }),// 4: B. Two out -> C. Three in (B: 0 runs, 1 ball)
    ball("C. Three", 2),                // 5
    ball("C. Three", 4),                // 6: end of over -> strike to A. One
    ball("A. One", 0, { wicket: true }),// 7: A. One out -> D. Four in
    ball("D. Four", 1),                 // 8: single -> strike to C. Three
    ball("C. Three", 6),                // 9
    ball("C. Three", 0),                // 10
    ball("C. Three", 0),                // 11
    ball("C. Three", 1),                // 12: end of over -> strike to C. Three
  ];
}

test("multiple dismissed batsmen each keep their own preserved statistics", async () => {
  const { deriveBattingState } = await loadBattingState();
  const state = deriveBattingState(phaseOfPlay(), ORDER_11);

  const one = state.batters.find(b => b.name === "A. One");
  assert.equal(one.out, true);
  assert.equal(one.runs, 11, "A. One keeps his 4 + 6 + 1");
  assert.equal(one.balls, 4, "three scoring balls plus the legal delivery he was dismissed on");
  assert.equal(one.fours, 1);
  assert.equal(one.sixes, 1);
  assert.equal(one.strikeRate, "275.0");
  assert.equal(one.status, "OUT");

  const two = state.batters.find(b => b.name === "B. Two");
  assert.equal(two.out, true);
  assert.equal(two.runs, 0);
  assert.equal(two.balls, 1);
  assert.equal(two.status, "OUT");

  const three = state.batters.find(b => b.name === "C. Three");
  assert.equal(three.out, false, "C. Three is not out");
  assert.equal(three.runs, 13, "C. Three has his own 2 + 4 + 6 + 1");
  assert.equal(three.balls, 6);
  assert.equal(three.fours, 1);
  assert.equal(three.sixes, 1);
  assert.equal(three.strikeRate, "216.7");
  assert.equal(three.status, "BATTING");

  const four = state.batters.find(b => b.name === "D. Four");
  assert.equal(four.out, false);
  assert.equal(four.runs, 1, "the incoming batsman's runs are his own");
  assert.equal(four.balls, 1);
  assert.equal(four.status, "BATTING");

  // Batsmen who never came to the crease are not marked as having batted.
  assert.equal(state.batters.find(b => b.name === "E. Five").batted, false);
  assert.equal(state.batters.find(b => b.name === "F. Six").batted, false);
  assert.equal(state.batters.filter(b => b.batted).length, 4, "four batsmen have batted");
});

test("an incoming batsman starts with independent statistics, not the dismissed batsman's", async () => {
  const { deriveBattingState } = await loadBattingState();
  const balls = phaseOfPlay();
  // Right after B. Two is dismissed: C. Three is at the crease with nothing yet.
  const afterWicket = deriveBattingState(balls.slice(0, 4), ORDER_11);
  const two = afterWicket.batters.find(b => b.name === "B. Two");
  const three = afterWicket.batters.find(b => b.name === "C. Three");
  assert.equal(two.out, true);
  assert.equal(two.balls, 1);
  assert.equal(three.runs, 0, "the incoming batsman does not inherit the dismissed batsman's runs");
  assert.equal(three.balls, 0, "the incoming batsman does not inherit the dismissed batsman's balls");
  assert.equal(three.fours, 0);
  assert.equal(three.sixes, 0);
  assert.equal(three.out, false);
  assert.equal(three.striker || afterWicket.striker.name === "C. Three", true,
    "the incoming batsman takes the vacated end");
  assert.equal(afterWicket.nonStriker.name, "A. One", "the non-striker is untouched by the wicket");
  assert.notEqual(afterWicket.striker.name, afterWicket.nonStriker.name);
});

test("a dismissed batsman's record never changes after later deliveries", async () => {
  const { deriveBattingState } = await loadBattingState();
  const balls = phaseOfPlay();
  const atDismissal = deriveBattingState(balls.slice(0, 4), ORDER_11);
  const later = deriveBattingState(balls, ORDER_11);
  const before = atDismissal.batters.find(b => b.name === "B. Two");
  const after = later.batters.find(b => b.name === "B. Two");
  assert.deepEqual(
    { runs: after.runs, balls: after.balls, fours: after.fours, sixes: after.sixes, out: after.out, status: after.status },
    { runs: before.runs, balls: before.balls, fours: before.fours, sixes: before.sixes, out: before.out, status: before.status },
    "the dismissed batsman's record is frozen");
  assert.equal(after.runs, before.runs);
  assert.equal(after.balls, before.balls);
  assert.equal(after.strikeRate, before.strikeRate);
});

test("exactly one batsman is marked as the striker with *", async () => {
  const { deriveBattingState } = await loadBattingState();
  const state = deriveBattingState(phaseOfPlay(), ORDER_11);
  const strikers = state.batters.filter(b => b.striker);
  assert.equal(strikers.length, 1, "only the batsman on strike carries the * marker");
  assert.equal(strikers[0].name, state.striker.name);
  assert.equal(state.striker.striker, true);
  assert.equal(state.nonStriker.striker, false);
  assert.notEqual(state.striker.name, state.nonStriker.name);
});

test("a browser refresh rebuilds the same batting card from the persisted deliveries", async () => {
  const { deriveBattingState, currentCycleBalls } = await loadBattingState();
  const live = phaseOfPlay();
  const streamed = deriveBattingState(live, ORDER_11);
  // A refresh reloads the persisted feed: the previous demo cycle is still in the database.
  const previousCycle = [
    { seq: 1, innings: 1, over: 0, ball: 1, runs: 4, wickets: 0, legal: true, batsman: "Z. Previous", batsmanRuns: 4 },
    { seq: 2, innings: 1, over: 0, ball: 2, runs: 1, wickets: 1, legal: true, batsman: "Z. Previous", batsmanRuns: 1 },
  ];
  const persistedFeed = [...previousCycle, ...live.map(b => ({ ...b, seq: b.seq + 100 }))];
  const reloaded = deriveBattingState(currentCycleBalls(persistedFeed, 1), ORDER_11);
  assert.deepEqual(
    reloaded.batters.filter(b => b.batted),
    streamed.batters.filter(b => b.batted),
    "refresh reproduces the same batsmen and figures");
  assert.equal(reloaded.striker.name, streamed.striker.name);
  assert.equal(reloaded.nonStriker.name, streamed.nonStriker.name);
  assert.equal(reloaded.batters.some(b => b.name === "Z. Previous"), false,
    "deliveries from the previous demo cycle are excluded");
});

test("the scorecard renders every batsman who has batted, with OUT / NOT OUT / BATTING", () => {
  const page = readFileSync(new URL("../src/app/page.tsx", import.meta.url), "utf8");
  assert.ok(page.includes("batter-status"), "the card shows the dismissal status");
  assert.ok(page.includes("{b!.status}"), "the batsman at the crease shows his status");
  assert.ok(page.includes("{b.status}"), "dismissed and not-out batsmen show their status");
  assert.ok(page.includes("derivedBatting.batters.filter("),
    "the card lists all batsmen who have batted, not just the two at the crease");
  assert.ok(page.includes("b.batted"), "only batsmen who have batted are listed");
});
