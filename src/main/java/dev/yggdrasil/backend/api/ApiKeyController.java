package dev.yggdrasil.backend.api;

import dev.yggdrasil.backend.api.dto.ApiKeySummaryResponse;
import dev.yggdrasil.backend.api.dto.CreateApiKeyRequest;
import dev.yggdrasil.backend.api.dto.CreatedApiKeyResponse;
import dev.yggdrasil.backend.application.ApiKeyService;
import dev.yggdrasil.backend.infrastructure.security.SecurityContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/mandators/{mandatorId}/api-keys")
public class ApiKeyController {

    private final ApiKeyService apiKeyService;

    public ApiKeyController(ApiKeyService apiKeyService) {
        this.apiKeyService = apiKeyService;
    }

    @GetMapping
    public List<ApiKeySummaryResponse> listKeys(@PathVariable String mandatorId) {
        return apiKeyService.listByMandator(mandatorId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CreatedApiKeyResponse createKey(
        @PathVariable String mandatorId,
        @RequestBody CreateApiKeyRequest request
    ) {
        String actor = SecurityContextHolder.currentOrDefault("system").username();
        return apiKeyService.create(mandatorId, request.name(), request.expiresAt(), actor);
    }

    @DeleteMapping("/{keyId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeKey(@PathVariable String mandatorId, @PathVariable String keyId) {
        apiKeyService.revoke(mandatorId, keyId);
    }
}
