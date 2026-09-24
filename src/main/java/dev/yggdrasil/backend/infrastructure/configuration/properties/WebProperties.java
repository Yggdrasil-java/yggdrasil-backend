package dev.yggdrasil.backend.infrastructure.configuration.properties;

import java.util.List;

/**
 * Web and CORS configuration under {@code yggdrasil.web}.
 */
public record WebProperties(
    List<String> allowedOrigins
) {
    public WebProperties {
        allowedOrigins = allowedOrigins == null ? List.of() : List.copyOf(allowedOrigins);
    }

    public static WebProperties defaults() {
        return new WebProperties(List.of("http://localhost:4200"));
    }
}
