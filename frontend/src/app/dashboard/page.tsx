"use client";
import Link from "next/link";
import { useEffect,useState } from "react";
import { ArrowRight } from "lucide-react";
import { api } from "@/lib/api";
import RealMatches from "@/components/RealMatches";

type Match={id:string;teamA:string;teamB:string;status:string;runs:number;wickets:number;overs:string};

export default function Dashboard(){
  const [matches,setMatches]=useState<Match[]>([]);
  const [error,setError]=useState("");
  useEffect(()=>{let active=true;api<Match[]>("/api/matches").then(data=>{if(active)setMatches(data)}).catch(e=>{if(active)setError(e instanceof Error?e.message:"Unable to load matches")});return()=>{active=false}},[]);
  return <main className="dashboard">
    <div className="page-head"><div><div className="eyebrow">Match centre</div><h1>Live matches</h1></div></div>
    <RealMatches />
    <div className="page-head" style={{marginTop:28}}><div><div className="eyebrow">Simulated demo</div><h2>Demo match</h2></div></div>
    {error&&<div className="auth-error">{error}</div>}
    {matches.length===0&&!error&&<section className="score-card"><div className="panel-head"><h2>Loading matches</h2></div></section>}
    {matches.map(match=> <section className="score-card" key={match.id}>
      <div className="score-top"><span className="live-tag"><span className="live-dot"/> {match.status}</span><span className="match-meta">{match.id}</span></div>
      <div className="teams">
        <div className="team"><div className="team-name">{match.teamA}</div><div className="flag">{match.teamA.slice(0,3).toUpperCase()}</div></div>
        <div className="vs"><div className="score">{match.runs}<small>/{match.wickets}</small></div><small>{match.overs} OVERS</small></div>
        <div className="team"><div className="team-name">{match.teamB}</div><div className="flag">{match.teamB.slice(0,3).toUpperCase()}</div></div>
      </div>
      <Link href="/" className="btn btn-lime" style={{display:"inline-flex",alignItems:"center",gap:8}}>Open match centre <ArrowRight size={16}/></Link>
    </section>)}
  </main>
}
