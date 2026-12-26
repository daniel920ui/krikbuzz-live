"use client";
import { useEffect, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { CircleUserRound, ArrowLeft } from "lucide-react";
import { api } from "@/lib/api";
import { clearSession, useAuthenticated, useStoredUserJson } from "@/lib/authSession";

type ProfileUser = { name: string; email: string; totalPoints?: number; role?: string };

function parseStoredUser(json: string): ProfileUser | null {
  try { const value = JSON.parse(json); return value && typeof value === "object" ? value as ProfileUser : null }
  catch { return null }
}

export default function Profile() {
  const router = useRouter();
  const authenticated = useAuthenticated();
  const storedJson = useStoredUserJson();
  const storedUser = parseStoredUser(storedJson);
  const [profile, setProfile] = useState<ProfileUser | null>(null);
  useEffect(() => {
    if (!authenticated) return;
    let active = true;
    api<ProfileUser>("/api/profile").then(data => { if (active) setProfile(data) }).catch(() => { });
    return () => { active = false };
  }, [authenticated]);
  const user = profile ?? storedUser;
  function logout() { clearSession(); router.replace("/login"); router.refresh(); }
  return <main className="dashboard"><Link href="/" className="btn btn-ghost" style={{ display: "inline-flex", alignItems: "center", gap: 7 }}><ArrowLeft size={16} />Live match</Link><section className="panel" style={{ marginTop: 22 }}><div className="brand"><span className="brand-mark"><CircleUserRound size={20} /></span>{user?.name || "Guest fan"}</div><p style={{ color: "var(--muted)" }}>{user?.email || "Sign in to track prediction points"}</p>{user ? <><p>Total prediction points: <strong>{user.totalPoints ?? 0}</strong></p><button className="btn btn-ghost" onClick={logout}>Logout</button></> : <Link className="btn btn-lime" href="/login">Login</Link>}</section></main>;
}
