import { useCallback, useEffect, useMemo, useState } from "react";
import { accountHttp, api, errorMessage } from "./api";
import { isManager, ROLE_NAMES } from "./types";
import type { Course, Profile, Role, User } from "./types";
import AccountPanel from "./AccountPanel";
import { academicYearKey, formatAcademicYear } from "./academicYear";
import CoursesView from "./views/CoursesView";
import MappingView from "./views/MappingView";
import MarksView from "./views/MarksView";
import AttainmentView from "./views/AttainmentView";

export type Notify = (message: string, kind?: "success" | "error" | "info") => void;

export interface ViewProps {
  course: Course | null;
  user: User;
  notify: Notify;
  divisions: string[];
  allowCombined: boolean;
}

type ViewKey = "courses" | "mapping" | "marks" | "attainment" | "workspace";
type Permissions = { edit: boolean; approve: boolean; upload: boolean; divisions: string[]; uploadDivisions: string[]; archived?: boolean; combined?: boolean };
type YearRecord = {department:string; year:string; archived:boolean};
type Scope = { department: string; year: string; displayCode: string; archived: boolean };
const EMPTY_PERMISSIONS: Permissions = {edit:false,approve:false,upload:false,divisions:[],uploadDivisions:[]};
const NAV: { key: ViewKey; label: string; hint: string }[] = [
  { key: "workspace", label: "Workspace", hint: "Assignments, access, and progress" },
  { key: "courses", label: "Courses & Official COs", hint: "Subjects and course outcomes" },
  { key: "mapping", label: "CO–PO Mapping", hint: "Edit and approve subject mappings" },
  { key: "marks", label: "Marks Upload", hint: "Upload marks for your divisions" },
  { key: "attainment", label: "CO & PO Attainment", hint: "Levels, PO1–PO11, reports" },
];

