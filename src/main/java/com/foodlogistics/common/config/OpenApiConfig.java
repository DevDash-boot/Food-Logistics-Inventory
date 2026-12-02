package com.foodlogistics.common.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springdoc.core.models.GroupedOpenApi;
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

    @Bean
    GroupedOpenApi inboundApi() {
        return GroupedOpenApi.builder()
                .group("1-입고")
                .packagesToScan("com.foodlogistics.inbound")
                .build();
    }

    @Bean
    GroupedOpenApi inventoryApi() {
        return GroupedOpenApi.builder()
                .group("2-재고")
                .packagesToScan("com.foodlogistics.inventory")
                .build();
    }

    @Bean
    GroupedOpenApi outboundApi() {
        return GroupedOpenApi.builder()
                .group("3-출고")
                .packagesToScan("com.foodlogistics.outbound")
                .build();
    }

    @Bean
    GroupedOpenApi returnQualityApi() {
        return GroupedOpenApi.builder()
                .group("4-반품")
                .packagesToScan("com.foodlogistics.returnquality")
                .build();
    }

    @Bean
    GroupedOpenApi accountApi() {
        return GroupedOpenApi.builder()
                .group("5-사용자")
                .packagesToScan("com.foodlogistics.account")
                .build();
    }

    @Bean
    GroupedOpenApi subscriptionApi() {
        return GroupedOpenApi.builder()
                .group("6-구독")
                .packagesToScan("com.foodlogistics.subscription")
                .build();
    }
}