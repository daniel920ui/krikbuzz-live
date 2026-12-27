import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { stripTypeScriptTypes } from "node:module";
import { test } from "node:test";
import vm from "node:vm";

async function loadModule(relativePath) {
  const source = stripTypeScriptTypes(
    readFileSync(new URL(relativePath, import.meta.url), "utf8"),
    { mode: "strip" },
  );
  const context = vm.createContext({ console });
  const module = new vm.SourceTextModule(source, { context, identifier: relativePath });
  await module.link(() => { throw new Error(`${relativePath} must have no runtime imports`); });
  await module.evaluate();
  return module.namespace;
}

const loadLive = () => loadModule("../src/lib/liveDeliveries.ts");
const loadBatting = () => loadModule("../src/lib/battingState.ts");

function frame(seq, over, ball, runs, opts = {}) {
  return {
    type: "ball",
    seq,
    matchId: "demo",
    innings: opts.innings ?? 1,
    over,
    ball,
    runs,
    wickets: opts.wicket ? 1 : 0,
    legal: opts.legal ?? true,
    batsman: opts.batsman ?? "R. Sharma",
    bowler: opts.bowler ?? "P. Cummins",
    batsmanRuns: opts.batsmanRuns ?? runs,
    commentary: opts.commentary ?? `delivery ${seq}`,
    commentarySource: opts.commentarySource ?? "FALLBACK",
  };
}

test("a new delivery is added once and kept in seq order", async () => {
  const { mergeDelivery } = await loadLive();
  let feed = [];
  feed = mergeDelivery(feed, frame(10, 1, 4, 1));
  feed = mergeDelivery(feed, frame(8, 1, 2, 4));
  feed = mergeDelivery(feed, frame(9, 1, 3, 0));
  assert.deepEqual(Array.from(feed, d => d.seq), [8, 9, 10]);
});

test("a duplicated delivery frame is never counted twice", async () => {
  const { mergeDelivery, scoreFromDeliveries } = await loadLive();
  const delivery = frame(11, 1, 5, 6, { batsmanRuns: 6 });
  let feed = mergeDelivery([], delivery);
  const afterFirst = scoreFromDeliveries(feed);
  assert.deepEqual({ ...afterFirst }, { runs: 6, wickets: 0, legalBalls: 1 });

  // The same delivery replayed by a reconnect, or broadcasts twice, must not add its runs again.
  const replay = mergeDelivery(feed, delivery);
  assert.equal(replay, feed, "an identical frame leaves the feed untouched (same reference)");
  assert.equal(replay.length, 1);
  assert.deepEqual({ ...scoreFromDeliveries(replay) }, { runs: 6, wickets: 0, legalBalls: 1 });
});

test("a repeated wicket delivery does not add a second wicket", async () => {
  const { mergeDelivery, scoreFromDeliveries } = await loadLive();
  const wicket = frame(12, 1, 6, 0, { wicket: true, batsman: "S. Gill" });
  let feed = mergeDelivery([], wicket);
  feed = mergeDelivery(feed, wicket);
  feed = mergeDelivery(feed, { ...wicket, commentary: "Bowled him!", commentarySource: "GEMINI" });
  assert.equal(feed.length, 1, "the delivery is stored once");
  assert.equal(scoreFromDeliveries(feed).wickets, 1, "the wicket is counted once");
  assert.equal(feed[0].commentary, "Bowled him!", "only the commentary is upgraded");
});

test("commentary is upgraded from FALLBACK to GEMINI and never downgraded", async () => {
  const { mergeDelivery } = await loadLive();
  const base = frame(13, 2, 1, 4, { commentary: "Fallback text", commentarySource: "FALLBACK" });
  let feed = mergeDelivery([], base);
  feed = mergeDelivery(feed, { ...base, commentary: "Crisp cover drive.", commentarySource: "GEMINI" });
  assert.equal(feed.length, 1);
  assert.equal(feed[0].commentary, "Crisp cover drive.");
  assert.equal(feed[0].commentarySource, "GEMINI");
  // A late fallback frame must not wipe the Gemini commentary.
  feed = mergeDelivery(feed, base);
  assert.equal(feed[0].commentary, "Crisp cover drive.");
  assert.equal(feed[0].commentarySource, "GEMINI");
});

test("a frame without a numeric seq is ignored", async () => {
  const { mergeDelivery } = await loadLive();
  const feed = [frame(1, 0, 1, 1)];
  assert.equal(mergeDelivery(feed, { ...frame(2, 0, 2, 0), seq: undefined }), feed);
});

