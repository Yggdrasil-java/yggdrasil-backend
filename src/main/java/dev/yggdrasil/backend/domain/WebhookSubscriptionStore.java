package dev.yggdrasil.backend.domain;

import java.util.List;
import java.util.Optional;

public interface WebhookSubscriptionStore {

    void save(WebhookSubscription subscription);

    Optional<WebhookSubscription> findById(String mandatorId, String subscriptionId);

    List<WebhookSubscription> findByMandator(String mandatorId);

    List<WebhookSubscription> findEnabledByMandator(String mandatorId);

    boolean delete(String mandatorId, String subscriptionId);
}
