package dev.yggdrasil.backend.api;

import dev.yggdrasil.backend.application.MandatorService;
import dev.yggdrasil.backend.api.dto.MandatorUpsertRequest;
import dev.yggdrasil.core.model.Mandator;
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
@RequestMapping("/api/v1/mandators")
public class MandatorController {

    private final MandatorService mandatorService;

    public MandatorController(MandatorService mandatorService) {
        this.mandatorService = mandatorService;
    }

    @GetMapping
    public List<Mandator> listAll() {
        return mandatorService.listAll();
    }

    @GetMapping("/{mandatorId}")
    public Mandator getById(@PathVariable String mandatorId) {
        return mandatorService.getById(mandatorId);
    }

    @PutMapping("/{mandatorId}")
    public Mandator upsert(@PathVariable String mandatorId, @RequestBody MandatorUpsertRequest request) {
        return mandatorService.save(new Mandator(
            mandatorId,
            request.name(),
            request.description(),
            request.active(),
            request.dualControlEnabled()
        ));
    }

    @DeleteMapping("/{mandatorId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String mandatorId) {
        mandatorService.delete(mandatorId);
    }
}