test("wides and no-balls add runs but not a legal ball; six legal deliveries make an over", async () => {
  const { scoreFromDeliveries } = await loadLive();
  const score = scoreFromDeliveries([
    frame(1, 0, 1, 1),
    frame(2, 0, 1, 1, { legal: false, batsmanRuns: 0 }), // wide
    frame(3, 0, 2, 1, { legal: false, batsmanRuns: 0 }), // no-ball
    frame(4, 0, 2, 4),
    frame(5, 0, 3, 2),
    frame(6, 0, 4, 0),
    frame(7, 0, 5, 1),
    frame(8, 0, 6, 0),
  ]);
  assert.equal(score.legalBalls, 6, "only legal deliveries advance the over");
  assert.equal(score.runs, 10, "every delivery's total runs are counted");
});

test("the feed keeps enough deliveries to hold a full innings cycle", async () => {
  const { mergeDelivery, MAX_DELIVERIES } = await loadLive();
  assert.ok(MAX_DELIVERIES >= 400, "a 20-over cycle including extras fits in the feed");
  let feed = [];
  for (let i = 1; i <= MAX_DELIVERIES + 50; i++) {
    feed = mergeDelivery(feed, frame(i, 0, 1, 0));
  }
  assert.equal(feed.length, MAX_DELIVERIES);
  assert.equal(feed[feed.length - 1].seq, MAX_DELIVERIES + 50, "the newest deliveries are kept");
});

test("a refreshed page rebuilds the same scorecard as the live WebSocket stream", async () => {
  const { mergeDelivery, scoreFromDeliveries } = await loadLive();
  const { deriveBattingState, currentCycleBalls } = await loadBatting();
  const order = ["A. One", "B. Two", "C. Three", "D. Four"];
  const deliveries = [
    frame(50 + 1, 0, 1, 4, { batsmanRuns: 4, batsman: "A. One", bowler: "X. One" }),
    frame(50 + 2, 0, 2, 1, { batsmanRuns: 1, batsman: "A. One", bowler: "X. One" }),
    frame(50 + 3, 0, 3, 0, { batsmanRuns: 0, batsman: "B. Two", bowler: "X. One" }),
    frame(50 + 4, 0, 4, 0, { batsmanRuns: 0, batsman: "B. Two", bowler: "X. One", wicket: true }),
    frame(50 + 5, 0, 5, 6, { batsmanRuns: 6, batsman: "C. Three", bowler: "X. One" }),
  ];
  // Live: the deliveries arrive over the socket one at a time (with a duplicate replay).
  let feed = [];
  for (const delivery of [...deliveries, deliveries[2], deliveries[4]]) {
    feed = mergeDelivery(feed, delivery);
  }
  const live = deriveBattingState(currentCycleBalls(feed, 1), order);
  const liveScore = scoreFromDeliveries(currentCycleBalls(feed, 1));

  // Refresh: a new page loads every persisted delivery of the innings at once.
  const reloadedFeed = deliveries.reduce((list, delivery) => mergeDelivery(list, delivery), []);
  const reloaded = deriveBattingState(currentCycleBalls(reloadedFeed, 1), order);
  const reloadedScore = scoreFromDeliveries(currentCycleBalls(reloadedFeed, 1));

  assert.deepEqual(liveScore, reloadedScore);
  assert.deepEqual(live.batters, reloaded.batters, "the same batting card after a refresh");
  assert.equal(live.striker.name, reloaded.striker.name);
  assert.equal(live.nonStriker.name, reloaded.nonStriker.name);
  assert.equal(liveScore.runs, 11, "4 + 1 + 0 + 0 + 6, duplicates not counted");
  assert.equal(liveScore.wickets, 1);
  assert.equal(liveScore.legalBalls, 5);
  assert.equal(live.batters.find(b => b.name === "B. Two").out, true);
  assert.equal(live.batters.find(b => b.name === "C. Three").runs, 6);
});

test("WebSocket frames are merged through mergeDelivery and never re-total the score", () => {
  const page = readFileSync(new URL("../src/app/page.tsx", import.meta.url), "utf8");
  assert.ok(page.includes('import { mergeDelivery, scoreFromDeliveries, MAX_DELIVERIES, type LiveDelivery } from "@/lib/liveDeliveries"'));
  assert.ok(page.includes("setBalls(v=>mergeDelivery(v,message as Ball))"),
    "the WebSocket handler merges frames instead of appending them");
  assert.ok(page.includes("response.balls.reduce((feed,ball)=>mergeDelivery(feed,ball),current)"),
    "the REST refresh merges deliveries the same way");
  assert.ok(!page.includes("current.runs:0)+Number(message.runs||0)"),
    "the score is no longer accumulated from WebSocket deltas");
  assert.ok(page.includes("scoreFromDeliveries(cycleBalls)"),
    "the live score is derived from the persisted deliveries");
});
