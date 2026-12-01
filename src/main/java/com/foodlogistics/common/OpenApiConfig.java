package com.foodlogistics.common;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI openAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("Food Logistics WMS API")
                        .description("식품 물류센터 입고·재고·출고·반품 관리 API")
                        .version("v0.0.1"));
    }
}