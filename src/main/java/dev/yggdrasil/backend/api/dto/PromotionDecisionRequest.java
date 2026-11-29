package dev.yggdrasil.backend.api.dto;

/**
 * Optional comment supplied when requesting, approving, or rejecting a 4-eyes promotion.
 */
public record PromotionDecisionRequest(
    String comment
) {
}
