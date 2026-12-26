"use client";

import Link from "next/link";
import Image from "next/image";
import { use, useEffect, useRef, useState } from "react";
import { RefreshCw } from "lucide-react";
import { fetchRealMatch, fetchRealMatchInsight } from "@/lib/realMatchApi";
import { applyRealDetail, applyRealScore, isRealSnapshot } from "@/lib/realMatchState";
import { scoreLine, teamName, type Details, type Insight, type Snapshot } from "@/lib/realMatches";
import { subscribeToRealMatch, type ConnectionState } from "@/lib/realMatchSocket";

type LoadState = "loading" | "ready" | "error";

function DetailSkeleton() {
  return <div aria-hidden="true">
    <div className="score-card real-skeleton"><span className="skeleton-line short"/><span className="skeleton-line tall"/><span className="skeleton-line"/><span className="skeleton-line short"/></div>
    <div className="panel real-skeleton" style={{marginTop:16}}><span className="skeleton-line short"/><span className="skeleton-line"/><span className="skeleton-line"/></div>
  </div>;
}

export default function RealMatchClient({ idPromise }: { idPromise: Promise<string> }) {
  const id = use(idPromise);
  const validId = /^[1-9]\d{0,18}$/.test(id) && Number(id) <= Number.MAX_SAFE_INTEGER;
  const [snapshot, setSnapshot] = useState<Snapshot<Details> | null>(null);
  const [state, setState] = useState<LoadState>("loading");
  const [error, setError] = useState("");
  const [connection, setConnection] = useState<ConnectionState>("connecting");
  const [reload, setReload] = useState(0);
  const [insight, setInsight] = useState<Insight | null>(null);
  const [insightError, setInsightError] = useState("");
  const [explaining, setExplaining] = useState(false);
  const mounted = useRef(true);
  const socketModeRef = useRef<ConnectionState>("connecting");

  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);

  useEffect(() => { socketModeRef.current = connection; }, [connection]);

  useEffect(() => {
    if (!validId) return;
    let disposed = false;
    const controller = new AbortController();
    fetchRealMatch(id, controller.signal).then(data => {
      if (disposed || !isRealSnapshot(data, id)) return;
      setSnapshot(current => current ? applyRealDetail(current, data, id) : data);
      setError("");
      setState("ready");
    }).catch((reason: unknown) => {
      if (disposed || (reason instanceof DOMException && reason.name === "AbortError")) return;
      setError(reason instanceof Error ? reason.message : "Unable to load real match");
      setState("error");
    });
    return () => { disposed = true; controller.abort(); };
  }, [id, validId, reload]);

  useEffect(() => {
    if (!validId) return;
    let cancelled = false;
    let unsubscribe: (() => void) | undefined;

    const timer = window.setTimeout(() => {
      unsubscribe = subscribeToRealMatch(
      id,
      event => {
        if (cancelled) return;
        setSnapshot(current => current ? applyRealScore(current, event.snapshot, id) : current);
      },
      (next, reconnected) => {
        if (cancelled) return;
        setConnection(next);
        if (reconnected) {
          fetchRealMatch(id).then(data => {
            if (cancelled || !isRealSnapshot(data, id)) return;
            setSnapshot(current => current ? applyRealDetail(current, data, id) : data);
            setState("ready");
            setError("");
          }).catch(() => {});
        }
      },
      () => {},
      );
    }, 0);
    return () => {
      cancelled = true;
      window.clearTimeout(timer);
      unsubscribe?.();
    };
  }, [id, validId]);

  useEffect(() => {
    if (state !== "ready" || connection !== "connected") return;
    const timer = window.setInterval(() => {
      if (!mounted.current || socketModeRef.current !== "connected") return;
      fetchRealMatch(id).then(data => {
        if (!mounted.current) return;
        if (!isRealSnapshot(data, id)) return;
        setSnapshot(current => current ? applyRealDetail(current, data, id) : data);
      }).catch(() => {});
    }, 45000);
    return () => window.clearInterval(timer);
  }, [id, state, connection]);

  async function explain() {
    if (!validId || !snapshot || snapshot.stale || explaining) return;
    setExplaining(true);
    setInsightError("");
    try {
      const latest = await fetchRealMatch(id);
      if (!isRealSnapshot(latest, id)) throw new Error("Invalid real match response");
      setSnapshot(current => current ? applyRealDetail(current, latest, id) : latest);
      if (latest.stale) throw new Error("Latest provider score is temporarily unavailable");
      setInsight(await fetchRealMatchInsight(id));
    } catch (reason) {
      setInsightError(reason instanceof Error ? reason.message : "Unable to generate an explanation");
    } finally {
      if (mounted.current) setExplaining(false);
    }
  }

  if (!validId) return <main className="dashboard"><Link className="eyebrow real-back" href="/real-matches">← Real matches</Link>
    <div className="auth-error" role="alert">Invalid provider match ID.</div></main>;

  const match = snapshot?.data.match;
  return <main className="dashboard real-detail">
    <Link className="eyebrow real-back" href="/real-matches">← Real matches</Link>
    {state === "loading" && !snapshot && <><span className="sr-only" role="status">Loading scorecard…</span><DetailSkeleton/></>}
    {state === "error" && <div className="auth-error" role="alert">{error} <button className="text-button" onClick={() => { setState("loading"); setError(""); setReload(v => v + 1); }}>Try again</button></div>}
    {match && snapshot && <>
      <div className="page-head real-detail-head"><div><div className="eyebrow">Real match · {match.provider} #{match.id}</div><h1>{match.home.name} vs {match.away.name}</h1></div>
        <div className="real-head-actions">
          <span className="match-meta" role="status">
            <span className={`socket-dot ${connection === "connected" ? "online" : ""}`}/> {connection === "connected" ? "Live updates connected" : connection === "reconnecting" ? "Reconnecting live updates…" : "Connecting live updates…"}
          </span>
          <button className="btn btn-ghost" disabled={state === "loading"} onClick={() => { setState("loading"); setReload(v => v + 1); }}><RefreshCw size={15} className={state === "loading" ? "spin" : ""}/> Refresh scorecard</button>
        </div>
      </div>
      {snapshot.stale && state !== "error" && <p className="auth-error">This cached scorecard could not be refreshed. Provider figures below are the latest available.</p>}
      <section className="panel real-summary">
        <div className="score-top"><span className={`live-tag ${match.state === "LIVE" ? "" : "not-live"}`}>{match.state === "LIVE" && <span className="live-dot"/>}{match.state} · {match.status}</span>
          {match.mode === "REAL_MATCH" && <span className="provider-pill">Provider score</span>}</div>
        {match.innings.length > 0 && <div className="real-innings">{match.innings.map((innings, index) => <p key={index}>
          <strong>{teamName(match, innings.teamId)}</strong>
          <span>{innings.number != null ? `Innings ${innings.number} · ` : ""}{innings.runs ?? "Not provided"}{innings.wickets != null ? `/${innings.wickets}` : ""}{innings.overs != null ? ` (${innings.overs} ov)` : ""}</span>
        </p>)}</div>}
        {[match.home, match.away].map(team => <div key={team.id} className="real-team-row">
          {team.logo ? <Image src={team.logo} alt="" width={42} height={42} className="real-team-logo"/> : <span className="real-team-badge" aria-hidden="true">{team.code ?? team.name.slice(0, 2)}</span>}
          <strong>{team.name}</strong><span className="real-score">{scoreLine(match, team.id).join(" · ") || (match.state === "UPCOMING" ? "Upcoming" : "Score not provided")}</span>
        </div>)}
        <div className="real-card-foot"><span>{match.format ?? "Format not provided"}</span><span>{match.startsAt}</span>
          <span>{snapshot.data.venue ?? "Venue not provided"}</span></div>
        {match.note && <p className="real-note real-result">{match.note}</p>}
        <small className="match-meta">Provider synced {snapshot.syncedAt}</small>
      </section>

      <section className="panel real-insights">
        <div className="panel-head"><h2>Explain the match</h2><span>Optional Gemini insight</span></div>
        <p className="real-note">Gemini can explain the verified figures above; it cannot change the scorecard.</p>
        <button className="btn btn-lime" disabled={explaining || snapshot.stale || state === "loading"} onClick={explain}>{explaining ? "Generating…" : "Generate insight"}</button>
        {insightError && <p className="auth-error" role="alert">{insightError}</p>}
        {insight && <div className="ai-answer"><p>{insight.text}</p><small>Source: {insight.source} · Score data synced {insight.scoreSyncedAt}</small></div>}
      </section>

      <section className="panel real-scorecard">
        <div className="panel-head"><h2>Batting</h2><span>Provider figures</span></div>
        {snapshot.data.batting.length === 0 ? <p className="real-empty">No batting figures supplied for this match.</p>
          : <div className="real-table-scroll"><table>
            <thead><tr><th>Batter</th><th>R</th><th>B</th><th>4s</th><th>6s</th></tr></thead>
            <tbody>{snapshot.data.batting.map((batter, index) => <tr key={index}><td>{batter.name ?? "Not provided"}</td>
              {[batter.runs, batter.balls, batter.fours, batter.sixes].map((value, column) =>
                <td key={column}>{value ?? "—"}</td>)}</tr>)}</tbody>
          </table></div>}
      </section>
      <section className="panel real-bowling">
        <div className="panel-head"><h2>Bowling</h2><span>Provider figures</span></div>
        {snapshot.data.bowling.length === 0 ? <p className="real-empty">No bowling figures supplied for this match.</p>
          : <div className="real-table-scroll"><table>
            <thead><tr><th>Bowler</th><th>Overs</th><th>R</th><th>W</th></tr></thead>
            <tbody>{snapshot.data.bowling.map((bowler, index) => <tr key={index}><td>{bowler.name ?? "Not provided"}</td>
              <td>{bowler.overs ?? "—"}</td><td>{bowler.runs ?? "—"}</td><td>{bowler.wickets ?? "—"}</td></tr>)}</tbody>
          </table></div>}
      </section>
      <section className="panel real-commentary">
        <div className="panel-head"><h2>Ball-by-ball commentary</h2><span>{snapshot.data.deliveries.length} deliveries</span></div>
        {snapshot.data.deliveries.length === 0 ? <p className="real-empty">This fixture has no provider delivery commentary. No commentary has been generated or inferred.</p>
          : snapshot.data.deliveries.slice().reverse().map((delivery, index) => <div className="commentary-item" key={index}>
            <div className="over-ball">{delivery.ball ?? "—"}</div>
            <p><strong>{delivery.outcome ?? "Delivery"}</strong>
              {delivery.runs != null && ` · ${delivery.runs} run${delivery.runs === 1 ? "" : "s"}`}
              {delivery.wicket ? " · Wicket" : ""}<br/>
              <small>{delivery.batter ?? "Batter not provided"} · {delivery.bowler ?? "Bowler not provided"}</small></p>
          </div>)}
      </section>
    </>}
  </main>;
}
