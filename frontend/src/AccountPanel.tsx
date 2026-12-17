import { useCallback, useEffect, useMemo, useState } from "react";
import { accountHttp, errorMessage } from "./api";
import { academicYearKey, formatAcademicYear } from "./academicYear";
import { isManager, ROLE_NAMES, ROLES } from "./types";
import type { Course, Profile, Role } from "./types";
import { AcademicYearPanel } from "./AcademicYearPanel";
import AuditPanel from "./AuditPanel";
import ImportedSubjectAccess from "./ImportedSubjectAccess";

type Assignment = {
  division: string;
  email: string;
  name?: string;
  active?: boolean;
  chair: boolean;
  coordinator?: boolean;
  can_edit?: boolean;
  can_approve?: boolean;
  can_upload?: boolean;
  effective_from?: string|null;
  effective_until?: string|null;
};
type Upload = {division:string;assessment:string;uploaded_by:string;uploaded_at:string};
type SubjectRole = {
  role: "CHAIRPERSON"|"SUBJECT_COORDINATOR";
  email: string;
  canApprove?: boolean;
  canMap?: boolean;
  divisions?: string[];
  divisionDraft?: string;
  effectiveFrom?: string|null;
  effectiveUntil?: string|null;
};
type FacultySubjectAssignment = {
  courseId: number;
  code: string;
  name: string;
  semester?: number;
  roles: string[];
  divisions: string[];
};
type FacultyMember = Profile & {
  subjects?: FacultySubjectAssignment[];
};
const SUBJECT_ROLES=["CHAIRPERSON","SUBJECT_COORDINATOR"] as const;
type AssignmentHistory = {
  division:string;
  email:string;
  replaced_by:string;
  replaced_at:string;
  effective_from?:string|null;
  effective_until?:string|null;
};
type Workflow = {division:string;assessment:string;status:string;updated_at?:string};
type WorkflowAction = "submit"|"review"|"finalize"|"reopen";
type Progress = {assignments:Assignment[];required:string[];uploads:Upload[];workflow?:Workflow[]};
type CourseProgress = Progress & {id:number;code:string;name:string;semester:number;year?:string;academicYear?:string;academic_year?:string;department?:string;approved_mappings:number};
type WorkspaceTab = "overview" | "subject" | "people" | "years";

const EXAMS = ["T1", "T2", "ESE", "PR_OR"];
const BLANK:Progress = {assignments:[],required:[],uploads:[]};
const formatExam=(exam:string)=>exam==="ESE"?"End-Sem":exam==="PR_OR"?"Practical / Oral":exam;
const yearOf=(d:CourseProgress)=>academicYearKey(d.academicYear??d.academic_year??d.year);
const displayRoles=(person:Profile)=>(person.roles?.length?person.roles:[person.role].filter(Boolean)).map(r=>ROLE_NAMES[r]??r).join(", ") || "No role";
const formatSubjectRole=(role:string)=>role==="CHAIRPERSON"?"Chairperson":role==="SUBJECT_COORDINATOR"?"Subject Coordinator":(ROLE_NAMES[role as Role]??role);
const statusBadgeClass=(status:string)=>{
  if(status==="FINALIZED"||status==="complete")return "border-emerald-200 bg-emerald-50 text-emerald-800";
  if(status==="UPLOADED"||status==="SUBMITTED"||status==="UNDER_REVIEW"||status==="pending")return "border-amber-200 bg-amber-50 text-amber-800";
  return "border-line bg-page text-muted";
};

function progressCount(data:Progress){
  const done=data.assignments.flatMap(row=>data.required.map(exam=>data.uploads.some(u=>u.division===row.division&&u.assessment===exam))).filter(Boolean).length;
  const required=data.assignments.length*data.required.length;
  return {done,required,status:required===0?"setup":done===required?"complete":"pending"};
}

function Completion({data,actions}:{data:Progress;actions?:(division:string,assessment:string,status:string)=>React.ReactNode}){
  const counts=progressCount(data);
  if(!counts.required)return <p className="text-muted">No assignments or required assessments have been set.</p>;
  return <div className="space-y-2">
    <p><b>{Math.round(100*counts.done/counts.required)}%</b> · {counts.done}/{counts.required} required uploads</p>
    {data.assignments.map(row=><div className="rounded border p-2.5" key={row.division}>
      <p className="font-semibold">Division {row.division}: {row.name??row.email}{row.active===false?" (access revoked)":""}{row.chair?" · Chairperson":""}{row.coordinator?" · Coordinator":""}</p>
      <div className="mt-1.5 space-y-1">
        {data.required.map(exam=>{
          const upload=data.uploads.find(x=>x.division===row.division&&x.assessment===exam);
          const workflow=data.workflow?.find(x=>x.division===row.division&&x.assessment===exam);
          const status=workflow?.status?.toUpperCase().replace(/ /g,"_")??(upload?"UPLOADED":"NOT_STARTED");
          const title=status.toLowerCase().replace(/_/g," ");
          return <div className="flex flex-wrap items-center gap-2 text-sm" key={exam}>
            <span className={`rounded border px-2 py-0.5 text-xs font-medium capitalize ${statusBadgeClass(status)}`}>{title}</span>
            <span className={upload?"text-success":"text-warn"}>
              {formatExam(exam)}{upload?` · ${upload.uploaded_by}`:""}
              {(workflow?.updated_at??upload?.uploaded_at)&&` · ${String(workflow?.updated_at??upload?.uploaded_at).replace("T"," ").slice(0,16)}`}
            </span>
            {actions?.(row.division,exam,status)}
          </div>;
        })}
      </div>
    </div>)}
  </div>;
}

