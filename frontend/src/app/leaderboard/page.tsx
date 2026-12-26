"use client";
import { useEffect,useState } from "react";
import Link from "next/link";
import { Trophy,ArrowLeft } from "lucide-react";
import { api } from "@/lib/api";
export default function Leaderboard(){const [rows,setRows]=useState<{rank:number;username:string;totalPoints:number;correctPredictions:number;accuracy:number}[]>([]);useEffect(()=>{api<typeof rows>("/api/matches/demo/leaderboard").then(setRows).catch(()=>{})},[]);return <main className="dashboard"><Link href="/" className="btn btn-ghost" style={{display:"inline-flex",alignItems:"center",gap:7}}><ArrowLeft size={16}/>Live match</Link><div className="page-head" style={{marginTop:22}}><div><div className="eyebrow">Prediction arena</div><h1><Trophy size={26} style={{verticalAlign:"middle",marginRight:8,color:"var(--lime)"}}/>Leaderboard</h1></div></div><section className="panel">{rows.length?rows.map(r=><div className="batsman-row" key={r.rank}><div>#{r.rank} {r.username}</div><div>{r.totalPoints} pts</div><div>{r.correctPredictions}</div><div>{r.accuracy}%</div></div>):<p style={{color:"var(--muted)"}}>No prediction scores yet. Your first prediction could start the table.</p>}</section></main>}
