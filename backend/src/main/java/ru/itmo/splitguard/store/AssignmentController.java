package ru.itmo.splitguard.store;

import java.nio.charset.StandardCharsets;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class AssignmentController {
    static final String ROUTE = "/api/v1/experiments/{experimentKey}/assign";

    private final AssignmentService assignments;

    AssignmentController(AssignmentService assignments) {
        this.assignments = assignments;
    }

    @PostMapping(ROUTE)
    Variant assign(@PathVariable String experimentKey, @RequestBody ObjectNode body) {
        String subjectKey = body.path("subjectKey").textValue();
        if (subjectKey == null || subjectKey.isBlank() || subjectKey.indexOf('\0') >= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Укажите непустой строковый subjectKey");
        }
        if (subjectKey.getBytes(StandardCharsets.UTF_8).length > 2048) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "subjectKey не должен превышать 2048 байт");
        }
        if (body.size() != 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Для назначения передайте только subjectKey");
        }
        return new Variant(assignments.assign(experimentKey, subjectKey));
    }

    record Variant(String variant) {}

    @ExceptionHandler(ResponseStatusException.class)
    ProblemDetail invalidRequest(ResponseStatusException exception) {
        return exception.getBody();
    }
}
