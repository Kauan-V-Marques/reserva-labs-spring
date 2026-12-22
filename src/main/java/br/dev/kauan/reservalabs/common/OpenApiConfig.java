package br.dev.kauan.reservalabs.common;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Metadados do contrato OpenAPI (JSON em /v3/api-docs, interface em /swagger-ui.html). */
@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI labBookingOpenApi() {
        return new OpenAPI().info(new Info()
                .title("Lab Booking API")
                .version("v1")
                .description("Book university labs without overlaps: daily availability, weekly series, "
                        + "rescheduling and occupancy reports. Errors follow RFC 9457 (Problem Details).")
                .license(new License().name("MIT")));
    }
}
