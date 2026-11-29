package dev.yggdrasil.backend.api.dto;

import java.util.Set;

/**
 * Payload for incrementally adding or removing entries from an existing reference list.
 */
public record EntriesMutationRequest(
    Set<String> entries
) {
}