export default function AccountPanel({account,courses,courseId,writableDivisions,canManageSubjectMappings,onSelect,onChanged}:{
  account:Profile;
  courses:Course[];
  courseId:number|null;
  writableDivisions:string[];
  canManageSubjectMappings:boolean;
  onSelect:(id:number,tab?:"mapping"|"attainment")=>void;
  onChanged?:()=>void;
}){
  const superAdmin=account.role==="SUPER_ADMIN";
  const manager=isManager(account.role);
  const overview=manager||account.role==="HOD";
  const defaultTab:WorkspaceTab=manager?(courseId?"subject":"overview"):"overview";
  const [tab,setTab]=useState<WorkspaceTab>(defaultTab);
  const [faculty,setFaculty]=useState<FacultyMember[]>([]);
  const [progress,setProgress]=useState<Progress>(BLANK);
  const [mappingFinalized,setMappingFinalized]=useState<boolean|null>(null);
  const [subjectRoles,setSubjectRoles]=useState<SubjectRole[]>([]);
  const [department,setDepartment]=useState<CourseProgress[]>([]);
  const [rows,setRows]=useState<Assignment[]>([]);
  const [labels,setLabels]=useState<string[]>([]);
  const [newDivision,setNewDivision]=useState("");
  const [required,setRequired]=useState<string[]>([]);
  const [message,setMessage]=useState("");
  const [problem,setProblem]=useState("");
  const [busy,setBusy]=useState(false);
  const [loading,setLoading]=useState(false);
  const [subjectSearch,setSubjectSearch]=useState("");
  const [semester,setSemester]=useState("");
  const [divisionFilter,setDivisionFilter]=useState("");
  const [facultyFilter,setFacultyFilter]=useState("");
  const [statusFilter,setStatusFilter]=useState("");
  const [accountSearch,setAccountSearch]=useState("");
  const [facultySubjectFilter,setFacultySubjectFilter]=useState("");
  const [edit,setEdit]=useState("");
  const [email,setEmail]=useState("");
  const [name,setName]=useState("");
  const [personDepartment,setPersonDepartment]=useState(account.department??"");
  const [password,setPassword]=useState("");
  const [roles,setRoles]=useState<Role[]>(["SUBJECT_COORDINATOR"]);
  const [current,setCurrent]=useState("");
  const [next,setNext]=useState("");
  const [reset,setReset]=useState("");
  const [temporary,setTemporary]=useState("");
  const [subjectRevokeEmail,setSubjectRevokeEmail]=useState("");
  const [memberSubjects,setMemberSubjects]=useState<FacultySubjectAssignment[]>([]);
  const [selectedSubjectId,setSelectedSubjectId]=useState<string>("");
  const [selectedSubjectRole,setSelectedSubjectRole]=useState<string>("ALL");
  const [loadingSubjects,setLoadingSubjects]=useState(false);
  const [history,setHistory]=useState<AssignmentHistory[]>([]);
  const [transferRole,setTransferRole]=useState<Role>("HOD");
  const [transferFrom,setTransferFrom]=useState("");
  const [transferTo,setTransferTo]=useState("");
  const [transferReason,setTransferReason]=useState("");
  const currentCourse=courses.find(c=>c.id===courseId);
  const archived=!!currentCourse?.archived;
  const availableRoles=ROLES.filter(role=>role!=="TEACHER"&&(superAdmin||!isManager(role)));

  useEffect(()=>{
    if(manager&&courseId)setTab("subject");
    else if(!manager&&(tab==="subject"||tab==="people"||tab==="years"))setTab("overview");
  },[courseId,manager]);

  const refresh=useCallback(async(valid:()=>boolean=()=>true)=>{
    const [f,p,d,finalization,grants,past]=await Promise.all([
      manager?accountHttp.get<FacultyMember[]>("/account/faculty").then(r=>r.data):Promise.resolve([]),
      courseId?accountHttp.get<Progress>(`/account/progress/${courseId}`).then(r=>r.data):Promise.resolve(BLANK),
      overview?accountHttp.get<CourseProgress[]>("/account/progress").then(r=>r.data):Promise.resolve([]),
      courseId?accountHttp.get<{finalized:boolean}>(`/courses/${courseId}/mapping-finalization`).then(r=>r.data.finalized):Promise.resolve(null),
      manager&&courseId?accountHttp.get<SubjectRole[]>(`/account/subject-roles/${courseId}`).then(r=>r.data):Promise.resolve([]),
      manager&&courseId?accountHttp.get<AssignmentHistory[]>(`/account/assignment-history/${courseId}`).then(r=>r.data):Promise.resolve([]),
    ]);
    if(!valid())return;
    setFaculty(f);setProgress(p);setMappingFinalized(finalization);setSubjectRoles(grants);setHistory(past);setRows(p.assignments);setLabels(p.assignments.map(a=>a.division));setRequired(p.required);setDepartment(d);
  },[courseId,manager,overview]);

  useEffect(()=>{
    let valid=true;
    setLoading(true);setProblem("");setProgress(BLANK);setMappingFinalized(null);setSubjectRoles([]);setHistory([]);setRows([]);setLabels([]);setRequired([]);
    void refresh(()=>valid).catch(async e=>{if(valid)setProblem(await errorMessage(e));}).finally(()=>{if(valid)setLoading(false);});
    return()=>{valid=false;};
  },[refresh]);

  const run=async(fn:()=>Promise<unknown>)=>{
    setBusy(true);setMessage("");setProblem("");
    try{await fn();setMessage("Saved.");await refresh();}
    catch(e){setProblem(await errorMessage(e));}
    finally{setBusy(false);}
  };

  const openSubjectRevoker=async(person:Profile)=>{
    setReset("");
    setSubjectRevokeEmail(person.email);
    setMemberSubjects([]);
    setSelectedSubjectId("");
    setSelectedSubjectRole("ALL");
    setLoadingSubjects(true);
    setProblem("");
    try{
      const {data}=await accountHttp.get<FacultySubjectAssignment[]>(`/account/faculty/${encodeURIComponent(person.email)}/subjects`);
      setMemberSubjects(data);
      if(data.length>0)setSelectedSubjectId(String(data[0].courseId));
    }catch(e){
      setProblem(await errorMessage(e));
    }finally{
      setLoadingSubjects(false);
    }
  };

  const handleRowAction=async(person:Profile,action:string)=>{
    if(!action)return;
    if(action==="appoint-chairperson"){
      const id=Number(facultySubjectFilter);
      if(!id||!person.active||!(person.roles??[person.role]).includes("CHAIRPERSON"))return;
      if(!window.confirm(`Appoint ${person.name} as Chairperson of the selected subject with mapping approval permission?`))return;
      await run(async()=>{
        const {data:existing}=await accountHttp.get<SubjectRole[]>(`/account/subject-roles/${id}`);
        const chair=existing.find(r=>r.role==="CHAIRPERSON");
        if(chair&&chair.email.toLowerCase()!==person.email.toLowerCase()){
          throw new Error("This subject already has a Chairperson. Use Subject Setup to change the appointment.");
        }
        if(!chair)await accountHttp.put(`/account/subject-roles/${id}`,[...existing,{
          role:"CHAIRPERSON",email:person.email,canApprove:true,canMap:false,divisions:[]
        }]);
        const {data:updated}=await accountHttp.get<FacultySubjectAssignment[]>(`/account/faculty/${encodeURIComponent(person.email)}/subjects`);
        if(!updated.some(s=>s.courseId===id&&s.roles.includes("CHAIRPERSON")))throw new Error("Chairperson appointment could not be verified.");
        onChanged?.();
      });
      return;
    }
    if(action==="edit"){
      setEdit(person.email);setEmail(person.email);setName(person.name);
      setRoles(person.roles?.length?person.roles:["SUBJECT_COORDINATOR"]);
      setPersonDepartment(person.department??"");setPassword("");setReset("");setSubjectRevokeEmail("");
      return;
    }
    if(action==="reset"){
      setSubjectRevokeEmail("");setReset(person.email);setTemporary("");
      return;
    }
    if(action==="subject-access"){
      await openSubjectRevoker(person);
      return;
    }
    if(action==="toggle-access"){
      const nextActive=!person.active;
      const grantRoles=nextActive?(person.roles?.length?person.roles:["SUBJECT_COORDINATOR"]):undefined;
      if(!window.confirm(`${nextActive?"Grant":"Revoke"} account access for ${person.name}?`))return;
      await run(()=>accountHttp.put(`/account/faculty/${encodeURIComponent(person.email)}/access`,{
        active:nextActive,
        roles:grantRoles,
        role:grantRoles?.[0],
      }));
      return;
    }
    if(action==="delete"){
      if(person.active){
        setProblem("Revoke access for this account before deleting it.");
        return;
      }
      if(!window.confirm(`Permanently delete revoked account ${person.email}? This removes its roles and subject assignments.`))return;
      await run(async()=>{
        await accountHttp.delete(`/account/faculty/${encodeURIComponent(person.email)}`);
        if(subjectRevokeEmail===person.email)setSubjectRevokeEmail("");
        if(reset===person.email)setReset("");
        if(edit===person.email)clear();
      });
    }
  };

  const workflowActions=(division:string,assessment:string,status:string)=>{
    if(!courseId||archived)return null;
    const choices:WorkflowAction[]=[];
    if(account.role==="SUBJECT_COORDINATOR"&&writableDivisions.includes(division)&&["UPLOADED","DRAFT"].includes(status))choices.push("submit");
    if(account.role==="SUBJECT_COORDINATOR"){
      if(status==="SUBMITTED")choices.push("review");
      if(status==="UNDER_REVIEW")choices.push("finalize");
      if(["SUBMITTED","UNDER_REVIEW","FINALIZED"].includes(status))choices.push("reopen");
    }
    return choices.map(action=><button key={action} type="button" className="btn-outline capitalize text-xs" disabled={busy} onClick={()=>{
      const reason=action==="reopen"?window.prompt("Enter the reason for reopening this finalized submission.")?.trim():undefined;
      if(action==="reopen"&&!reason)return;
      if(action==="finalize"&&!window.confirm(`Finalize ${assessment} for division ${division}?`))return;
      void run(()=>accountHttp.put(`/courses/${courseId}/submissions`,{division,assessment,action,reason}));
    }}>{action}</button>);
  };

  const clear=()=>{setEdit("");setName("");setEmail("");setPersonDepartment(account.department??"");setRoles(["SUBJECT_COORDINATOR"]);setPassword("");};
  const addDivision=()=>{
    const label=newDivision.trim().toUpperCase();
    if(!/^[A-Z0-9][A-Z0-9-]{0,11}$/.test(label)){setProblem("Use 1–12 letters, numbers, or hyphens for the division label.");return;}
    if(labels.includes(label)){setProblem(`Division ${label} is already listed.`);return;}
    setLabels(prev=>[...prev,label].sort());setNewDivision("");setProblem("");
  };

  const departmentCourses=useMemo(()=>department.filter(d=>courses.some(c=>c.id===d.id)),[department,courses]);
  const filterOptions=useMemo(()=>{
    const names=new Map<string,string>();
    departmentCourses.flatMap(d=>d.assignments).forEach(a=>names.set(a.email,a.name??a.email));
    return {
      semesters:[...new Set(departmentCourses.map(d=>d.semester))].sort((a,b)=>a-b),
      divisions:[...new Set(departmentCourses.flatMap(d=>d.assignments.map(a=>a.division)))].sort(),
      teachers:[...names.entries()].sort((a,b)=>a[1].localeCompare(b[1]))
    };
  },[departmentCourses]);

  const facultySubjectOptions=useMemo(()=>{
    const map=new Map<number,{courseId:number;code:string;name:string}>();
    for(const c of courses){
      map.set(c.id,{courseId:c.id,code:c.code,name:c.name});
    }
    for(const f of faculty){
      for(const s of f.subjects??[]){
        if(!map.has(s.courseId)){
          map.set(s.courseId,{courseId:s.courseId,code:s.code,name:s.name});
        }
      }
    }
    return Array.from(map.values()).sort((a,b)=>a.code.localeCompare(b.code));
  },[courses,faculty]);

  const filteredFaculty=useMemo(()=>{
    const q=accountSearch.trim().toLowerCase();
    return faculty.filter(f=>{
      const matchesSubject=!facultySubjectFilter||(f.subjects??[]).some(s=>String(s.courseId)===facultySubjectFilter);
      if(!matchesSubject)return false;
      if(!q)return true;
      const subjectText=(f.subjects??[]).map(s=>`${s.code} ${s.name} ${s.roles.map(formatSubjectRole).join(" ")}`).join(" ");
      return `${f.name} ${f.email} ${f.department} ${displayRoles(f)} ${subjectText}`.toLowerCase().includes(q);
    });
  },[faculty,facultySubjectFilter,accountSearch]);

  const filtered=departmentCourses.flatMap(d=>{
    if(subjectSearch&&!([d.code,d.name,d.department].join(" ").toLowerCase().includes(subjectSearch.toLowerCase().trim())))return [];
    if(semester&&String(d.semester)!==semester)return [];
    const assignments=d.assignments.filter(a=>(!divisionFilter||a.division===divisionFilter)&&(!facultyFilter||a.email===facultyFilter));
    if((divisionFilter||facultyFilter)&&!assignments.length)return [];
    const row={...d,assignments};
    const counts=progressCount(row);
    const mappedStatuses=assignments.flatMap(a=>row.required.map(exam=>{
      const status=row.workflow?.find(w=>w.division===a.division&&w.assessment===exam)?.status;
      return status?.toUpperCase().replace(/ /g,"_")??(row.uploads.some(u=>u.division===a.division&&u.assessment===exam)?"UPLOADED":"NOT_STARTED");
    }));
    return !statusFilter||counts.status===statusFilter||mappedStatuses.includes(statusFilter)?[{row,counts}]:[];
  });

  const totals=filtered.reduce((sum,{counts})=>({
    complete:sum.complete+(counts.status==="complete"?1:0),
    required:sum.required+counts.required,
    uploads:sum.uploads+counts.done,
  }),{complete:0,required:0,uploads:0});

  const tabs: { key: WorkspaceTab; label: string; show: boolean }[] = [
    { key: "overview", label: manager ? "Department Tracker" : "My Progress", show: true },
    { key: "subject", label: "Subject Setup", show: !!courseId },
    { key: "people", label: "Faculty & Roles", show: manager },
    { key: "years", label: "Years & Audit", show: manager },
  ];

  const activeSubjectItem=memberSubjects.find(item=>String(item.courseId)===selectedSubjectId);

  return <section className="space-y-5">
    <div className="flex flex-wrap items-start justify-between gap-3">
      <div>
        <h1 className="text-xl font-bold text-navy">{ROLE_NAMES[account.role]} workspace</h1>
        <p className="text-sm text-muted">
          {account.role==="HOD"
            ?"Read-only oversight of mappings, submissions, and attainment."
            :manager
              ?"Manage subject roles, division uploads, faculty accounts, and academic years."
              :"Track submission progress, mapping status, and attainment for your assigned subjects."}
        </p>
      </div>
      <details className="card px-3 py-2 text-sm">
        <summary className="cursor-pointer font-medium text-navy">My password</summary>
        <form className="mt-3 flex flex-wrap gap-2" onSubmit={e=>{e.preventDefault();void run(async()=>{await accountHttp.post("/account/password",{current,next});window.location.reload();});}}>
          <input className="input" aria-label="Current password" placeholder="Current password" type="password" autoComplete="current-password" required value={current} onChange={e=>setCurrent(e.target.value)}/>
          <input className="input" aria-label="New password" placeholder="New password" type="password" autoComplete="new-password" minLength={12} maxLength={72} required value={next} onChange={e=>setNext(e.target.value)}/>
          <button className="btn-outline" disabled={busy}>Change password</button>
        </form>
      </details>
    </div>

    {overview&&<div className="grid grid-cols-2 gap-3">
      <div className="card p-3">
        <div className="text-xs font-medium text-muted">Subjects</div>
        <div className="mt-1 text-lg font-bold text-navy">{departmentCourses.length}</div>
      </div>
      <div className="card p-3">
        <div className="text-xs font-medium text-muted">Subjects with all marks uploaded</div>
        <div className="mt-1 text-lg font-bold text-emerald-700">{departmentCourses.filter(d=>progressCount(d).status==="complete").length}</div>
      </div>
    </div>}

    <div role="tablist" aria-label="Workspace sections" className="flex flex-wrap gap-1 border-b border-line pb-2">
      {tabs.filter(t=>t.show).map(t=><button key={t.key} type="button" role="tab" aria-selected={tab===t.key}
        onClick={()=>setTab(t.key)}
        className={`rounded px-3 py-1.5 text-sm font-medium ${tab===t.key?"bg-navy text-white":"bg-white text-muted hover:bg-page hover:text-navy"}`}>
        {t.label}
      </button>)}
    </div>

    {loading&&<p role="status">Loading workspace…</p>}
    {message&&<p role="status" className="card p-3 text-success">{message}</p>}
    {problem&&<p role="alert" className="card p-3 text-warn">{problem}</p>}

    {tab==="subject"&&courseId&&<section className="card space-y-4 p-4">
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-line pb-3">
        <div>
          <h2 className="text-base font-bold text-navy">{currentCourse?.name??"Selected subject"}</h2>
          <p className="text-xs text-muted">
            {currentCourse?`${currentCourse.year} · Semester ${currentCourse.semester}`:""}
            {archived?" · Archived (read-only)":""}
          </p>
        </div>
        {mappingFinalized!==null&&<div className="flex flex-wrap items-center gap-2">
          <span className={`rounded border px-2.5 py-0.5 text-xs font-medium ${mappingFinalized?"border-emerald-200 bg-emerald-50 text-emerald-800":"border-line bg-page text-navy"}`}>
            Mapping: {mappingFinalized?"Finalized":"Open"}
          </span>
          {account.role==="SUBJECT_COORDINATOR"&&!archived&&canManageSubjectMappings&&<button type="button" className="btn-outline text-xs" disabled={busy} onClick={()=>{
            const action=mappingFinalized?"reopen":"finalize";
            const reason=mappingFinalized?window.prompt("Enter the reason for reopening this subject mapping.")?.trim():undefined;
            if(mappingFinalized&&!reason)return;
            if(!mappingFinalized&&!window.confirm("Finalize the approved subject mapping? It will be locked for editing."))return;
            void run(()=>accountHttp.put(`/courses/${courseId}/mapping-finalization`,{action,reason}));
          }}>{mappingFinalized?"Reopen subject mapping":"Finalize subject mapping"}</button>}
        </div>}
      </div>

      {manager&&<ImportedSubjectAccess key={courseId} courseId={courseId} archived={archived}/>}

      <div className="space-y-2">
        <h3 className="text-sm font-semibold text-navy">Division &amp; assessment status</h3>
        <Completion data={progress} actions={workflowActions}/>
      </div>

      {manager&&!archived&&<div className="grid gap-4 pt-2 lg:grid-cols-2">
        <div className="space-y-3 rounded border p-3.5">
          <div>
            <h3 className="font-semibold text-navy">1. Subject oversight roles</h3>
            <p className="text-xs text-muted">Appoint one chairperson and coordinators. Leave divisions blank for all divisions, or list codes such as A, B. Oversight does not automatically grant marks upload.</p>
          </div>
          {SUBJECT_ROLES.map(role=>{
            const entries=subjectRoles.map((entry,index)=>({entry,index})).filter(x=>x.entry.role===role);
            const eligible=faculty.filter(f=>f.active&&(!currentCourse?.department||currentCourse.department===f.department)&&(f.roles??[f.role]).includes(role));
            const add=()=>setSubjectRoles(prev=>[...prev,{role,email:"",canApprove:false,canMap:false,divisions:[]}]);
            return <fieldset key={role} className="space-y-2 rounded border p-3">
              <legend className="text-sm font-semibold">{role==="CHAIRPERSON"?"Chairperson":"Subject coordinators"}</legend>
              {entries.map(({entry,index},position)=>{
                const patch=(value:Partial<SubjectRole>)=>setSubjectRoles(prev=>prev.map((x,i)=>i===index?{...x,...value}:x));
                const available=eligible.filter(f=>!entries.some(x=>x.index!==index&&x.entry.email===f.email));
                return <div className="flex flex-wrap items-end gap-2" key={index}>
                  <label className="text-xs font-medium">{ROLE_NAMES[role]}{role==="SUBJECT_COORDINATOR"?" "+(position+1):""}
                    <select className="input mt-1 block" value={entry.email} onChange={e=>patch({email:e.target.value,canMap:false,canApprove:false})}>
                      <option value="">Select faculty</option>
                      {entry.email&&!available.some(f=>f.email===entry.email)&&<option value={entry.email}>{entry.email} (not available)</option>}
                      {available.map(f=><option key={f.email} value={f.email}>{f.name} ({f.email})</option>)}
                    </select>
                  </label>
                  <label className="text-xs font-medium">Divisions (optional)
                    <input className="input mt-1 block" placeholder="e.g. A, B, P" value={entry.divisionDraft??entry.divisions?.join(", ")??""}
                      onChange={e=>patch({divisionDraft:e.target.value})}/>
                  </label>
                  <label className="text-xs font-medium">Effective from <input className="input mt-1 block" type="date" value={entry.effectiveFrom??""} onChange={e=>patch({effectiveFrom:e.target.value||null})}/></label>
                  <label className="text-xs font-medium">Effective until <input className="input mt-1 block" type="date" min={entry.effectiveFrom??undefined} value={entry.effectiveUntil??""} onChange={e=>patch({effectiveUntil:e.target.value||null})}/></label>
                  {role==="CHAIRPERSON"
                    ?<label className="text-xs"><input type="checkbox" checked={!!entry.canApprove} onChange={e=>patch({canApprove:e.target.checked})}/> Can approve mappings</label>
                    :<label className="text-xs"><input type="checkbox" checked={!!entry.canMap} onChange={e=>patch({canMap:e.target.checked})}/> Can edit and approve mappings</label>}
                  <button type="button" className="btn-outline text-xs" onClick={()=>setSubjectRoles(prev=>prev.filter((_,i)=>i!==index))}>Remove</button>
                </div>;
              })}
              {(role!=="CHAIRPERSON"||!entries.length)&&<button type="button" className="btn-outline text-xs" disabled={busy||loading}
                onClick={add}>{role==="CHAIRPERSON"?"Add chairperson":"Add coordinator"}</button>}
            </fieldset>;
          })}
          <button className="btn-outline" disabled={busy||loading} onClick={()=>{
            if(subjectRoles.some(r=>!r.email)){setProblem("Select faculty for every oversight row, or remove the empty row.");return;}
            const prepared=subjectRoles.map(({divisionDraft,divisions,...grant})=>({
              ...grant, divisions:divisionDraft===undefined?(divisions??[]):divisionDraft.split(/[\s,]+/).map(d=>d.trim().toUpperCase()).filter(Boolean),
            }));
            if(prepared.some(r=>r.divisions.some(d=>!/^[A-Z0-9][A-Z0-9_-]{0,11}$/.test(d))||new Set(r.divisions).size!==r.divisions.length)){
              setProblem("Use unique division labels with 1–12 letters, numbers, hyphens, or underscores, separated by commas.");return;
            }
            if(window.confirm("Save the chairperson and coordinator appointments for this subject?"))
              void run(()=>accountHttp.put(`/account/subject-roles/${courseId}`,prepared));
          }}>Save oversight roles</button>
        </div>

        <div className="space-y-4 rounded border p-3.5">
          <div className="space-y-3">
            <div>
              <h3 className="font-semibold text-navy">2. Division upload owners</h3>
              <p className="text-xs text-muted">Assign division owners and enable Upload marks for each division.</p>
            </div>
            <div className="flex flex-wrap gap-2">
              <input className="input" aria-label="New division code" placeholder="Division label, e.g. P" maxLength={12} value={newDivision} onChange={e=>setNewDivision(e.target.value)} onKeyDown={e=>{if(e.key==="Enter"){e.preventDefault();addDivision();}}}/>
              <button type="button" className="btn-outline" onClick={addDivision}>Add division</button>
            </div>
            {labels.map(division=>{
              const row=rows.find(r=>r.division===division);
              const selected=faculty.find(f=>f.email===row?.email);
              const has=(role:Role)=>selected&&(selected.roles??[selected.role]).includes(role);
              return <div className="flex flex-wrap items-center gap-2 rounded border p-2" key={division}>
                <label className="text-xs font-semibold" htmlFor={`division-${division}`}>Div {division}</label>
                <select className="input" id={`division-${division}`} value={row?.email??""} onChange={e=>{
                  const nextEmail=e.target.value;
                  const f=faculty.find(p=>p.email===nextEmail);
                  const eligible=f?.roles??(f?[f.role]:[]);
                  setRows(prev=>nextEmail?[...prev.filter(r=>r.division!==division),{
                    email:nextEmail,division,chair:false,coordinator:false,can_edit:false,can_approve:false,
                    can_upload:eligible.includes("SUBJECT_COORDINATOR")||eligible.includes("CHAIRPERSON"),effective_from:row?.effective_from,effective_until:row?.effective_until
                  }]:prev.filter(r=>r.division!==division));
                }}>
                  <option value="">Unassigned</option>
                  {row&&(!selected?.active)&&<option value={row.email}>{row.name??row.email} (not available)</option>}
                  {faculty.filter(f=>f.active&&(!currentCourse?.department||currentCourse.department===f.department)&&(f.roles??[f.role]).some(r=>["CHAIRPERSON","SUBJECT_COORDINATOR"].includes(r))).map(f=><option value={f.email} key={f.email}>{f.name} ({f.email})</option>)}
                </select>
                {row&&<details className="w-full rounded border bg-page p-2">
                  <summary className="cursor-pointer text-xs font-medium">Permissions and effective dates</summary>
                  <div className="mt-2 flex flex-wrap items-end gap-3 text-xs">
                    {([["can_upload","Upload marks",has("SUBJECT_COORDINATOR")||has("CHAIRPERSON")]] as const).map(([key,label,allowed])=><label key={key}>
                      <input type="checkbox" checked={!!row[key]} disabled={!allowed} onChange={e=>setRows(prev=>prev.map(r=>r.division===division?{...r,[key]:e.target.checked}:r))}/> {label}
                    </label>)}
                    <label>Start date <input className="input mt-1 block" type="date" value={row.effective_from??""} onChange={e=>setRows(prev=>prev.map(r=>r.division===division?{...r,effective_from:e.target.value||null}:r))}/></label>
                    <label>End date <input className="input mt-1 block" type="date" min={row.effective_from??undefined} value={row.effective_until??""} onChange={e=>setRows(prev=>prev.map(r=>r.division===division?{...r,effective_until:e.target.value||null}:r))}/></label>
                  </div>
                </details>}
                <button type="button" className="btn-outline text-xs" aria-label={`Remove division ${division}`} onClick={()=>{setRows(prev=>prev.filter(r=>r.division!==division));setLabels(prev=>prev.filter(d=>d!==division));}}>Remove</button>
              </div>;
            })}
            <button className="btn-primary" disabled={busy||loading} onClick={()=>{
              if(!window.confirm("Save these changes to subject access? Existing uploads are kept."))return;
              void run(()=>rows.length?accountHttp.post(`/account/assignments/${courseId}`,rows.map(row=>({
                email:row.email,division:row.division,chair:row.chair,coordinator:row.coordinator??false,
                canEdit:row.can_edit??false,canApprove:!!row.chair&&!!row.can_approve,canUpload:row.can_upload??false,
                effectiveFrom:row.effective_from??null,effectiveUntil:row.effective_until??null,
              }))):accountHttp.delete(`/account/assignments/${courseId}`));
            }}>Save upload owners</button>
          </div>

          <div className="space-y-2 border-t pt-3">
            <h3 className="font-semibold text-navy">3. Required assessments</h3>
            <div className="flex flex-wrap gap-3 text-sm">{EXAMS.filter(exam=>currentCourse&&(["T1","T2","ISE"].includes(exam)?currentCourse.iseMarks>0:exam==="ESE"?currentCourse.eseMarks>0:currentCourse.prOrMarks>0)).map(exam=><label key={exam}>
              <input type="checkbox" checked={required.includes(exam)} onChange={e=>setRequired(e.target.checked?[...required,exam]:required.filter(x=>x!==exam))}/> {formatExam(exam)}
            </label>)}</div>
            <button className="btn-outline" disabled={busy||!required.length} onClick={()=>void run(()=>accountHttp.put(`/account/requirements/${courseId}`,required))}>Save required assessments</button>
          </div>
        </div>
      </div>}

      {manager&&<details className="rounded border p-3">
        <summary className="cursor-pointer font-semibold">Assignment history ({history.length})</summary>
        {!history.length?<p className="mt-2 text-sm text-muted">No previous assignments recorded.</p>:<div className="mt-2 overflow-x-auto"><table className="w-full">
          <thead><tr><th className="th">Division</th><th className="th">Previous account</th><th className="th">Effective dates</th><th className="th">Replaced by</th><th className="th">Replaced at</th></tr></thead>
          <tbody>{history.map((h,i)=><tr key={`${h.division}-${h.email}-${h.replaced_at}-${i}`}>
            <td className="td">{h.division}</td><td className="td">{h.email}</td><td className="td">{h.effective_from??"—"} to {h.effective_until??"—"}</td><td className="td">{h.replaced_by}</td>
            <td className="td">{String(h.replaced_at??"").replace("T"," ").slice(0,16)}</td>
          </tr>)}</tbody>
        </table></div>}
      </details>}
    </section>}

    {tab==="overview"&&<>
      {!manager&&courseId&&<section className="card space-y-3 p-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="font-bold text-navy">{currentCourse?.name??"Selected subject"}</h2>
          {mappingFinalized!==null&&<span className={`rounded border px-2.5 py-0.5 text-xs font-medium ${mappingFinalized?"border-emerald-200 bg-emerald-50 text-emerald-800":"border-line bg-page text-navy"}`}>
            Mapping: {mappingFinalized?"Finalized":"Open"}
          </span>}
        </div>
        {mappingFinalized!==null&&account.role==="SUBJECT_COORDINATOR"&&!archived&&canManageSubjectMappings&&<button type="button" className="btn-outline text-xs" disabled={busy} onClick={()=>{
          const action=mappingFinalized?"reopen":"finalize";
          const reason=mappingFinalized?window.prompt("Enter the reason for reopening this subject mapping.")?.trim():undefined;
          if(mappingFinalized&&!reason)return;
          if(!mappingFinalized&&!window.confirm("Finalize the approved subject mapping? It will be locked for editing."))return;
          void run(()=>accountHttp.put(`/courses/${courseId}/mapping-finalization`,{action,reason}));
        }}>{mappingFinalized?"Reopen subject mapping":"Finalize subject mapping"}</button>}
        <Completion data={progress} actions={workflowActions}/>
      </section>}

      {overview&&<section className="card space-y-3 p-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="font-bold text-navy">Department upload tracker</h2>
          <p className="text-xs text-muted">{filtered.length} subjects · {totals.complete} complete · {totals.uploads}/{totals.required} required uploads</p>
        </div>
        <div className="flex flex-wrap gap-2">
          <input className="input w-full sm:w-[300px]" type="search" aria-label="Filter subjects" placeholder="Search subject or department" value={subjectSearch} onChange={e=>setSubjectSearch(e.target.value)}/>
          <select className="input" aria-label="Filter by semester" value={semester} onChange={e=>setSemester(e.target.value)}><option value="">All semesters</option>{filterOptions.semesters.map(s=><option value={s} key={s}>Semester {s}</option>)}</select>
          <select className="input" aria-label="Filter by division" value={divisionFilter} onChange={e=>setDivisionFilter(e.target.value)}><option value="">All divisions</option>{filterOptions.divisions.map(d=><option key={d} value={d}>Division {d}</option>)}</select>
          <select className="input" aria-label="Filter by faculty" value={facultyFilter} onChange={e=>setFacultyFilter(e.target.value)}><option value="">All faculty</option>{filterOptions.teachers.map(([id,n])=><option key={id} value={id}>{n}</option>)}</select>
          <select className="input" aria-label="Filter by upload status" value={statusFilter} onChange={e=>setStatusFilter(e.target.value)}>
            <option value="">All upload states</option><option value="complete">Complete</option><option value="pending">Pending</option><option value="setup">Setup needed</option>
            <option value="NOT_STARTED">Not started</option><option value="DRAFT">Draft</option><option value="UPLOADED">Uploaded</option><option value="SUBMITTED">Submitted</option><option value="UNDER_REVIEW">Under review</option><option value="FINALIZED">Finalized</option>
          </select>
        </div>
        {!filtered.length&&!loading&&<p className="text-sm">No subjects match these filters.</p>}
        {filtered.map(({row:d,counts})=><details key={d.id} className="rounded border p-2.5">
          <summary className="flex cursor-pointer flex-wrap items-center justify-between gap-2">
            <span className="text-sm">
              <span className="font-semibold">{d.name}</span>
              <span className="text-xs text-muted">
                {" · "}{yearOf(d)?`${formatAcademicYear(yearOf(d))} · `:""}Sem {d.semester}
              </span>
            </span>
            <span className="flex items-center gap-2 text-xs">
              <span className="rounded border border-line bg-page px-2 py-0.5">{d.approved_mappings} approved mappings</span>
              <span className={`rounded border px-2 py-0.5 font-medium ${statusBadgeClass(counts.status)}`}>
                {counts.required?`${counts.done}/${counts.required} uploads`:"Setup pending"}
              </span>
            </span>
          </summary>
          <div className="mt-2 space-y-2"><Completion data={d}/>
            <div className="flex flex-wrap gap-2">
              {manager&&<button className="btn-outline text-xs" onClick={()=>{onSelect(d.id,"attainment");setTab("subject");}}>Configure subject</button>}
              {!manager&&<button className="btn-outline text-xs" onClick={()=>onSelect(d.id,"mapping")}>View mappings</button>}
              <button className="btn-outline text-xs" onClick={()=>onSelect(d.id)}>Open attainment</button>
            </div>
          </div>
        </details>)}
      </section>}
    </>}

    {tab==="people"&&manager&&<section className="card space-y-4 p-4">
      <h2 className="font-bold text-navy">Faculty access</h2>
      <form className="space-y-3 rounded border bg-page p-3" onSubmit={e=>{
        e.preventDefault();
        if(!roles.length){setProblem("Choose at least one role.");return;}
        if(edit&&!window.confirm(`Save access and role changes for ${name}?`))return;
        void run(async()=>{
          const body={name,roles,role:roles[0],department:superAdmin?personDepartment:account.department};
          if(edit)await accountHttp.put(`/account/faculty/${encodeURIComponent(edit)}`,body);
          else await accountHttp.post("/account/faculty",{email,password,...body});
          clear();
        });
      }}>
        <div className="flex flex-wrap gap-2">
          <input className="input" aria-label="Name" placeholder="Name" required maxLength={160} value={name} onChange={e=>setName(e.target.value)}/>
          <input className="input" aria-label="Faculty email" placeholder="College email" type="email" maxLength={190} required disabled={!!edit} value={email} onChange={e=>setEmail(e.target.value)}/>
          {superAdmin&&<input className="input" aria-label="Department" placeholder="Department code" required maxLength={40} value={personDepartment} onChange={e=>setPersonDepartment(e.target.value)}/>}
          {!edit&&<input className="input" aria-label="Temporary password" placeholder="Temporary password" type="password" autoComplete="new-password" minLength={12} maxLength={72} required value={password} onChange={e=>setPassword(e.target.value)}/>}
        </div>
        <fieldset className="flex flex-wrap gap-3">
          <legend className="mb-1 text-xs font-semibold text-muted">Roles</legend>
          {availableRoles.map(r=><label key={r}><input type="checkbox" checked={roles.includes(r)} onChange={e=>setRoles(prev=>e.target.checked?[...prev,r]:prev.filter(v=>v!==r))}/> {ROLE_NAMES[r]}</label>)}
        </fieldset>
        <button className="btn-primary" disabled={busy}>{edit?"Save roles and profile":"Create account and grant access"}</button>
        {edit&&<button className="btn-outline ml-2" type="button" onClick={clear}>Cancel edit</button>}
      </form>
      <div className="flex flex-wrap gap-2">
        <input className="input min-w-0 flex-1" type="search" aria-label="Search accounts" placeholder="Search accounts by name, email, department, role, or subject" value={accountSearch} onChange={e=>setAccountSearch(e.target.value)}/>
        <select className="input" aria-label="Filter faculty by subject" value={facultySubjectFilter} onChange={e=>setFacultySubjectFilter(e.target.value)}>
          <option value="">All subjects</option>
          {facultySubjectOptions.map(s=><option key={s.courseId} value={String(s.courseId)}>{s.name}</option>)}
        </select>
      </div>
      <div className="divide-y">
        {!filteredFaculty.length&&!loading&&<p className="py-3 text-sm text-muted">No faculty match the current filter.</p>}
        {filteredFaculty.map(f=>{
          const editable=f.email!==account.email&&(superAdmin||!(f.roles??[f.role]).some(isManager));
          const matchedSubject=facultySubjectFilter?(f.subjects??[]).find(s=>String(s.courseId)===facultySubjectFilter):undefined;
          const subjectTags=(f.subjects??[]).map(s=>{
            const roleLabel=s.roles.map(formatSubjectRole).join(", ");
            return `${s.name}${roleLabel?` (${roleLabel})`:""}`;
          });
          return <div key={f.email} className="py-2.5">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex flex-wrap items-center gap-2">
                {facultySubjectFilter
                  ?<span className="text-sm">
                    <b>{f.name}</b>
                    {matchedSubject&&<span className="ml-2 rounded border border-line bg-page px-2 py-0.5 text-xs text-navy">
                      {matchedSubject.roles.length?matchedSubject.roles.map(formatSubjectRole).join(", "):"Assigned"}
                    </span>}
                  </span>
                  :<>
                    <span className="text-sm"><b>{f.name}</b> · {f.email} · {displayRoles(f)}</span>
                    <span className={`rounded border px-2 py-0.5 text-xs ${f.active?"border-emerald-200 bg-emerald-50 text-emerald-800":"border-rose-200 bg-rose-50 text-rose-800"}`}>{f.active?"Active":"Revoked"}</span>
                    {subjectTags.map((tag,idx)=><span key={`${f.email}-subj-${idx}`} className="rounded border border-line bg-page px-2 py-0.5 text-xs text-navy">{tag}</span>)}
                  </>}
              </div>
              {editable&&<select
                aria-label={`Actions for ${f.name}`}
                className="input text-xs"
                disabled={busy}
                value=""
                onChange={e=>{
                  const chosen=e.target.value;
                  e.target.value="";
                  void handleRowAction(f,chosen);
                }}
              >
                <option value="">Actions…</option>
                {facultySubjectFilter&&f.active&&(f.roles??[f.role]).includes("CHAIRPERSON")&&!matchedSubject?.roles.includes("CHAIRPERSON")&&
                  <option value="appoint-chairperson">Appoint as Chairperson</option>}
                <option value="edit">Edit roles</option>
                <option value="subject-access">Revoke subject access</option>
                <option value="reset">Reset password</option>
                <option value="toggle-access">{f.active?"Revoke access":"Grant access"}</option>
                {!f.active&&<option value="delete">Delete account</option>}
              </select>}
            </div>

            {reset===f.email&&<form className="my-2 flex flex-wrap gap-2 rounded border bg-page p-2.5" onSubmit={e=>{e.preventDefault();void run(async()=>{
              await accountHttp.put(`/account/faculty/${encodeURIComponent(f.email)}/password`,{next:temporary});setReset("");setTemporary("");
            });}}>
              <input className="input" aria-label="Replacement password" placeholder="New temporary password" required type="password" minLength={12} maxLength={72} autoComplete="new-password" value={temporary} onChange={e=>setTemporary(e.target.value)}/>
              <button className="btn-primary text-xs" disabled={busy}>Save password</button>
              <button className="btn-outline text-xs" type="button" onClick={()=>{setReset("");setTemporary("");}}>Cancel</button>
            </form>}

            {subjectRevokeEmail===f.email&&<div className="my-2 space-y-2 rounded border bg-page p-2.5 text-xs">
              <div className="flex items-center justify-between gap-2">
                <span className="font-semibold text-navy">Revoke single-subject access for {f.name}</span>
                <button type="button" className="btn-outline text-xs" onClick={()=>setSubjectRevokeEmail("")}>Close</button>
              </div>
              {loadingSubjects?<p className="text-muted">Loading assigned subjects…</p>
                :!memberSubjects.length?<p className="text-muted">No subject assignments found for this faculty member.</p>
                :<form className="flex flex-wrap items-end gap-2" onSubmit={e=>{
                  e.preventDefault();
                  if(!selectedSubjectId)return;
                  const subjLabel=activeSubjectItem?.name??`Course #${selectedSubjectId}`;
                  const roleText=selectedSubjectRole==="ALL"?"all roles on this subject":(ROLE_NAMES[selectedSubjectRole as Role]??selectedSubjectRole);
                  if(!window.confirm(`Revoke ${roleText} for ${f.name} on ${subjLabel}? Other subjects remain unchanged.`))return;
                  void run(async()=>{
                    await accountHttp.delete(`/account/faculty/${encodeURIComponent(f.email)}/subjects/${selectedSubjectId}`,{
                      params:selectedSubjectRole==="ALL"?undefined:{role:selectedSubjectRole},
                    });
                    await openSubjectRevoker(f);
                  });
                }}>
                  <label className="font-medium">Subject
                    <select className="input mt-1 block" value={selectedSubjectId} onChange={e=>{
                      const nextId=e.target.value;
                      setSelectedSubjectId(nextId);
                      const found=memberSubjects.find(m=>String(m.courseId)===nextId);
                      setSelectedSubjectRole(found?.roles.length===1?found.roles[0]:"ALL");
                    }}>
                      {memberSubjects.map(m=><option key={m.courseId} value={String(m.courseId)}>
                        {m.name}{m.roles.length?` (${m.roles.map(r=>ROLE_NAMES[r as Role]??r).join(" + ")})`:""}
                      </option>)}
                    </select>
                  </label>
                  <label className="font-medium">Access scope on subject
                    <select className="input mt-1 block" value={selectedSubjectRole} onChange={e=>setSelectedSubjectRole(e.target.value)}>
                      <option value="ALL">All access on this subject</option>
                      {(activeSubjectItem?.roles??[]).map(r=><option key={r} value={r}>{ROLE_NAMES[r as Role]??r} only</option>)}
                    </select>
                  </label>
                  <button className="btn-primary text-xs" disabled={busy||!selectedSubjectId}>Revoke selected subject access</button>
                </form>}
            </div>}
          </div>;
        })}
      </div>
      <details className="rounded border p-3">
        <summary className="cursor-pointer font-semibold">Transfer a leadership role</summary>
        <form className="mt-3 flex flex-wrap items-end gap-2" onSubmit={e=>{
          e.preventDefault();
          if(!transferFrom||!transferTo||transferFrom===transferTo)return;
          if(!window.confirm(`Transfer ${ROLE_NAMES[transferRole]} from ${transferFrom} to ${transferTo}?`))return;
          void run(async()=>{
            await accountHttp.post("/account/role-transfer",{from:transferFrom,to:transferTo,role:transferRole,reason:transferReason.trim()||undefined});
            setTransferFrom("");setTransferTo("");setTransferReason("");
          });
        }}>
          <label className="text-xs font-medium">Leadership role
            <select className="input mt-1 block" value={transferRole} onChange={e=>{setTransferRole(e.target.value as Role);setTransferFrom("");setTransferTo("");}}>
              {(superAdmin?["HOD","DEPARTMENT_ADMIN","SUPER_ADMIN"] as const:["HOD"] as const).map(role=><option value={role} key={role}>{ROLE_NAMES[role]}</option>)}
            </select>
          </label>
          <label className="text-xs font-medium">Current role holder
            <select className="input mt-1 block" value={transferFrom} required onChange={e=>{setTransferFrom(e.target.value);setTransferTo("");}}>
              <option value="">Select account</option>
              {faculty.filter(f=>f.active&&(f.roles??[f.role]).includes(transferRole)).map(f=><option value={f.email} key={f.email}>{f.name} ({f.email})</option>)}
            </select>
          </label>
          <label className="text-xs font-medium">New role holder
            <select className="input mt-1 block" value={transferTo} required onChange={e=>setTransferTo(e.target.value)}>
              <option value="">Select account</option>
              {faculty.filter(f=>f.active&&f.email!==transferFrom&&!(f.roles??[f.role]).includes(transferRole)&&
                (transferRole==="SUPER_ADMIN"||!transferFrom||f.department===faculty.find(x=>x.email===transferFrom)?.department))
                .map(f=><option value={f.email} key={f.email}>{f.name} ({f.email})</option>)}
            </select>
          </label>
          <label className="text-xs font-medium">Reason <input className="input mt-1 block" maxLength={1000} value={transferReason} onChange={e=>setTransferReason(e.target.value)} /></label>
          <button className="btn-primary" disabled={busy||!transferFrom||!transferTo}>Transfer role</button>
        </form>
      </details>
    </section>}

    {tab==="years"&&manager&&<div className="space-y-5">
      <AcademicYearPanel department={account.department} superAdmin={superAdmin}
        onChanged={()=>{void refresh();onChanged?.();}}/>
      <AuditPanel departmentFilter={superAdmin}/>
    </div>}
  </section>;
}