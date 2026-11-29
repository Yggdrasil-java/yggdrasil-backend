package dev.yggdrasil.backend.api.dto;

import java.util.Set;

/**
 * Payload for creating or replacing a masterdata reference list.
 */
public record ReferenceListRequest(
    String description,
    boolean caseInsensitive,
    Set<String> entries
) {
}
