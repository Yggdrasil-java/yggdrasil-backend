package dev.yggdrasil.backend;

import dev.yggdrasil.backend.infrastructure.configuration.YggdrasilProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication(excludeName = {
    "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration"
})
@EnableConfigurationProperties(YggdrasilProperties.class)
public class YggdrasilBackendApplication {

    public static void main(String[] args) {
        SpringApplication.run(YggdrasilBackendApplication.class, args);
    }
}
