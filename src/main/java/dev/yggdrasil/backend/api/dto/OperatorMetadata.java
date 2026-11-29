package dev.yggdrasil.backend.api.dto;

import dev.yggdrasil.core.model.operator.ExpectedValueKind;
import dev.yggdrasil.core.model.operator.OperatorCategory;

/**
 * Metadata descriptor for a single rule engine operator exposed to the UI rule builder.
 */
public record OperatorMetadata(
    String code,
    OperatorCategory category,
    ExpectedValueKind expectedValueKind,
    boolean requiresValue
) {
}
