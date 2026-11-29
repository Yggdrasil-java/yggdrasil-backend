package dev.yggdrasil.backend.api;

import dev.yggdrasil.backend.domain.AccessDeniedException;
import dev.yggdrasil.backend.domain.ResourceNotFoundException;
import dev.yggdrasil.core.governance.RevisionGovernanceException;
import dev.yggdrasil.core.serialization.RuleSerializationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(AccessDeniedException.class)
    public ProblemDetail handleAccessDenied(AccessDeniedException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, ex.getMessage());
        problem.setTitle("Access Denied");
        return problem;
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ProblemDetail handleNotFound(ResourceNotFoundException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        problem.setTitle("Resource Not Found");
        return problem;
    }

    @ExceptionHandler(RevisionGovernanceException.class)
    public ProblemDetail handleGovernanceConflict(RevisionGovernanceException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        problem.setTitle("Revision Governance Violation");
        if (!ex.validationErrors().isEmpty()) {
            problem.setProperty("validationErrors", ex.validationErrors());
        }
        return problem;
    }

    @ExceptionHandler({IllegalArgumentException.class, RuleSerializationException.class})
    public ProblemDetail handleBadRequest(RuntimeException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
        problem.setTitle("Invalid Request");
        return problem;
    }
}
