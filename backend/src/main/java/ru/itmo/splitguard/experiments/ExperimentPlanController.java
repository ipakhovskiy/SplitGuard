package ru.itmo.splitguard.experiments;

import java.math.BigDecimal;
import java.net.URI;
import java.security.Principal;
import java.util.List;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/experiments")
public class ExperimentPlanController {

    private final ExperimentPlanService plans;

    public ExperimentPlanController(ExperimentPlanService plans) {
        this.plans = plans;
    }

    @PostMapping
    public ResponseEntity<ExperimentCard> create(@RequestBody ObjectNode body, Principal employee) {
        DraftChanges changes = DraftChanges.parse(body);
        changes.requireKeyAndTitle();
        ExperimentPlan plan = plans.create(employee.getName(), changes);
        return ResponseEntity.created(URI.create("/api/experiments/" + plan.id())).body(new ExperimentCard(plan, List.of()));
    }

    @GetMapping("/{id}")
    public ExperimentCard get(@PathVariable long id) {
        return plans.get(id);
    }

    @GetMapping("/sample-size")
    public PlanParameters.SampleSize preview(@RequestParam BigDecimal trafficBPct, @RequestParam BigDecimal baselinePct,
                                            @RequestParam BigDecimal mdePp, @RequestParam BigDecimal alphaPct,
                                            @RequestParam BigDecimal powerPct) {
        return new PlanParameters(null, trafficBPct, baselinePct, mdePp, alphaPct, powerPct).sampleSize();
    }

    @PatchMapping("/{id}")
    public ExperimentCard update(@PathVariable long id, @RequestBody ObjectNode body) {
        return plans.update(id, DraftChanges.parse(body));
    }

    @PostMapping("/{id}/submit")
    public ExperimentCard submit(@PathVariable long id, Principal employee, @RequestParam(required = false) Long expectedReviewId) {
        return plans.review(id, employee.getName(), ReviewAction.SUBMITTED, null, expectedReviewId);
    }

    @PostMapping("/{id}/return")
    public ExperimentCard returnPlan(@PathVariable long id, Principal employee, @RequestBody ObjectNode body,
                                     @RequestParam(required = false) Long expectedReviewId) {
        return plans.review(id, employee.getName(), ReviewAction.RETURNED, body.path("comment").textValue(), expectedReviewId);
    }

    @PostMapping("/{id}/approve")
    public ExperimentCard approve(@PathVariable long id, Principal employee, @RequestParam(required = false) Long expectedReviewId) {
        return plans.review(id, employee.getName(), ReviewAction.APPROVED, null, expectedReviewId);
    }

    @ExceptionHandler(DuplicateKeyException.class)
    public ProblemDetail duplicateKey() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Эксперимент с таким ключом уже существует");
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ProblemDetail invalidRequest(ResponseStatusException exception) {
        return exception.getBody();
    }
}
