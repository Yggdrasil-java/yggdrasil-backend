package dev.yggdrasil.backend.api.dto;

import dev.yggdrasil.core.governance.RevisionDiffReport;
import dev.yggdrasil.core.validation.ValidationResult;

import java.util.List;

/**
 * Pre-Go-Live review package combining semantic differences against the current active Champion,
 * validation errors, parallel open Challengers, and operational warnings.
 */
public record PreGoLiveDiffResponse(
    RevisionDiffReport diffReport,
    ValidationResult validationResult,
    boolean readyForGoLive,
    List<String> otherOpenChallengerIds,
    List<String> warnings
) {
    public PreGoLiveDiffResponse {
        otherOpenChallengerIds = otherOpenChallengerIds == null ? List.of() : List.copyOf(otherOpenChallengerIds);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }
}
