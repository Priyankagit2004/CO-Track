package com.cummins.cotrack.web;

import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/courses/{id}")
class SubmissionController {
    private final Access access;
    private final SubmissionWorkflow workflow;
    SubmissionController(Access access,SubmissionWorkflow workflow){this.access=access;this.workflow=workflow;}
    @PutMapping("/submissions")
    Map<String,Object> submission(@PathVariable long id,@RequestBody SubmissionWorkflow.Action action){return workflow.transition(id,action);}
    @GetMapping("/mapping-finalization")
    Map<String,Object> subject(@PathVariable long id){access.view(id);return Map.of("finalized",workflow.subjectFinalized(id));}
    @PutMapping("/mapping-finalization")
    Map<String,Object> subject(@PathVariable long id,@RequestBody SubmissionWorkflow.SubjectAction action){return workflow.subject(id,action);}
}
