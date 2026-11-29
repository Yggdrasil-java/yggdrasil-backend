package dev.yggdrasil.backend.api.dto;

import dev.yggdrasil.core.model.ModelRevision;

/**
 * Payload for stateless inline sandbox evaluation: pairs an ad-hoc rule model (not persisted)
 * with a single event JSON so users can test rules side-by-side without database setup.
 */
public record InlineSandboxEvaluateRequest(
    ModelRevision revision,
    EvaluateEventRequest event
) {
}
