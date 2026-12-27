"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { Activity, Bell, ChevronRight, CircleUserRound, LayoutDashboard, Search, Sparkles, Trophy, Zap } from "lucide-react";
import { API_BASE, api, token } from "@/lib/api";
import { useAuthenticated } from "@/lib/authSession";
import { deriveBattingState, currentCycleBalls, currentOverBalls, battingOrderForTeam, normalizePlayerName, type BatsmanStats } from "@/lib/battingState";
import { aggregateBowlers, currentBowlerFigures } from "@/lib/bowlerStats";
import { mergeDelivery, scoreFromDeliveries, MAX_DELIVERIES, type LiveDelivery } from "@/lib/liveDeliveries";

type Match = { id:string; teamA:string; teamB:string; status:string; format?:string; innings:number; runs:number; wickets:number; legalBalls:number; overs:string; runRate:string; recentBalls:{runs:number;wicket:boolean;seq:number;commentary:string}[]; striker?:BatsmanStats|null; nonStriker?:BatsmanStats|null };
type Ball = LiveDelivery & { type?:string; matchId?:string };
type ChatMessage = { username:string; text:string };

function formatOvers(legalBalls:number){
  const safe=Math.max(0,legalBalls);
  return `${Math.floor(safe/6)}.${safe%6}`;
}

