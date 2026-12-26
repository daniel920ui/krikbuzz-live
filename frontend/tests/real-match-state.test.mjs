import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { stripTypeScriptTypes } from "node:module";

import { test } from "node:test";
import vm from "node:vm";


const sockets = [];
const timers = [];
function schedule(callback, delay) { const item = { callback, delay, cancelled: false }; timers.push(item); return item; }
function runDueDelay(delay) {
  for (const item of timers.splice(0)) {
    if (!item.cancelled && item.delay <= delay) item.callback();
    else if (!item.cancelled) timers.push(item);
  }
}
class FakeSocket {
  constructor(url) { this.url = url; this.closed = false; sockets.push(this); }
  close() { this.closed = true; }
  emit(data) { this.onmessage?.({ data: typeof data === "string" ? data : JSON.stringify(data) }); }
}
globalThis.WebSocket = FakeSocket;

async function moduleFrom(path) {
  const source = stripTypeScriptTypes(readFileSync(new URL(`../${path}`, import.meta.url), "utf8"), { mode: "strip" });
  const timeout = (callback, delay) => schedule(callback, delay);
  const clear = timer => { if (timer) timer.cancelled = true; };
  const context = vm.createContext({ console, process: { env: {} }, window: { setTimeout: timeout, clearTimeout: clear }, setTimeout: timeout, clearTimeout: clear, WebSocket: FakeSocket });
  try {
    const root = new vm.SourceTextModule(source, { context, identifier: path });
    await root.link(async specifier => {
      if (specifier.endsWith("/realMatches")) return new vm.SyntheticModule([], () => {}, { context });
      if (specifier.endsWith("/api")) {
        return new vm.SyntheticModule(["API_BASE"], function () { this.setExport("API_BASE", "http://localhost:8080"); }, { context });
      }
      throw new Error(`Unexpected import: ${specifier}`);
    });
    await root.evaluate();
    return root.namespace;
  } finally { /* Bundler-independent state tests. */ }
}
const summary = (status = "1st Innings") => ({ id: "67365", mode: "REAL_MATCH", provider: "SPORTMONKS", home: { id: 1, name: "A", code: null, logo: null }, away: { id: 2, name: "B", code: null, logo: null }, startsAt: "2026-06-25T00:00:00Z", format: null, status, state: "LIVE", note: null, innings: [{ teamId: 1, number: 1, runs: 43, wickets: 2, overs: "6.0" }] });
const snapshot = (status = "1st Innings", at = "2026-06-25T00:00:00Z") => ({ data: summary(status), syncedAt: at, stale: false });
const detail = (status = "1st Innings", at = "2026-06-25T00:00:00Z") => ({ data: { match: summary(status), venue: "Test ground", batting: [], bowling: [], deliveries: [] }, syncedAt: at, stale: false });

test("parse and apply reject invalid, simulator, stale and wrong-match frames", async () => {
  const socket = await moduleFrom("./src/lib/realMatchSocket.ts");
  const state = await moduleFrom("./src/lib/realMatchState.ts");
  const accepted = socket.parseRealScoreEvent(JSON.stringify({ type: "score", snapshot: snapshot() }));
  assert.ok(accepted.event); assert.ok(accepted.frameKey);
  assert.equal(socket.parseRealScoreEvent("{}").event, undefined);
  assert.equal(socket.parseRealScoreEvent(JSON.stringify({ type: "score", snapshot: { ...snapshot(), data: { ...summary(), mode: "SIMULATED_MATCH" } } })).event, undefined);
  const current = detail();
  assert.equal(state.applyRealScore(current, snapshot("Finished", "2026-06-25T00:01:00Z"), "67365").data.match.status, "Finished");
  assert.equal(state.applyRealScore(current, snapshot("Finished", "2026-06-24T23:59:00Z"), "67365"), current);
  assert.equal(state.applyRealScore(current, snapshot("Finished", "2026-06-25T00:01:00Z"), "67366"), current);
  assert.equal(state.applyRealDetail(current, detail("Finished", "2026-06-25T00:01:00Z"), "67366"), current);
  assert.equal(state.applyRealDetail(current, detail("Finished", "2026-06-25T00:01:00Z"), "67365").data.match.status, "Finished");
  // Mixed fractional-second ISO formats must be compared as instants, not strings.
  const millisDetail = detail("1st Innings", "2026-06-25T00:00:00.500Z");
  assert.equal(state.applyRealDetail(millisDetail, detail("Finished", "2026-06-25T00:00:00Z"), "67365"), millisDetail);
  assert.equal(state.applyRealDetail(detail("1st Innings", "2026-06-25T00:00:00Z"), millisDetail, "67365").data.match.status, "1st Innings");
});

test("socket subscribes match, deduplicates, reconnects and refetches, cleans up", async () => {
  const socket = await moduleFrom("./src/lib/realMatchSocket.ts");
  const calls = [], notices = [];
  const stop = socket.subscribeToRealMatch("67365", event => calls.push(event.snapshot.data.status), (status, reconnected) => notices.push(`${status}:${reconnected}`), () => notices.push("refetch"));
  assert.equal(sockets.at(-1).url, "ws://localhost:8080/ws/cricket?matchId=67365");
  const ws = sockets.at(-1);
  ws.onopen();
  const frame = { type: "score", snapshot: snapshot("New status") };
  ws.emit(frame); ws.emit(frame);
  ws.emit({ type: "score", snapshot: { ...snapshot(), data: { ...summary(), mode: "SIMULATED_MATCH" } } });
  assert.deepEqual(calls, ["New status"]);
  ws.onclose();
  runDueDelay(2000);
  const retry = sockets.at(-1);
  assert.notEqual(retry, ws);
  retry.onopen();
  assert.equal(notices.filter(notice => notice === "refetch").length, 1);
  assert.equal(notices.at(-2), "connected:true");
  assert.equal(notices.at(-1), "refetch");
  assert.ok(notices.includes("reconnecting:false"));
  // A second disconnect must also reconnect (the retry handle is cleared when it fires).
  retry.onclose();
  runDueDelay(2000);
  const secondRetry = sockets.at(-1);
  assert.notEqual(secondRetry, retry);
  secondRetry.onopen();
  assert.equal(notices.filter(notice => notice === "refetch").length, 2);
  const count = sockets.length;
  stop();
  runDueDelay(30000);
  assert.equal(sockets.length, count, "An unsubscribed socket must not reconnect");
});
