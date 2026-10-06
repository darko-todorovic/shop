package com.shop.catalog.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import org.springframework.context.annotation.Configuration;

// The title and description shown at the top of Swagger UI and in /v3/api-docs
@Configuration
@OpenAPIDefinition(info = @Info(
        title = "Catalog API",
        version = "1",
        description = "Products, categories and stock of the shop"))
public class OpenApiConfig {
}
