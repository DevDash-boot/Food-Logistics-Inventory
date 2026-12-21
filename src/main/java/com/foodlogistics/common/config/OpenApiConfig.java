package com.foodlogistics.common.config;

import com.foodlogistics.common.response.ErrorResponse;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.GlobalOpenApiCustomizer;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// TODO 남은 부분 - SwaggerResponseSchemaTest의 대조 범위를 출고 흐름 API에서 입고·재고·반품·구독 등 다른 파트 API로 넓힌다
//   같은 방식으로 CASE 호출을 추가하고 불일치는 해당 파트에 알린다
@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI openAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("Food Logistics WMS API")
                        .description("식품 물류센터 입고·재고·출고·반품 관리 API")
                        .version("v0.0.1"))
                .components(new Components()
                        .addSecuritySchemes("bearerAuth", new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList("bearerAuth"));
    }

    // 모든 API에 공통 에러 형식(ErrorResponse)을 default 응답으로 표시한다.
    // 그룹 문서에도 적용해야 하므로 GlobalOpenApiCustomizer를 쓴다.
    @Bean
    GlobalOpenApiCustomizer errorResponseCustomizer() {
        return openApi -> {
            // 컨트롤러가 없는 그룹은 paths가 없을 수 있다.
            if (openApi.getPaths() == null) {
                return;
            }

            ModelConverters.getInstance(true).read(ErrorResponse.class)
                    .forEach(openApi.getComponents()::addSchemas);
            // errors 항목의 타입은 따로 등록해야 참조가 깨지지 않는다.
            ModelConverters.getInstance(true).read(ErrorResponse.FieldErrorDetail.class)
                    .forEach(openApi.getComponents()::addSchemas);

            ApiResponse error = new ApiResponse()
                    .description("공통 에러 응답")
                    .content(new Content().addMediaType("application/json",
                            new MediaType().schema(new Schema<>().$ref("#/components/schemas/ErrorResponse"))));

            openApi.getPaths().values().forEach(path ->
                    path.readOperations().forEach(op -> op.getResponses().addApiResponse("default", error)));
        };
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

    @Bean
    GroupedOpenApi boardApi() {
        return GroupedOpenApi.builder()
                .group("7-게시판")
                .packagesToScan("com.foodlogistics.board")
                .build();
    }

    @Bean
    GroupedOpenApi assistantApi() {
        return GroupedOpenApi.builder()
                .group("8-AI")
                .packagesToScan("com.foodlogistics.assistant")
                .build();
    }
}