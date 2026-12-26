"use client";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { Zap } from "lucide-react";
import { api } from "@/lib/api";
import { saveSession } from "@/lib/authSession";

export default function Signup(){
  const router=useRouter();
  const [name,setName]=useState("");const [email,setEmail]=useState("");const [password,setPassword]=useState("");const [error,setError]=useState("");
  async function submit(e:React.FormEvent){e.preventDefault();setError("");try{const r=await api<{token:string;user:{name:string}}>("/api/auth/signup",{method:"POST",body:JSON.stringify({name,email,password})});saveSession(r.token,r.user);router.replace("/");router.refresh();}catch(e){setError(e instanceof Error?e.message:"Signup failed")}}
  return <main className="auth-wrap"><form className="auth-card" onSubmit={submit}><div className="brand"><span className="brand-mark"><Zap size={20}/></span>KRIKBUZZ LIVE</div><h1>Join the fan zone</h1>{error&&<div className="auth-error">{error}</div>}<div className="field"><label>Name</label><input value={name} onChange={e=>setName(e.target.value)} required/></div><div className="field"><label>Email</label><input type="email" value={email} onChange={e=>setEmail(e.target.value)} required/></div><div className="field"><label>Password</label><input type="password" minLength={8} value={password} onChange={e=>setPassword(e.target.value)} required/></div><button className="btn btn-lime">Create account</button><p style={{textAlign:"center",color:"var(--muted)",fontSize:13}}>Already have an account? <Link href="/login" style={{color:"var(--lime)"}}>Login</Link></p></form></main>;
}
