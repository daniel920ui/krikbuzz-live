"use client";

import Link from "next/link";
import Image from "next/image";
import { useEffect, useRef, useState } from "react";
import { RefreshCw } from "lucide-react";
import { scoreLine, type Snapshot, type State, type Summary } from "@/lib/realMatches";
import { cachedRealMatches, loadRealMatches, mergeRealMatchList } from "@/lib/realMatchCache";
import { subscribeToRealMatch, type ConnectionState } from "@/lib/realMatchSocket";

const states: State[] = ["LIVE", "UPCOMING", "COMPLETED"];
const labels: Record<State, string> = {
  LIVE: "Live matches",
  UPCOMING: "Upcoming matches",
  COMPLETED: "Completed matches",
  UNKNOWN: "Other matches",
};

function MatchSkeleton() {
  return <div className="real-match-grid" aria-hidden="true">
    {[0, 1, 2].map(index => <div className="score-card real-match-card real-skeleton" key={index}>
      <span className="skeleton-line short"/><span className="skeleton-line tall"/><span className="skeleton-line"/><span className="skeleton-line short"/>
    </div>)}
  </div>;
}

export default function RealMatches() {
  const [rows, setRows] = useState<Snapshot<Summary>[]>([]);
  const [status, setStatus] = useState<"loading" | "ready" | "error">("loading");
  const [error, setError] = useState("");
  const [filter, setFilter] = useState<State>("LIVE");
  const [reload, setReload] = useState(0);
  const [connection, setConnection] = useState<ConnectionState | "idle">("idle");
  const activeRef = useRef(true);
  const subscriptionRef = useRef<(() => void) | null>(null);
  const liveMatchIds = rows.filter(row => row.data.state === "LIVE").map(row => row.data.id).join(",") || undefined;

  useEffect(() => {
    activeRef.current = true;
    return () => { activeRef.current = false; };
  }, []);

  useEffect(() => {
    let disposed = false;
    let retry: number | undefined;
    let failures = 0;
    const load = (force: boolean) => {
      if (disposed) return;
      const cached = cachedRealMatches();
      if (force && cached) setRows(current => current.length ? current : cached.value);
      loadRealMatches(force).then(data => {
        if (disposed) return;
        setRows(data);
        setStatus("ready");
        setError("");
        failures = 0;
        retry = window.setTimeout(() => load(true), 60000);
      }).catch((reason: unknown) => {
        if (disposed) return;
        if (cached) setRows(current => current.length ? current : cached.value);
        setError(reason instanceof Error ? reason.message : "Unable to load real cricket matches");
        setStatus("error");
        failures = Math.min(failures + 1, 5);
        retry = window.setTimeout(() => load(true), Math.min(30000, 2000 * 2 ** failures));
      });
    };
    queueMicrotask(() => { if (!disposed) load(true); });
    return () => {
      disposed = true;
      if (retry !== undefined) window.clearTimeout(retry);
    };
  }, [reload]);

  useEffect(() => {
    subscriptionRef.current?.();
    subscriptionRef.current = null;
    const ids = liveMatchIds?.split(",") ?? [];
    queueMicrotask(() => { if (activeRef.current) setConnection("idle"); });
    if (!ids.length) return;
    const subscriptions = ids.map((matchId, index) => subscribeToRealMatch(
      matchId,
      event => {
        if (!activeRef.current) return;
        setRows(current => {
          const { list, changed } = mergeRealMatchList(current, event.snapshot);
          return changed ? list : current;
        });
      },
      (next, reconnected) => {
        if (!activeRef.current || index !== 0) return;
        setConnection(next);
        if (reconnected) loadRealMatches(true).then(data => {
          if (!activeRef.current) return;
          setRows(data);
          setStatus("ready");
          setError("");
        }).catch(() => {});
      },
      () => {},
    ));
    const cleanup = () => { subscriptions.forEach(unsubscribe => unsubscribe()); };
    subscriptionRef.current = cleanup;
    return () => {
      cleanup();
      if (subscriptionRef.current === cleanup) subscriptionRef.current = null;
    };
  }, [liveMatchIds]);

  const shown = rows.filter(row => filter === "COMPLETED"
    ? row.data.state === "COMPLETED" || row.data.state === "UNKNOWN"
    : row.data.state === filter);

  return <section className="real-matches" aria-label="Real cricket matches">
    <div className="page-head">
      <div><div className="eyebrow">Provider live feed</div><h2>Real matches</h2></div>
      <div className="real-head-actions">
        {connection !== "idle" && <span className="match-meta" role="status">
          <span className={`socket-dot ${connection === "connected" ? "online" : ""}`}/> {connection === "connected" ? "Live updates connected" : "Reconnecting live updates…"}
        </span>}
        <button className="btn btn-ghost" onClick={() => { setStatus("loading"); setReload(v => v + 1); }} disabled={status === "loading"}>
          <RefreshCw size={15} aria-hidden="true" className={status === "loading" ? "spin" : ""}/> {status === "loading" ? "Loading…" : "Refresh"}
        </button>
      </div>
    </div>
    <p className="real-note">Scores come from Sportmonks, separately from the demo simulator.</p>
    <div className="tabs real-tabs" role="tablist" aria-label="Match state">
      {states.map(state => <button key={state} role="tab" aria-selected={filter === state}
        className={filter === state ? "active" : ""} onClick={() => setFilter(state)}>
        {state === "LIVE" ? "Live" : state === "UPCOMING" ? "Upcoming" : "Completed"} ({rows.filter(row =>
          state === "COMPLETED" ? row.data.state === "COMPLETED" || row.data.state === "UNKNOWN" : row.data.state === state).length})
      </button>)}
    </div>
    {status === "loading" && rows.length === 0 && <><span className="sr-only" role="status">Loading real matches…</span><MatchSkeleton/></>}
    {status === "error" && <div className="auth-error" role="alert">{error} <button className="text-button"
      onClick={() => { setStatus("loading"); setReload(v => v + 1); }}>Try again</button></div>}
    {status === "error" && rows.length > 0 && <p className="real-note">Showing the last available list.</p>}
    {status === "ready" && shown.length === 0 && <p className="real-empty">No {labels[filter].toLowerCase()} in the provider’s current window. Coverage also depends on your Sportmonks plan.</p>}
    {shown.length > 0 && <div className="real-match-grid">{shown.map(({ data: match, syncedAt, stale }) =>
      <Link href={`/real-matches/${match.id}`} key={match.id} className="score-card real-match-card">
        <div className="score-top"><span className={`real-state ${match.state === "LIVE" ? "is-live" : ""}`}>{match.state === "LIVE" && <span className="live-dot"/>}{match.state}</span><span className="match-meta">{match.provider} #{match.id}{stale ? " · stale" : ""}</span></div>
        <div className="real-team-line">
          {[match.home, match.away].map(team => <div key={team.id} className="real-team-row">
            {team.logo ? <Image src={team.logo} alt="" width={28} height={28} loading="lazy" className="real-team-logo" /> : <span className="real-team-badge" aria-hidden="true">{team.code ?? team.name.slice(0, 2)}</span>}
            <strong>{team.name}</strong>
            <span className="real-score">{scoreLine(match, team.id).join(" · ") || "Score not available"}</span>
          </div>)}
        </div>
        <div className="real-card-foot"><span>{match.status}</span><span>{match.format ?? "Format not provided"} · {match.startsAt}</span></div>
        {match.note && <p className="real-note">{match.note}</p>}
        <small className="match-meta">Provider synced {syncedAt}</small>
      </Link>)}
    </div>}
  </section>;
}
