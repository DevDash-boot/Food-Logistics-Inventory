package com.foodlogistics.assistant;

import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.session.SessionRepository;
import org.springframework.ai.session.jdbc.H2JdbcSessionRepositoryDialect;
import org.springframework.ai.session.jdbc.JdbcSessionRepository;
import org.springframework.ai.session.jdbc.JdbcSessionRepositoryDialect;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.DatabasePopulatorUtils;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;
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

    // 대화를 저장할 DB 저장소를 만든다. MySQL 테이블은 Flyway가 만들고, Flyway를 끄는 H2에서만 여기서 만든다
    @Bean
    public SessionRepository assistantSessionRepository(DataSource dataSource,
                                                        PlatformTransactionManager transactionManager) {
        JdbcSessionRepositoryDialect dialect = JdbcSessionRepositoryDialect.from(dataSource);
        if (dialect instanceof H2JdbcSessionRepositoryDialect) {
            DatabasePopulatorUtils.execute(new ResourceDatabasePopulator(
                    new ClassPathResource("org/springframework/ai/session/jdbc/schema-h2.sql")), dataSource);
        }
        return JdbcSessionRepository.builder()
                .dataSource(dataSource)
                .dialect(dialect)
                .transactionManager(transactionManager)
                .build();
    }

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