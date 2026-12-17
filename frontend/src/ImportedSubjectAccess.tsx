import { useEffect, useState } from "react";
import { accountHttp, errorMessage } from "./api";

type Member = {name:string; email:string; active:boolean};

export default function ImportedSubjectAccess({courseId, archived}:{courseId:number;archived:boolean}){
  const [members,setMembers]=useState<Member[]>([]);
  const [error,setError]=useState("");
  const [busy,setBusy]=useState("");
  useEffect(()=>{
    let active=true;
    setMembers([]);setError("");
    accountHttp.get<Member[]>(`/staff-roster/${courseId}/members`).then(r=>{
      if(active)setMembers(r.data);
    }).catch(async e=>{if(active)setError(await errorMessage(e));});
    return ()=>{active=false;};
  },[courseId]);
  if(!members.length&&!error)return null;
  return <details className="rounded border border-line p-3">
    <summary className="cursor-pointer font-semibold">Imported subject access ({members.length})</summary>
    <p className="mt-2 text-sm text-muted">These faculty can view the subject and its shared mapping. Division assignments and chairperson roles are managed separately.</p>
    {error&&<p role="alert" className="mt-2 text-sm text-warn">{error}</p>}
    <ul className="mt-2 divide-y divide-line">
      {members.map(p=><li key={p.email} className="flex flex-wrap items-center justify-between gap-2 py-2">
        <span>{p.name} <span className="text-sm text-muted">{p.email}{!p.active?" · Account disabled":""}</span></span>
        {!archived&&<button type="button" className="btn-outline" disabled={!!busy}
          onClick={async()=>{
            if(!window.confirm(`Remove ${p.name}'s imported access to this subject? Other roles and assignments will stay unchanged.`))return;
            setBusy(p.email);setError("");
            try{
              await accountHttp.delete(`/staff-roster/${courseId}/members/${encodeURIComponent(p.email)}`);
              setMembers(rows=>rows.filter(r=>r.email!==p.email));
            }catch(e){setError(await errorMessage(e));}
            finally{setBusy("");}
          }}>{busy===p.email?"Removing…":"Remove imported access"}</button>}
      </li>)}
    </ul>
  </details>;
}
