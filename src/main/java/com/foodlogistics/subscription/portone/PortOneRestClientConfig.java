package com.foodlogistics.subscription.portone;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

@Configuration
public class PortOneRestClientConfig {

    @Bean
    public RestClient portOneRestClient(
            RestClient.Builder builder,
            PortOneProperties properties
    ) {
        SimpleClientHttpRequestFactory factory =
                new SimpleClientHttpRequestFactory();

        // 포트원 서버 연결을 최대 3초까지 기다린다.
        factory.setConnectTimeout(Duration.ofSeconds(3));


        factory.setReadTimeout(Duration.ofSeconds(60));

        return builder
                .requestFactory(factory)
                .baseUrl("https://api.portone.io")
                .defaultHeader(
                        HttpHeaders.AUTHORIZATION,
                        "PortOne " + properties.getApiSecret()
                )
                .defaultHeader(
                        HttpHeaders.CONTENT_TYPE,
                        MediaType.APPLICATION_JSON_VALUE
                )
                .build();
    }
}