package com.cummins.cotrack.web;

import java.util.Map;
import java.util.Set;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/courses/{course}/pso")
public class PsoController {
    private static final Set<String> MANAGERS=Set.of("SUPER_ADMIN","DEPARTMENT_ADMIN");
    private final Access access;
    private final AcademicYears years;
    private final SubmissionWorkflow submissions;
    private final PsoMappings pso;
    private final AuditLog audit;

    public PsoController(Access access,AcademicYears years,SubmissionWorkflow submissions,PsoMappings pso,AuditLog audit){
        this.access=access;this.years=years;this.submissions=submissions;this.pso=pso;this.audit=audit;
    }

    @GetMapping @Transactional(readOnly=true)
    public Map<String,Object> read(@PathVariable long course){
        access.view(course);
        var scope=years.scope(course);
        boolean mutable=!scope.archived()&&!submissions.subjectFinalized(course);
        boolean manager=MANAGERS.contains(access.role())&&!scope.archived();
        return Map.of("department",scope.department(),"catalog",pso.catalog(scope.department(),course,manager,scope.archived()),
                "outcomes",pso.outcomes(course),"links",pso.links(course,scope.department()),"canManage",manager,
                "canEdit",mutable&&access.canEdit(course),"canApprove",mutable&&access.canApprove(course));
    }

    @PutMapping("/catalog") @Transactional
    public PsoMappings.Pso define(@PathVariable long course,@RequestBody PsoMappings.Definition body){
        access.require("SUPER_ADMIN","DEPARTMENT_ADMIN");access.view(course);years.lockEditable(course);
        String dept=years.department(course);
        var old=pso.catalog(dept,course,true,false).stream().filter(p->p.code().equals(PsoMappings.code(body.code()))).findFirst().orElse(null);
        var result=pso.define(dept,body);
        audit.append(access.actor(),dept,"PSO_CATALOG_CHANGED",result.code(),
                old==null?null:old.title()+"; active="+old.active(),result.title()+"; active="+result.active(),null);
        return result;
    }

    private String editable(long course,boolean approve){
        access.view(course);years.lockEditable(course);access.lockCourse(course);
        if(approve)access.approve(course);else access.edit(course);
        submissions.ensureSubjectMutable(course);
        return years.department(course);
    }

    @PutMapping("/links") @Transactional
    public PsoMappings.Link update(@PathVariable long course,@RequestBody PsoMappings.Change body){
        String dept=editable(course,false);
        var old=body.id()==null?null:pso.byId(course,dept,body.id());
        var result=pso.update(course,dept,body);
        audit.append(access.actor(),dept,"CO_PSO_MAPPING_SAVED",ref(course,result),value(old),value(result),null);
        return result;
    }

    @PostMapping("/links/{id}/approve") @Transactional
    public PsoMappings.Link approve(@PathVariable long course,@PathVariable long id,@RequestBody PsoMappings.Revision body){
        String dept=editable(course,true);
        var old=pso.byId(course,dept,id);
        var result=pso.approve(course,dept,id,body.version(),access.actor());
        if(!result.equals(old))audit.append(access.actor(),dept,"CO_PSO_MAPPING_APPROVED",ref(course,result),value(old),value(result),null);
        return result;
    }

    @DeleteMapping("/links/{id}") @Transactional
    public void delete(@PathVariable long course,@PathVariable long id,@RequestParam(required=false) Long version){
        String dept=editable(course,false);
        var old=pso.delete(course,dept,id,version);
        audit.append(access.actor(),dept,"CO_PSO_MAPPING_REMOVED",ref(course,old),value(old),null,null);
    }

    private static String ref(long course,PsoMappings.Link m){ return course+"/"+m.outcomeId()+"/"+m.code(); }
    private static String value(PsoMappings.Link m){ return m==null?null:m.status()+" strength="+m.strength()+" revision="+m.version(); }
}
