"use client";
import { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { ArrowLeft } from "lucide-react";
import { api } from "@/lib/api";
import { useAuthenticated, useStoredUserJson } from "@/lib/authSession";

type SimStatus = { running: boolean; lastSeq: number };

export default function Admin() {
  const authenticated = useAuthenticated();
  const storedJson = useStoredUserJson();
  const isAdmin = (() => {
    try { const parsed = JSON.parse(storedJson) as { role?: string } | null; return parsed?.role === "ADMIN"; }
    catch { return false; }
  })();
  const [status, setStatus] = useState<SimStatus | null>(null);
  const [error, setError] = useState("");
  const refresh = useCallback(async () => {
    try { setStatus(await api<SimStatus>("/api/matches/demo/simulate")); setError("") }
    catch (e) { setError(e instanceof Error ? e.message : "Admin access required") }
  }, []);
  useEffect(() => {
    if (!authenticated || !isAdmin) return;
    let active = true;
    api<SimStatus>("/api/matches/demo/simulate")
      .then(value => { if (active) setStatus(value) })
      .catch(e => { if (active) setError(e instanceof Error ? e.message : "Admin access required") });
    return () => { active = false };
  }, [authenticated, isAdmin]);
  async function control(action: "start" | "" | "stop") {
    try { const path = action ? `/api/matches/demo/simulate/${action}` : "/api/matches/demo/simulate"; await api(path, { method: "POST" }); await refresh() }
    catch (e) { setError(e instanceof Error ? e.message : "Action failed") }
  }
  const accessMessage = !authenticated ? "Sign in with an admin account to control the demo simulator." : !isAdmin ? "Admin access required." : "";
  return <main className="dashboard"><Link href="/" className="btn btn-ghost" style={{ display: "inline-flex", alignItems: "center", gap: 7 }}><ArrowLeft size={16} />Live match</Link><div className="page-head" style={{ marginTop: 22 }}><div><div className="eyebrow">Restricted</div><h1>Demo controls</h1></div></div>{accessMessage && <div className="auth-error">{accessMessage} {!authenticated && <Link href="/login" style={{ color: "var(--lime)" }}>Login</Link>}</div>}{error && <div className="auth-error">{error}</div>}{!accessMessage && <section className="panel"><p>Simulator: <strong>{status?.running ? "Running" : "Stopped"}</strong></p><p style={{ color: "var(--muted)" }}>Last sequence: {status?.lastSeq ?? "—"}</p><div style={{ display: "flex", gap: 8 }}><button className="btn btn-lime" onClick={() => control("start")}>Start</button><button className="btn btn-ghost" onClick={() => control("stop")}>Stop</button><button className="btn btn-ghost" onClick={() => control("")}>Generate ball</button></div></section>}</main>;
}
