package dev.yggdrasil.backend.api.dto;

/**
 * Confirmation response returned after bulk event ingestion.
 */
public record IngestResponse(
    String mandatorId,
    int recordedCount
) {
}
