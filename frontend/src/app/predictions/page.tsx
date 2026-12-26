"use client";
import { useEffect,useState } from "react";
import Link from "next/link";
import { Trophy,ArrowLeft } from "lucide-react";
import { api } from "@/lib/api";

type MatchSummary={innings:number;overs:string;legalBalls:number};

export default function Predictions(){
  const [match,setMatch]=useState<MatchSummary|null>(null);
  const [message,setMessage]=useState("");
  useEffect(()=>{
    let active=true;
    api<MatchSummary>("/api/matches/demo").then(data=>{if(active)setMatch(data)}).catch(()=>{});
    return()=>{active=false};
  },[]);
  async function predict(bucket:string){
    if(!match) return;
    const currentOver=Math.floor(match.legalBalls/6);
    const targetOver=(match.legalBalls%6)===0?currentOver:currentOver+1;
    try{
      await api("/api/matches/demo/predictions",{method:"POST",body:JSON.stringify({innings:match.innings,over:targetOver,bucket})});
      setMessage(`Prediction recorded for over ${targetOver+1}`);
    }catch(e){setMessage(e instanceof Error?e.message:"Prediction failed")}
  }
  const nextOpenOver=match?((match.legalBalls%6)===0?Math.floor(match.legalBalls/6):Math.floor(match.legalBalls/6)+1):0;
  return <main className="dashboard"><Link href="/" className="btn btn-ghost" style={{display:"inline-flex",alignItems:"center",gap:7}}><ArrowLeft size={16}/>Live match</Link><div className="page-head" style={{marginTop:22}}><div><div className="eyebrow">Prediction arena</div><h1><Trophy size={26} style={{verticalAlign:"middle",marginRight:8,color:"var(--lime)"}}/>Next over</h1></div></div><section className="panel"><p style={{color:"var(--muted)"}}>{match?`Predict the runs for over ${nextOpenOver+1}.`:"Loading the current over…"}</p><div className="prediction-options">{["0-5","6-10","11+"].map(b=><button key={b} disabled={!match} onClick={()=>predict(b)}>{b} runs</button>)}</div>{message&&<div className="ai-answer" style={{marginTop:14}}>{message}</div>}</section></main>;
}
