const match = {
  id: "67365", mode: "REAL_MATCH", provider: "SPORTMONKS",
  home: { id: 38, name: "England", code: "ENG", logo: null },
  away: { id: 42, name: "New Zealand", code: "NZ", logo: null },
  startsAt: "2026-06-25T10:00:00Z", format: "Test", status: "1st Innings", state: "LIVE",
  note: "Day 1 - Session 2", innings: [{ teamId: 42, number: 1, runs: 135, wickets: 2, overs: "34.2" }],
};
const summary = { data: match, syncedAt: "2026-06-25T14:00:00Z", stale: false };
const details = {
  data: { match, venue: "Trent Bridge", batting: [{ name: "Tom Latham", runs: 65, balls: 98, fours: 6, sixes: 0 }],
    bowling: [{ name: "Jofra Archer", overs: "14.2", runs: 34, wickets: 1 }],
    deliveries: [{ ball: "34.2", batter: "Tom Latham", bowler: "Sourav Ganguly", outcome: "No Run", runs: 0, wicket: false }] },
  syncedAt: "2026-06-25T14:00:00Z", stale: false,
};
const cors = { "access-control-allow-origin": "*", "content-type": "application/json" };

export default async function run(page) {
  const errors = [];
  page.on("pageerror", error => errors.push(error.message));
  await page.route("**/api/cricket/matches", route => route.fulfill({ status: 200, headers: cors, body: JSON.stringify([summary]) }));
  await page.route("**/api/cricket/matches/67365", route => route.fulfill({ status: 200, headers: cors, body: JSON.stringify(details) }));
  await page.goto("http://localhost:3000/real-matches");
  await page.getByRole("link", { name: /England[\s\S]*New Zealand/ }).waitFor();
  await page.getByRole("tab", { name: /Upcoming/ }).click();
  const empty = await page.locator(".real-empty").innerText();
  await page.getByRole("tab", { name: /Live/ }).click();
  await page.getByRole("link", { name: /England[\s\S]*New Zealand/ }).click();
  await page.getByRole("heading", { name: "England vs New Zealand" }).waitFor();
  await page.getByRole("row", { name: /Tom Latham/ }).waitFor();
  const ok = { empty, score: await page.locator(".real-score").first().innerText(), batting: await page.getByRole("row", { name: /Tom Latham/ }).innerText(),
    outcome: await page.locator(".commentary-item p").first().innerText(), ws: await page.locator(".live-tag + .provider-pill").innerText() };
  await page.setViewportSize({ width: 390, height: 844 });
  if (await page.evaluate(() => document.documentElement.scrollWidth > innerWidth + 1)) throw new Error("Mobile horizontal overflow");
  await page.screenshot({ path: process.env.TEMP + "/krikbuzz-detail-390.png", fullPage: true });
  if (errors.length) throw new Error(errors.join("; "));
  return ok;
}
