package dev.yggdrasil.backend.infrastructure.configuration;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Configures the OpenAPI 3 specification and interactive Swagger UI metadata for Yggdrasil.
 */
@Configuration
public class OpenApiConfiguration {

    @Bean
    public OpenAPI yggdrasilOpenApi() {
        return new OpenAPI()
            .info(new Info()
                .title("Yggdrasil Rule & Decision Engine API")
                .version("0.1.0")
                .description(
                    "Real-time rule, behavioral profiling, Champion/Challenger governance, "
                        + "historical search, backtesting simulation, and observability API."
                ));
    }
}
