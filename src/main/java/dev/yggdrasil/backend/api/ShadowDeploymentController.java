package dev.yggdrasil.backend.api;

import dev.yggdrasil.backend.api.dto.ShadowDeploymentRequest;
import dev.yggdrasil.backend.application.ShadowDeploymentService;
import dev.yggdrasil.backend.domain.ShadowDeployment;
import dev.yggdrasil.backend.infrastructure.security.SecurityContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/mandators/{mandatorId}/shadow-deployments")
public class ShadowDeploymentController {

    private final ShadowDeploymentService shadowService;

    public ShadowDeploymentController(ShadowDeploymentService shadowService) {
        this.shadowService = shadowService;
    }

    @GetMapping
    public List<ShadowDeployment> list(@PathVariable String mandatorId) {
        return shadowService.listByMandator(mandatorId);
    }

    @PutMapping
    public ShadowDeployment configure(
        @PathVariable String mandatorId,
        @RequestBody ShadowDeploymentRequest request
    ) {
        return shadowService.configure(mandatorId, request, SecurityContextHolder.currentUsername());
    }

    @DeleteMapping("/{modelKey}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String mandatorId, @PathVariable String modelKey) {
        shadowService.delete(mandatorId, modelKey);
    }
}
