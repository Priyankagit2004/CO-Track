import { useCallback, useEffect, useRef, useState } from "react";
import { accountHttp, errorMessage } from "./api";
import type { ViewProps } from "./App";

type Pso = {code:string;title:string;active:boolean;version:number};
type Link = {id:number;outcomeId:number;code:string;strength:number;justification:string;status:"DRAFT"|"APPROVED";version:number;approvedBy:string|null};
type Outcome = {id:number;number:number;description:string};
type PanelData = {department:string;catalog:Pso[];links:Link[];outcomes:Outcome[];canEdit:boolean;canApprove:boolean;canManage:boolean};
type Draft = Pick<Link,"outcomeId"|"code"|"strength"|"justification"> & Partial<Pick<Link,"id"|"version">>;
const empty = (outcomeId=0, code=""):Draft => ({outcomeId,code,strength:2,justification:""});

export default function PsoPanel({course, notify}:ViewProps) {
  const path=course ? `/courses/${course.id}/pso` : "";
  const [data,setData]=useState<PanelData|null>(null);
  const [draft,setDraft]=useState<Draft|null>(null);
  const [newCode,setNewCode]=useState("");
  const [newTitle,setNewTitle]=useState("");
  const [error,setError]=useState("");
  const [busy,setBusy]=useState(false);
  const request=useRef(0);
  const writeInFlight=useRef(false);
  const load=useCallback(async(quiet=false)=>{
    if(!path)return;
    const id=++request.current;
    try{
      const res=await accountHttp.get<PanelData>(path);
      if(request.current===id){setData(res.data);if(!quiet)setError("");}
    }catch(e){
      if(request.current===id&&!quiet)setError(await errorMessage(e));
    }
  },[path]);
  useEffect(()=>{
    setData(null);setDraft(null);setNewCode("");setNewTitle("");setError("");
    void load();
    const timer=window.setInterval(()=>{if(!document.hidden&&!writeInFlight.current)void load(true);},15000);
    return()=>{window.clearInterval(timer);request.current++;};
  },[load]);

  const write=async(action:()=>Promise<unknown>,completed?:()=>void)=>{
    if(writeInFlight.current)return;
    writeInFlight.current=true;request.current++;setBusy(true);setError("");
    try{await action();completed?.();await load(true);notify("CO–PSO changes saved.","success");}
    catch(e){setError(await errorMessage(e));await load(true);}
    finally{writeInFlight.current=false;setBusy(false);}
  };

  if(!course)return <div className="card p-5 text-sm text-muted">Select a subject to view its CO–PSO mappings.</div>;
  const catalog=data?.catalog??[];
  const labels=new Map(catalog.map(p=>[p.code,p]));
  const outcomes=data?.outcomes??[];
  const links=data?.links??[];
  const draftCurrent=links.find(l=>draft?.id===l.id);
  const staleDraft=draft?.id!=null && (!draftCurrent||draftCurrent.version!==draft.version);
  const active=catalog.filter(p=>p.active);
  return <section className="space-y-4">
    <header className="card p-4">
      <h2 className="text-xl font-semibold text-navy">CO–PSO mapping</h2>
      <p className="text-sm text-muted">Program-specific outcomes are configured by your department. These mappings are separate from PO1–PO11 attainment calculations.</p>
    </header>
    {error&&<p className="card border-warn p-3 text-sm text-warn" role="alert">{error} <button className="btn-outline ml-2" onClick={()=>void load()}>Refresh</button></p>}
    {!data&&!error&&<p role="status">Loading CO–PSO mappings…</p>}
    {data?.canManage&&<section className="card space-y-3 p-4">
      <h3 className="font-semibold text-navy">{data.department} PSO catalog</h3>
      <form className="flex flex-wrap gap-2" onSubmit={e=>{
        e.preventDefault();
        void write(()=>accountHttp.put(path+"/catalog",{code:newCode,title:newTitle,active:true}),()=>{setNewCode("");setNewTitle("");});
      }}>
        <label className="text-sm">Official code <input className="input" maxLength={24} required value={newCode} placeholder="PSO1" onChange={e=>setNewCode(e.target.value)} /></label>
        <label className="text-sm">Official title <input className="input" maxLength={240} required value={newTitle} onChange={e=>setNewTitle(e.target.value)} /></label>
        <button className="btn-primary" disabled={busy}>Add PSO</button>
      </form>
      {catalog.map(p=><div className="flex flex-wrap items-center gap-2 text-sm" key={p.code}>
        <b>{p.code}</b> {p.title} <span className="text-muted">{p.active?"Active":"Retired"}</span>
        <button className="btn-outline text-xs" disabled={busy} type="button" onClick={()=>{
          if(p.active&&!window.confirm("Retire this code for new edits? Existing mappings are preserved."))return;
          void write(()=>accountHttp.put(path+"/catalog",{...p,active:!p.active}));
        }}>{p.active?"Retire":"Restore"}</button>
      </div>)}
    </section>}
    {data&&catalog.length===0&&<p className="card p-4 text-sm text-muted">No PSOs are configured for this subject. A department administrator can add official codes and titles.</p>}
    {data?.canEdit&&active.length>0&&outcomes.length>0&&!draft&&<button className="btn-primary" type="button" disabled={busy} onClick={()=>setDraft(empty(outcomes[0].id,active[0].code))}>Add a mapping</button>}
    {draft&&data?.canEdit&&<form className="card space-y-3 p-4" onSubmit={e=>{
      e.preventDefault();
      void write(()=>accountHttp.put(path+"/links",draft),()=>setDraft(null));
    }}>
      <h3 className="font-semibold">{draft.id?"Edit mapping":"Add mapping"}</h3>
      <div className="flex flex-wrap gap-3">
        <label className="text-sm">Course outcome <select className="input" disabled={busy||draft.id!=null} value={draft.outcomeId} onChange={e=>setDraft({...draft,outcomeId:Number(e.target.value)})}>
          {outcomes.map(o=><option value={o.id} key={o.id}>CO{o.number}: {o.description.slice(0,60)}</option>)}
        </select></label>
        <label className="text-sm">Program-specific outcome <select className="input" disabled={busy||draft.id!=null} value={draft.code} onChange={e=>setDraft({...draft,code:e.target.value})}>
          {active.map(p=><option value={p.code} key={p.code}>{p.code}: {p.title}</option>)}
        </select></label>
        <label className="text-sm">Strength <select className="input" disabled={busy} value={draft.strength} onChange={e=>setDraft({...draft,strength:Number(e.target.value)})}>
          <option value={1}>1 · Low</option><option value={2}>2 · Medium</option><option value={3}>3 · High</option>
        </select></label>
      </div>
      <label className="block text-sm">Justification <textarea className="input w-full" rows={3} maxLength={1500} disabled={busy} value={draft.justification} onChange={e=>setDraft({...draft,justification:e.target.value})} /></label>
      {staleDraft&&<p role="status" className="text-sm text-warn">The saved mapping changed. Your draft is still here to copy. Cancel and open the latest record before applying your changes.</p>}
      <button className="btn-primary" disabled={busy||staleDraft}>Save draft</button>
      <button type="button" className="btn-outline ml-2" disabled={busy} onClick={()=>setDraft(null)}>Cancel</button>
    </form>}
    {data&&catalog.length>0&&links.length===0&&<p className="card p-4 text-sm text-muted">No CO–PSO mappings have been saved for this subject.</p>}
    {links.map(l=>{
      const o=outcomes.find(r=>r.id===l.outcomeId);
      const p=labels.get(l.code);
      return <article className="card space-y-2 p-4" key={l.id}>
        <h3 className="font-semibold text-navy">CO{o?.number??"?"} → {l.code}{p ? `: ${p.title}` : ""}</h3>
        <p className="text-sm">{o?.description}</p>
        <p className="text-sm text-muted">Strength {l.strength} · {l.status==="APPROVED"?"Approved":"Draft"} {l.approvedBy?`· ${l.approvedBy}`:""}{p?.active===false?" · Retired PSO":""}</p>
        {l.justification&&<p className="whitespace-pre-wrap text-sm">{l.justification}</p>}
        {data?.canEdit&&p?.active&&<button className="btn-outline" type="button" disabled={busy||draft!=null} onClick={()=>setDraft({ id:l.id, version:l.version, outcomeId:l.outcomeId, code:l.code, strength:l.strength, justification:l.justification })}>Edit</button>}
        {data?.canApprove&&l.status==="DRAFT"&&<button className="btn-primary ml-1" type="button" disabled={busy} onClick={()=>void write(()=>accountHttp.post(`${path}/links/${l.id}/approve`,{version:l.version}))}>Approve</button>}
        {data?.canEdit&&<button className="btn-outline ml-1" type="button" disabled={busy} onClick={()=>{
          if(window.confirm(`Remove the mapping to ${l.code}?`))void write(()=>accountHttp.delete(`${path}/links/${l.id}`,{params:{version:l.version}}));
        }}>Remove</button>}
      </article>;
    })}
  </section>;
}
