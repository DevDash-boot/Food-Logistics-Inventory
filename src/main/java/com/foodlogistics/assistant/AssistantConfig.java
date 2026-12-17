package com.foodlogistics.assistant;

import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

@Configuration
@ConditionalOnProperty(name = "wms.assistant.enabled", havingValue = "true")
public class AssistantConfig {

    // Ollama 호출에 연결 시간과 응답 대기 시간을 건 클라이언트를 만든다
    @Bean
    public OllamaApi ollamaApi(@Value("${spring.ai.ollama.base-url}") String baseUrl,
                               @Value("${wms.assistant.timeout:60s}") Duration timeout) {
        // 얼마나 기다릴지 정한다
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3)); // 연결될 때까지
        factory.setReadTimeout(timeout);                  // 답이 올 때까지

        // 그 설정으로 Ollama와 통신하는 객체를 만든다 (Spring AI 기본 것 대신 쓰임)
        return OllamaApi.builder()
                .baseUrl(baseUrl)
                .restClientBuilder(RestClient.builder().requestFactory(factory))
                .build();
    }
}