package dev.yggdrasil.backend.api;

import dev.yggdrasil.backend.api.dto.WebhookSubscriptionRequest;
import dev.yggdrasil.backend.api.dto.WebhookSubscriptionResponse;
import dev.yggdrasil.backend.application.WebhookService;
import dev.yggdrasil.backend.domain.WebhookOutboxMessage;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/mandators/{mandatorId}/webhooks")
public class WebhookController {

    private final WebhookService webhookService;

    public WebhookController(WebhookService webhookService) {
        this.webhookService = webhookService;
    }

    @GetMapping
    public List<WebhookSubscriptionResponse> list(@PathVariable String mandatorId) {
        return webhookService.listByMandator(mandatorId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public WebhookSubscriptionResponse create(
        @PathVariable String mandatorId,
        @RequestBody WebhookSubscriptionRequest request
    ) {
        return webhookService.create(mandatorId, request);
    }

    @PutMapping("/{subscriptionId}")
    public WebhookSubscriptionResponse update(
        @PathVariable String mandatorId,
        @PathVariable String subscriptionId,
        @RequestBody WebhookSubscriptionRequest request
    ) {
        return webhookService.update(mandatorId, subscriptionId, request);
    }

    @DeleteMapping("/{subscriptionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String mandatorId, @PathVariable String subscriptionId) {
        webhookService.delete(mandatorId, subscriptionId);
    }

    @GetMapping("/deliveries")
    public List<WebhookOutboxMessage> listDeliveries(
        @PathVariable String mandatorId,
        @RequestParam(defaultValue = "50") int limit
    ) {
        return webhookService.listDeliveries(mandatorId, limit);
    }

    @PostMapping("/deliveries/{deliveryId}/retry")
    public WebhookOutboxMessage retryDelivery(
        @PathVariable String mandatorId,
        @PathVariable long deliveryId
    ) {
        return webhookService.retryDelivery(mandatorId, deliveryId);
    }
}
