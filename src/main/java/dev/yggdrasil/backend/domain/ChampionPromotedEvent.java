package dev.yggdrasil.backend.domain;

import dev.yggdrasil.core.model.ModelRevision;

import java.time.Instant;

/**
 * Emitted whenever a Challenger revision is promoted (or rolled back) to active Champion.
 */
public record ChampionPromotedEvent(
    ModelRevision newChampion,
    ModelRevision archivedChampion,
    Instant occurredAt
) implements DomainEvent {

    public static ChampionPromotedEvent of(ModelRevision newChampion, ModelRevision archivedChampion) {
        return new ChampionPromotedEvent(newChampion, archivedChampion, Instant.now());
    }
}
