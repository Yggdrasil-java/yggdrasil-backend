package dev.yggdrasil.backend.application;

import dev.yggdrasil.backend.domain.ResourceNotFoundException;

import dev.yggdrasil.backend.domain.MandatorStore;
import dev.yggdrasil.core.model.Mandator;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.regex.Pattern;

@Service
public class MandatorService {

    private static final Pattern ID_PATTERN = Pattern.compile("^[a-zA-Z0-9._-]+$");

    private final MandatorStore repository;

    public MandatorService(MandatorStore repository) {
        this.repository = repository;
    }

    public List<Mandator> listAll() {
        return repository.findAll();
    }

    public Mandator getById(String mandatorId) {
        return repository.findById(mandatorId)
            .orElseThrow(() -> new ResourceNotFoundException("Mandator not found: " + mandatorId));
    }

    public Mandator save(Mandator mandator) {
        if (mandator == null || mandator.id() == null || !ID_PATTERN.matcher(mandator.id()).matches()) {
            throw new IllegalArgumentException("Mandator id must match ^[a-zA-Z0-9._-]+$");
        }
        if (mandator.name() == null || mandator.name().isBlank()) {
            throw new IllegalArgumentException("Mandator name must not be blank");
        }
        repository.upsert(mandator);
        return mandator;
    }

    public void delete(String mandatorId) {
        if (repository.deleteById(mandatorId) == 0) {
            throw new ResourceNotFoundException("Mandator not found: " + mandatorId);
        }
    }

    public void requireExists(String mandatorId) {
        if (!repository.existsById(mandatorId)) {
            throw new ResourceNotFoundException("Mandator not found: " + mandatorId);
        }
    }
}