export default function Home() {
  const [match,setMatch]=useState<Match|null>(null);
  const [balls,setBalls]=useState<Ball[]>([]);
  const [tab,setTab]=useState("Overview");
  const [chat,setChat]=useState<ChatMessage[]>([]);
  const [chatText,setChatText]=useState("");
  const [error,setError]=useState("");
  const [predictionMessage,setPredictionMessage]=useState("");
  const authenticated=useAuthenticated();
  const [searchOpen,setSearchOpen]=useState(false);
  const [notificationsOpen,setNotificationsOpen]=useState(false);
  const [searchQuery,setSearchQuery]=useState("");
  const [searchMatches,setSearchMatches]=useState<Match[]>([]);
  const [socketConnected,setSocketConnected]=useState(false);

  useEffect(()=>{
    api<Match[]>("/api/matches").then(setSearchMatches).catch(()=>{});
    let disposed=false;
    let socket:WebSocket|undefined;
    let retry:number|undefined;
    let socketConnected=false;
    let matchRefreshInFlight=false;
    let ballRefreshInFlight=false;
    let lastSeq=0;
    let lastAppliedSeq=0;

    const refreshMatch=async()=>{
      if(disposed || matchRefreshInFlight) return;
      matchRefreshInFlight=true;
      try{const latest=await api<Match>("/api/matches/demo");if(!disposed)setMatch(latest);}
      catch(e){if(!disposed)setError(e instanceof Error?e.message:"Unable to load match")}
      finally{matchRefreshInFlight=false}
    };

    const refreshBalls=async()=>{
      if(disposed || ballRefreshInFlight) return;
      ballRefreshInFlight=true;
      try{
        const response=await api<{balls:Ball[]}>(`/api/matches/demo/balls?since=${lastSeq}`);
        if(response.balls.length){
          const maxSeq=Math.max(...response.balls.map(ball=>ball.seq));
          lastSeq=Math.max(lastSeq,maxSeq);
          lastAppliedSeq=Math.max(lastAppliedSeq,maxSeq);
          // Same merge as the WebSocket: a delivery already in the feed is never counted twice.
          setBalls(current=>response.balls.reduce((feed,ball)=>mergeDelivery(feed,ball),current));
        }
      }catch{}
      finally{ballRefreshInFlight=false}
    };

    const connect=()=>{
      if(disposed) return;
      socket=new WebSocket(`${API_BASE.replace(/^http/, "ws")}/ws?matchId=demo&since=${lastSeq}`);
      socket.onopen=()=>{
        socketConnected=true;
        setSocketConnected(true);
        if(retry!==undefined){clearTimeout(retry);retry=undefined}
      };
      socket.onmessage=(event)=>{
        if(disposed) return;
        try{
          const message=JSON.parse(event.data);
          if(message.type=== "ball") {
            if(typeof message.seq!=="number") return;
            if(message.seq<=lastAppliedSeq){
              // Already counted: this frame can only upgrade the commentary of that delivery, it
              // never adds its runs or wickets a second time.
              setBalls(v=>mergeDelivery(v,message as Ball));
              return;
            }
            lastAppliedSeq=message.seq;
            lastSeq=Math.max(lastSeq,message.seq);
            setBalls(v=>mergeDelivery(v,message as Ball));
            // The live score is derived from the persisted deliveries, so only the innings marker
            // is taken from the frame: a replayed or duplicated frame cannot move the score twice.
            setMatch(current=>{
              if(!current || current.innings===message.innings) return current;
              return {...current,innings:message.innings};
            });
          }else if(message.type=== "chat"){
            setChat(v=>[...v,{username:message.username,text:message.text}]);
          }
        }catch{}
      };
      socket.onclose=()=>{
        socketConnected=false;
        setSocketConnected(false);
        if(!disposed && retry===undefined) retry=window.setTimeout(()=>{retry=undefined;connect()},5000);
      };
    };

    // Load the initial REST snapshot first so the socket can resume from its last sequence
    // without replaying historical deliveries into the live score deltas.
    Promise.allSettled([
      api<Match>("/api/matches/demo"),
      api<{balls:Ball[]}>("/api/matches/demo/balls?since=0"),
      api<{id:string;username:string;text:string;createdAt:string}[]>("/api/matches/demo/chat"),
    ]).then(results=>{
      if(disposed) return;
      if(results[0].status==="fulfilled") setMatch(results[0].value);
      else setError(results[0].reason instanceof Error?results[0].reason.message:"Unable to load match");
      if(results[1].status==="fulfilled"){
        const list=results[1].value.balls;
        setBalls(list.slice(-MAX_DELIVERIES));
        if(list.length){
          lastSeq=Math.max(...list.map(b=>b.seq));
          lastAppliedSeq=lastSeq;
        }
      }
      if(results[2].status==="fulfilled"){
        setChat(results[2].value.map(m=>({username:m.username,text:m.text})));
      }
      connect();
    });

    const fallbackRefresh=window.setInterval(()=>{
      if(!socketConnected){
        refreshMatch();
        refreshBalls();
      }
    },10000);

    return()=>{
      disposed=true;
      socketConnected=false;
      if(socket){socket.onclose=null;socket.close()}
      if(retry!==undefined)clearTimeout(retry);
      clearInterval(fallbackRefresh);
    };
  },[]);

  async function sendChat(){
    if(!chatText.trim()) return;
    if(!token()){setError("Sign in to join the fan zone");return;}
    try{await api(`/api/matches/demo/chat`,{method:"POST",body:JSON.stringify({text:chatText})});setChatText("");setError("");}
    catch(e){setError(e instanceof Error?e.message:"Unable to send message")}
  }

  async function submitPrediction(bucket:string){
    const legalBalls=match?.legalBalls??0;
    const currentOver=Math.floor(legalBalls/6);
    const targetOver=(legalBalls%6)===0?currentOver:currentOver+1;
    try{
      await api(`/api/matches/demo/predictions`,{method:"POST",body:JSON.stringify({innings:match?.innings||1,over:targetOver,bucket})});
      setError("");setPredictionMessage(`Prediction recorded for over ${targetOver+1}`);
    }catch(e){setPredictionMessage("");setError(e instanceof Error?e.message:"Prediction failed")}
  }

  const currentInnings=match?.innings??1;
  const currentInningsBalls=balls.filter(b=>b.innings===currentInnings);
  const latestBall=currentInningsBalls[currentInningsBalls.length-1];
  const bowler=normalizePlayerName(latestBall?.bowler)||"—";
  // Live striker/non-striker derived from the persisted delivery sequence using cricket strike
  // rules (odd runs rotate, end of over rotates, a wicket replaces only the dismissed batsman),
  // scoped to the current innings cycle so looped demo games never mix cycles.
  const cycleBalls=currentCycleBalls(balls as never, currentInnings);
  // The live score is a pure function of the persisted deliveries of the current cycle, so it is
  // identical after a browser refresh and cannot be moved twice by a repeated WebSocket frame.
  // If the newest delivery seen belongs to another (finished) cycle, the summary snapshot is used.
  const newestSeq=balls.length?balls[balls.length-1].seq:0;
  const cycleLastSeq=cycleBalls.length?cycleBalls[cycleBalls.length-1].seq:null;
  const scoreIsLive=cycleLastSeq!==null && cycleLastSeq===newestSeq;
  const cycleScore=scoreFromDeliveries(cycleBalls);
  const runs=scoreIsLive?cycleScore.runs:(match?.runs??0);
  const wickets=scoreIsLive?cycleScore.wickets:(match?.wickets??0);
  const legalBalls=scoreIsLive?cycleScore.legalBalls:(match?.legalBalls??0);
  const overs=formatOvers(legalBalls);
  const runRate=legalBalls===0?"0.00":(runs/(legalBalls/6)).toFixed(2);
  const battingOrder=battingOrderForTeam(currentInnings===2?match?.teamB:match?.teamA);
  const derivedBatting=deriveBattingState(cycleBalls as never, battingOrder);
  const striker=(cycleBalls.length?derivedBatting.striker:(match?.striker??derivedBatting.striker)) as BatsmanStats|null;
  const nonStriker=(cycleBalls.length?derivedBatting.nonStriker:(match?.nonStriker??derivedBatting.nonStriker)) as BatsmanStats|null;
  const strikerName=normalizePlayerName(striker?.name)||"—";
  const nonStrikerName=normalizePlayerName(nonStriker?.name)||"—";
  // Every batsman who has batted: the two at the crease are listed first, then all dismissed or
  // not-out batsmen with their own preserved figures.
  const otherBatters=derivedBatting.batters.filter(b=>b.batted && !b.striker && b.name!==nonStriker?.name);
  // Figures of the bowler who delivered the latest ball, aggregated from the current cycle's
  // persisted deliveries (mirrors MatchService.getScorecard: legal balls, runs conceded, wickets, economy).
  const bowlerFigures=currentBowlerFigures(cycleBalls);
  // Every bowler who has bowled in the innings, each with his own independent figures.
  const bowlingFigures=aggregateBowlers(cycleBalls);
  // "This over" shows only the current over of the current innings cycle: six legal deliveries
  // (plus any extras bowled in that over), never a previous demo cycle that reused the same over
  // number, and never the last 12 balls.
  const recentBalls=currentOverBalls(balls, match?.innings??1);

  return <div className="shell">
    <header className="topbar">
      <Link href="/" className="brand"><span className="brand-mark"><Zap size={20}/></span>KRIKBUZZ <span style={{color:"var(--lime)"}}>LIVE</span></Link>
      <nav className="nav"><Link className="active" href="/">Live</Link><Link href="/dashboard">Matches</Link><Link href="/predictions">Predictions</Link><Link href="/leaderboard">Leaderboard</Link><Link href="/ai-studio">AI Studio</Link></nav>
      <div className="actions">
        <div style={{position:"relative"}}>
          <button className="icon-btn" aria-label="Search" onClick={()=>{setSearchOpen(v=>!v);setNotificationsOpen(false)}}><Search size={17}/></button>
          {searchOpen&&<div style={{position:"absolute",right:0,top:"calc(100% + 8px)",width:280,padding:10,zIndex:30,background:"#111827",border:"1px solid #334155",borderRadius:8}}>
            <input aria-label="Search matches" value={searchQuery} onChange={e=>setSearchQuery(e.target.value)} placeholder="Search teams or match" style={{width:"100%",padding:"8px",boxSizing:"border-box"}}/> 
            <div style={{maxHeight:180,overflow:"auto",marginTop:8}}>{searchMatches.filter(m=>`${m.teamA} ${m.teamB} ${m.id}`.toLowerCase().includes(searchQuery.toLowerCase())).slice(0,8).map(m=><Link key={m.id} href="/dashboard" style={{display:"block",padding:"7px 4px",color:"inherit"}}>{m.teamA} vs {m.teamB}</Link>)}</div>
          </div>}
        </div>
        <div style={{position:"relative"}}>
          <button className="icon-btn" aria-label="Notifications" onClick={()=>{setNotificationsOpen(v=>!v);setSearchOpen(false)}}><Bell size={17}/></button>
          {notificationsOpen&&<div style={{position:"absolute",right:0,top:"calc(100% + 8px)",width:220,padding:12,zIndex:30,background:"#111827",border:"1px solid #334155",borderRadius:8}}>{socketConnected?"Live updates connected":"Live updates reconnecting"}</div>}
        </div>
        {authenticated?<Link className="icon-btn" href="/profile" aria-label="User profile"><CircleUserRound size={18}/></Link>:<Link className="btn btn-lime" href="/login">Join now</Link>}
      </div>
    </header>
    <main className="dashboard">
      <div className="page-head"><div><div className="eyebrow">Live match centre</div><h1>Cricket, in every moment.</h1></div><span className="live-tag"><span className="live-dot"/> LIVE NOW</span></div>
      {error&&<div className="auth-error">{error}</div>}
      <div className="live-grid">
        <div className="main-col">
          <section className="score-card">
            <div className="score-top"><span className="live-tag"><span className="live-dot"/> {match?.format?match.format.toUpperCase():"DEMO MATCH"} · {match?.status||"LIVE"}</span><span className="match-meta">Demo match · {match?.id||"demo"}</span></div>
            <div className="teams">
              <div className="team"><div className="team-name">{match?.teamA||"India"}</div><div className="flag">{(match?.teamA||"India").slice(0,3).toUpperCase()}</div></div>
              <div className="vs"><div className="score">{runs}<small>/{wickets}</small></div><small>{overs} OVERS</small></div>
              <div className="team"><div className="team-name">{match?.teamB||"Australia"}</div><div className="flag">{(match?.teamB||"Australia").slice(0,3).toUpperCase()}</div></div>
            </div>
            <div className="stats-row"><div className="stat"><span>Current RR</span><strong>{runRate}</strong></div><div className="stat"><span>Current innings</span><strong>{currentInnings}</strong></div><div className="stat"><span>Striker</span><strong>{strikerName}{striker?<span className="striker-star" aria-label="on strike">*</span>:null}</strong></div><div className="stat"><span>Non-striker</span><strong>{nonStrikerName}</strong></div><div className="stat"><span>Bowler</span><strong>{bowler}</strong></div></div>
          </section>
          <section className="panel" style={{marginTop:18}}>
            <div className="tabs" role="tablist" aria-label="Match sections">{["Overview","Commentary","Scorecard","Predictions","Fan Chat"].map(t=> <button key={t} role="tab" aria-selected={tab===t} className={tab===t?"active":""} onClick={()=>setTab(t)}>{t}</button>)}</div>
            {tab==="Overview"&&<><div className="panel-head"><h2>This over</h2><span>Live sequence</span></div><div className="ball-strip">{recentBalls.length?recentBalls.map((b,i)=>{const kind=b.wickets?"wicket":b.legal===false?"extra":b.runs>=4?"boundary":b.runs===0?"dot":"";const label=b.wickets?"Wicket":b.legal===false?`Extra (${b.runs})`:b.runs>=4?`Boundary (${b.runs})`:b.runs===0?"Dot ball":`${b.runs} run${b.runs===1?"":"s"}`;return <div key={b.seq||i} className={`ball ${kind}`} title={label} aria-label={label}>{b.wickets?"W":b.runs}</div>;}):<div className="ball dot" title="Waiting for live delivery">–</div>}</div></>}
            {tab==="Commentary"&&<><div className="panel-head"><h2>Ball-by-ball</h2><span>{balls.length} deliveries</span></div>{balls.length?balls.slice(-12).reverse().map(b=><div className="commentary-item" key={b.seq}><div className="over-ball">{b.over}.{b.ball}</div><p>{b.commentary}</p></div>):<p style={{color:"var(--muted)"}}>Waiting for deliveries…</p>}</>}
            {tab==="Scorecard"&&<>
              <div className="panel-head"><h2>Batting</h2><span>{runs}/{wickets} · {overs} overs</span></div>
              <div className="batsman-row header"><div>Batter</div><div>R</div><div>B</div><div>4s</div><div>6s</div><div>SR</div></div>
              {[striker,nonStriker].filter(Boolean).map((b,i)=><div className={`batsman-row ${b!.striker?"striker":""}`} key={b!.name+i} data-testid={b!.striker?"striker-row":"non-striker-row"}><div>{normalizePlayerName(b!.name)}{b!.striker&&<span className="striker-star" aria-label="on strike"> *</span>}<span className="batter-status">{b!.status}</span></div><div>{b!.runs}</div><div>{b!.balls}</div><div>{b!.fours}</div><div>{b!.sixes}</div><div>{b!.strikeRate}</div></div>)}
              {otherBatters.map(b=><div className={`batsman-row ${b.out?"out":""}`} key={b.name} data-testid="batter-row"><div>{normalizePlayerName(b.name)}<span className="batter-status">{b.status}</span></div><div>{b.runs}</div><div>{b.balls}</div><div>{b.fours}</div><div>{b.sixes}</div><div>{b.strikeRate}</div></div>)}
              <div className="batsman-row header bowler-row"><div>Bowler</div><div>O</div><div>R</div><div>W</div><div>Econ</div></div>
              {bowlingFigures.length===0&&<div className="batsman-row bowler-row" data-testid="bowler-row"><div>Bowler: {bowler}</div><div>{bowlerFigures?.overs??"—"}</div><div>{bowlerFigures?.runsConceded??"—"}</div><div>{bowlerFigures?.wickets??"—"}</div><div>{bowlerFigures?.economy??"—"}</div></div>}
              {bowlingFigures.map((b,i)=>{const isCurrent=b.name===bowlerFigures?.name;return <div className={`batsman-row bowler-row ${isCurrent?"striker":""}`} key={b.name} data-testid={isCurrent?"bowler-row":`bowler-row-${i}`}><div>{normalizePlayerName(b.name)}{isCurrent?<span className="striker-star" aria-label="current bowler">*</span>:null}</div><div>{isCurrent?bowlerFigures?.overs:b.overs}</div><div>{isCurrent?bowlerFigures?.runsConceded:b.runsConceded}</div><div>{isCurrent?bowlerFigures?.wickets:b.wickets}</div><div>{isCurrent?bowlerFigures?.economy:b.economy}</div></div>})}
            </>}
            {tab==="Predictions"&&<><div className="panel-head"><h2>Predict the next over</h2><span>Closes at over start</span></div><div className="prediction-options">{["0-5","6-10","11+"].map(b=><button key={b} disabled={!match} onClick={()=>submitPrediction(b)}>{b} runs</button>)}</div>{predictionMessage&&<div className="ai-answer" style={{marginTop:12}}>{predictionMessage}</div>}</>}
            {tab==="Fan Chat"&&<><div className="panel-head"><h2>Fan zone</h2><span>{chat.length} live</span></div><div className="chat-list">{chat.length?chat.map((m,i)=><div className="chat-message" key={i}><div className="avatar">{m.username.slice(0,2).toUpperCase()}</div><div><strong>{m.username}</strong><p>{m.text}</p></div></div>):<div className="chat-message"><div className="avatar">KB</div><div><strong>Krikbuzz</strong><p>Welcome to the live fan zone.</p></div></div>}</div><div className="chat-input"><input value={chatText} onChange={e=>setChatText(e.target.value)} onKeyDown={e=>e.key==="Enter"&&sendChat()} placeholder="Share the moment..."/><button className="btn btn-lime" onClick={sendChat}>Send</button></div></>}
          </section>
        </div>
        <aside className="right-col">
          <section className="panel"><div className="panel-head"><h2><Sparkles size={15} style={{display:"inline",marginRight:7,color:"var(--lime)"}}/>Ask the Match</h2><Link href="/ai-studio"><ChevronRight size={16}/></Link></div><p style={{color:"var(--muted)",fontSize:12}}>Ask about the score, wickets or last over.</p><Link href="/ai-studio" className="btn btn-ghost" style={{display:"block",textAlign:"center",marginTop:10}}>Open AI Studio</Link></section>
          <section className="panel"><div className="panel-head"><h2><Activity size={15} style={{display:"inline",marginRight:7,color:"var(--orange)"}}/>Match activity</h2><span>Live</span></div>{balls.slice(-4).reverse().map(b=><div className="commentary-item" key={b.seq}><div className="over-ball">{b.over}.{b.ball}</div><p>{b.commentary}</p></div>)}</section>
          <section className="panel"><div className="panel-head"><h2><Trophy size={15} style={{display:"inline",marginRight:7,color:"var(--lime)"}}/>Leaderboard</h2><Link href="/leaderboard"><ChevronRight size={16}/></Link></div><p style={{color:"var(--muted)",fontSize:12}}>Live prediction rankings</p></section>
        </aside>
      </div>
    </main>
    <nav className="bottom-nav"><Link href="/" className="active"><LayoutDashboard size={18}/>Live</Link><Link href="/dashboard"><Activity size={18}/>Matches</Link><Link href="/predictions"><Trophy size={18}/>Predict</Link><Link href="/ai-studio"><Sparkles size={18}/>AI</Link><Link href="/profile"><CircleUserRound size={18}/>Profile</Link></nav>
  </div>;
}
