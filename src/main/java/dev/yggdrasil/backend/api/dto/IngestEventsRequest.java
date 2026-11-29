package dev.yggdrasil.backend.api.dto;

import dev.yggdrasil.core.profiling.EventRecord;

import java.util.List;

/**
 * Payload for bulk-ingesting historical events into a mandator's event archive.
 */
public record IngestEventsRequest(
    List<EventRecord> events
) {
}