export default function App() {
  const [account,setAccount]=useState<Profile|null>(null);
  const [initializing,setInitializing]=useState(true);
  const [email,setEmail]=useState("");
  const [password,setPassword]=useState("");
  const [showPassword,setShowPassword]=useState(false);
  const [recovery,setRecovery]=useState(false);
  const [signingIn,setSigningIn]=useState(false);
  const [switching,setSwitching]=useState(false);
  const [permissions,setPermissions]=useState(EMPTY_PERMISSIONS);
  const [mappingFinalized,setMappingFinalized]=useState(false);
  const [view,setView]=useState<ViewKey>("workspace");
  const [courses,setCourses]=useState<Course[]>([]);
  const [revision,setRevision]=useState(0);
  const [courseId,setCourseId]=useState<number|null>(null);
  const [academicYear,setAcademicYear]=useState("");
  const [yearRecords,setYearRecords]=useState<YearRecord[]>([]);
  const [showSubjectMappings,setShowSubjectMappings]=useState(false);
  const [toast,setToast]=useState<{msg:string;kind:string}|null>(null);
  const [loadError,setLoadError]=useState("");

  const resetWorkspace=()=>{
    setCourses([]);setYearRecords([]);setCourseId(null);setAcademicYear("");setShowSubjectMappings(false);setPermissions(EMPTY_PERMISSIONS);setView("workspace");
  };

  useEffect(()=>{
    let live=true;
    accountHttp.get<Profile>("/account/me").then(r=>{if(live)setAccount(r.data);}).catch(()=>{}).finally(()=>{if(live)setInitializing(false);});
    return ()=>{live=false;};
  },[]);

  useEffect(()=>{
    let live=true;
    if(account)Promise.all([
      api.courses(),
      accountHttp.get<Record<number,Scope>>("/course-scopes").then(r=>r.data),
      (isManager(account.role)||account.role==="HOD")?accountHttp.get<YearRecord[]>("/academic-years").then(r=>r.data):Promise.resolve([]),
    ]).then(([all,scopes,years])=>{
      if(!live)return;
      const mapped=all.map(c=>{
        const scope=scopes[c.id];
        return scope?{...c,code:scope.displayCode,department:scope.department,academicYear:scope.year,archived:scope.archived}:c;
      });
      setLoadError("");setCourses(mapped);setYearRecords(years);
      setCourseId(id=>mapped.some(x=>x.id===id)?id:null);
      const choices=[...new Set([...years.map(y=>academicYearKey(y.year)),...mapped.map(c=>academicYearKey(c.academicYear))])].filter(Boolean).sort().reverse();
      const currentCalendarYear=new Date().getFullYear();
      const currentAcademicYear=`${currentCalendarYear}-${currentCalendarYear+1}`;
      const earliestMonth=new Date().getMonth()<6;
      const preferred=earliestMonth?`${currentCalendarYear-1}-${currentCalendarYear}`:currentAcademicYear;
      setAcademicYear(previous=>choices.includes(previous)?previous:
        choices.includes(preferred)?preferred:choices[0]??"");
    }).catch(async e=>{if(live)setLoadError(await errorMessage(e));});
    return ()=>{live=false;};
  },[account,revision]);

  useEffect(()=>{
    let live=true;
    setPermissions(EMPTY_PERMISSIONS);
    if(account&&courseId)accountHttp.get<Permissions>(`/account/permissions/${courseId}`).then(r=>{
      if(live)setPermissions({...r.data,divisions:r.data.divisions??[],uploadDivisions:r.data.uploadDivisions??[]});
    }).catch(()=>{});
    return ()=>{live=false;};
  },[account,courseId,revision]);
  useEffect(()=>{
    let live=true;
    setMappingFinalized(false);
    if(account&&courseId&&["courses","mapping","attainment"].includes(view))
      accountHttp.get<{finalized:boolean}>(`/courses/${courseId}/mapping-finalization`).then(r=>{if(live)setMappingFinalized(r.data.finalized);}).catch(()=>{});
    return ()=>{live=false;};
  },[account,courseId,view]);

  useEffect(()=>{
    const ended=()=>{setAccount(null);resetWorkspace();setLoadError("Your session ended. Sign in to continue.");};
    window.addEventListener("cotrack-session-ended",ended);
    return ()=>window.removeEventListener("cotrack-session-ended",ended);
  },[]);

  const notify: Notify = useCallback((msg,kind="info")=>{
    setToast({msg,kind});
    window.setTimeout(()=>setToast(t=>t?.msg===msg?null:t),5000);
  },[]);

  const visibleCourses=useMemo(()=>courses.filter(c=>academicYearKey(c.academicYear)===academicYear),[courses,academicYear]);
  const course=visibleCourses.find(c=>c.id===courseId)??null;
  const academicYears=Array.from(new Set([...yearRecords.map(y=>academicYearKey(y.year)),...courses.map(c=>academicYearKey(c.academicYear))])).filter(Boolean).sort().reverse();
  const yearCandidates=yearRecords.filter(y=>academicYearKey(y.year)===academicYear);
  const creationYear=yearCandidates.find(y=>y.department===account?.department&&y.year!=="LEGACY")??
    yearCandidates.find(y=>y.department===account?.department)??yearCandidates.find(y=>y.year!=="LEGACY")??yearCandidates[0];
  const grouped=useMemo(()=>{
    const groups=new Map<string,Course[]>();
    visibleCourses.forEach(c=>{
      const label=[c.year,`Semester ${c.semester}`].filter(Boolean).join(" · ");
      groups.set(label,[...(groups.get(label)??[]),c]);
    });
    return [...groups.entries()];
  },[visibleCourses]);

  const role=account?.role??"TEACHER";
  const user: User = {
  name: account?.name ?? "",
  role,
  canEdit:
    role !== "HOD" &&
    !permissions.archived &&
    (!mappingFinalized || view === "attainment") &&
    permissions.edit,
  canApprove: role !== "HOD" && !permissions.archived && !mappingFinalized && permissions.approve,
  };
  const props:ViewProps={course,user,notify,divisions:permissions.divisions,allowCombined:role!=="TEACHER"&&!!permissions.combined};
  const nav=NAV.filter(n=>{
    if(n.key==="mapping")return !!course&&["CHAIRPERSON","SUBJECT_COORDINATOR"].includes(role);
    if(n.key==="marks")return role==="CHAIRPERSON"?permissions.upload:["TEACHER","SUBJECT_COORDINATOR"].includes(role);
    return true;
  });

  if(initializing)return <main className="flex min-h-screen items-center justify-center bg-slate-100"><p role="status">Loading CO-Track…</p></main>;

  if(!account)return <main className="flex min-h-screen items-center justify-center bg-slate-100 p-4">
    <form className="card w-full max-w-sm space-y-4 p-6" onSubmit={async e=>{
      e.preventDefault();if(signingIn)return;
      setSigningIn(true);setLoadError("");
      try{
        const r=await accountHttp.post<Profile>("/account/login",{email:email.trim(),password});
        resetWorkspace();setAccount(r.data);setPassword("");setShowPassword(false);setRecovery(false);
      }catch(e){setLoadError(await errorMessage(e));}
      finally{setSigningIn(false);}
    }}>
      <header>
        <h1 className="text-2xl font-bold text-navy">CO-Track</h1>
        <p className="text-sm text-muted">MKSSS's Cummins College of Engineering for Women, Pune</p>
      </header>
      <label className="block text-sm font-medium">College email
        <input className="input mt-1 w-full" type="email" required maxLength={190} autoComplete="username" disabled={signingIn} value={email} onChange={e=>setEmail(e.target.value)}/>
      </label>
      <label className="block text-sm font-medium" htmlFor="password">Password</label>
      <div className="flex gap-2">
        <input className="input min-w-0 flex-1" id="password" type={showPassword?"text":"password"} required maxLength={128} autoComplete="current-password" disabled={signingIn} value={password} onChange={e=>setPassword(e.target.value)}/>
        <button type="button" className="btn-outline" aria-pressed={showPassword} onClick={()=>setShowPassword(v=>!v)}>{showPassword?"Hide":"Show"}</button>
      </div>
      <button className="btn-primary w-full" disabled={signingIn}>{signingIn?"Signing in…":"Sign in"}</button>
      {loadError&&<p role="alert" className="text-sm text-warn">{loadError}</p>}
      <button type="button" aria-expanded={recovery} className="text-sm text-navy underline" onClick={()=>setRecovery(v=>!v)}>Forgot password?</button>
      {recovery&&<p className="rounded border p-3 text-sm text-muted">Contact your department administrator for a password reset. Never share your current password.</p>}
    </form>
  </main>;

  const switchRole=async(next:Role)=>{
    if(next===account.role||!account.roles?.includes(next))return;
    setSwitching(true);setLoadError("");
    try{
      const r=await accountHttp.put<Profile>("/account/workspace",{role:next});
      resetWorkspace();setAccount(r.data);
    }catch(e){notify(await errorMessage(e),"error");}
    finally{setSwitching(false);}
  };

  const selectCourse=(id:number|null)=>{
    if(id!==courseId){setPermissions(EMPTY_PERMISSIONS);setCourseId(id);setShowSubjectMappings(false);}
  };

  return <div className="min-h-screen lg:flex">
    <aside className="bg-navy text-white lg:flex lg:w-56 lg:shrink-0 lg:flex-col">
      <div className="border-b border-white/10 px-5 py-4">
        <div className="text-xl font-semibold">CO-Track</div>
        <p className="text-xs text-white/70">Cummins College of Engineering for Women</p>
      </div>
      <nav aria-label="Primary" className="flex flex-wrap gap-1 p-2 lg:flex-1 lg:flex-col">
        {nav.map(n=><button key={n.key} type="button" disabled={switching} aria-current={view===n.key?"page":undefined}
          onClick={()=>{setView(n.key);setShowSubjectMappings(false);}}
          className={`rounded px-3 py-2 text-left ${view===n.key?"bg-white/15":"hover:bg-white/10"}`}>
          <span className="block text-sm font-medium">{n.label}</span>
          <span className="hidden text-xs text-white/60 lg:block">{n.hint}</span>
        </button>)}
      </nav>
    </aside>
    <div className="min-w-0 flex-1">
      <header className="flex flex-wrap items-end gap-3 border-b border-line bg-white px-4 py-3">
        <label className="text-xs font-semibold text-muted">Academic year
          <select aria-label="Academic year" className="input mt-1 block" value={academicYear}
            disabled={!academicYears.length}
            onChange={e=>{setAcademicYear(e.target.value);selectCourse(null);if(view==="mapping")setView("courses");}}>
            {!academicYears.length&&<option value="">No academic years yet</option>}
            {academicYears.map(year=><option key={year} value={year}>{formatAcademicYear(year)}</option>)}
          </select>
        </label>
        <label className="min-w-0 flex-1 text-xs font-semibold text-muted">Subject
          <select aria-label="Subject" className="input mt-1 block w-full" value={course?.id??""} onChange={e=>selectCourse(e.target.value?Number(e.target.value):null)}>
            <option value="">Select a subject…</option>
            {grouped.map(([label,list])=><optgroup key={label} label={label}>{list.map(c=><option key={c.id} value={c.id}>{c.code} · {c.name}</option>)}</optgroup>)}
          </select>
        </label>
        <div className="flex flex-wrap items-end gap-2">
          <p className="pb-2 text-sm">{account.name}{account.department?` · ${account.department}`:""}</p>
          {(account.roles?.length??0)>1
            ?<label className="text-xs font-semibold text-muted">Role workspace
              <select aria-label="Role workspace" className="input mt-1 block" disabled={switching} value={account.role} onChange={e=>void switchRole(e.target.value as Role)}>
                {account.roles.map(r=><option key={r} value={r}>{ROLE_NAMES[r]??r}</option>)}
              </select>
            </label>
            :<span className="pb-2 text-sm text-muted">{ROLE_NAMES[role]??role}</span>}
          <button className="btn-outline" disabled={switching} onClick={async()=>{
            try{await accountHttp.post("/account/logout");setAccount(null);resetWorkspace();setLoadError("");}
            catch(e){notify(await errorMessage(e),"error");}
          }}>Sign out</button>
        </div>
      </header>
      <main className="overflow-x-auto p-4 lg:p-6">
        {loadError&&<p role="alert" className="card mb-4 p-3 text-warn">{loadError}</p>}
        {switching?<p role="status">Switching workspace…</p>:<>
          {view==="workspace"&&<AccountPanel key={revision} account={account} courses={visibleCourses} courseId={course?.id??null}
            writableDivisions={permissions.uploadDivisions} canManageSubjectMappings={permissions.approve}
            onChanged={()=>setRevision(value=>value+1)}
            onSelect={(id,tab="attainment")=>{
              const selected=courses.find(c=>c.id===id);if(selected)setAcademicYear(academicYearKey(selected.academicYear));
              selectCourse(id);setView(tab);
            }}/>}
          {view==="courses"&&<>
            {!visibleCourses.length&&academicYear&&<p className="card mb-3 p-4">No {isManager(role)?"subjects":"assigned subjects"} for {formatAcademicYear(academicYear)} yet.</p>}
            {course&&!isManager(role)&&<div className="mb-3 flex flex-wrap gap-2">
              <button type="button" className="btn-outline" aria-expanded={showSubjectMappings}
                onClick={()=>setShowSubjectMappings(v=>!v)}>Subject mapping tools</button>
              {showSubjectMappings&&<>
                <button type="button" className="btn-outline" onClick={()=>setView("mapping")}>CO–PO</button>
              </>}
            </div>}
            <CoursesView {...props} courses={visibleCourses} onSelect={selectCourse} academicYear={creationYear?.year??academicYear}
              department={creationYear?.department??account.department} onCoursesChanged={()=>setRevision(value=>value+1)}/>
          </>}
          {view==="mapping"&&<>
            {mappingFinalized&&<p className="card mb-3 p-3 text-sm">This subject mapping is finalized. A coordinator can reopen it from the Workspace with a reason.</p>}
            <MappingView key={course?.id} {...props}/>
          </>}
          {view==="marks"&&(permissions.upload&&user.role!=="HOD"&&!permissions.archived&&permissions.uploadDivisions.length
            ?<MarksView key={course?.id} {...props} divisions={permissions.uploadDivisions}/>
            :<p className="card p-5">Select a subject and division you are authorized to teach. View pending uploads in Workspace.</p>)}
          {view==="attainment"&&<AttainmentView key={course?.id} {...props}/>}
          {!courses.length&&!isManager(role)&&view==="courses"&&<p className="card mt-3 p-4">No assigned subjects yet. Ask your department administrator to check your assignments.</p>}
        </>}
      </main>
    </div>
    {toast&&<div role="status" className={`fixed bottom-5 right-5 z-50 max-w-md rounded border bg-white px-4 py-3 text-sm shadow-md ${toast.kind==="error"?"border-warn text-warn":toast.kind==="success"?"border-success text-success":"border-line text-ink"}`}>{toast.msg}</div>}
  </div>;
}