package com.foodlogistics.common.config;

import com.foodlogistics.account.auth.JwtAuthenticationFilter;
import com.foodlogistics.account.auth.JwtUtil;
import com.foodlogistics.account.auth.LoginUserService;
import com.foodlogistics.account.auth.AuthService;
import com.foodlogistics.common.security.CorsErrorProcessor;
import com.foodlogistics.common.security.SecurityErrorHandler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

@Configuration
public class SecurityConfig {
    @Bean
    public PasswordEncoder passwordEncoder() {return new BCryptPasswordEncoder();}

    // loginUserService , passwordEncoder를 사용하도록 설정한 provider가 반환.
    @Bean
    public DaoAuthenticationProvider daoAuthenticationProvider(LoginUserService loginUserService ,
                                                               PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(loginUserService);
        provider.setPasswordEncoder(passwordEncoder);

        return provider;
    }

    /*
    authenticate() 실행시 AuthenticationManager(A)가 DaoAuthenticationProvider(D)를 이용하여 인증 처리. -->
     A가 직접 처리하는게 아니라 ProviderManager(P)가 생성되면서 P가 적절한 provider를 선택하여 인증처리 위임.
     적절한 provider는 여기선 D로 설정해놓음.
     */
    @Bean
    public AuthenticationManager authenticationManager(DaoAuthenticationProvider daoAuthenticationProvider){
        return new ProviderManager(daoAuthenticationProvider);
    }

    // 다른 출처의 화면이 /api 를 호출할 수 있게 한다(#94). 허용 출처가 비어 있으면 다른 출처는 모두 거절한다.
    // 빈으로 등록하지 않고 보안 체인에만 넣는다.
    private CorsFilter corsFilter(List<String> allowedOrigins, ObjectMapper objectMapper) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(allowedOrigins);
        config.setAllowedMethods(List.of("GET", "POST", "PATCH", "DELETE", "PUT"));
        config.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE, "Idempotency-Key"));
        config.setExposedHeaders(List.of(HttpHeaders.AUTHORIZATION, AuthService.HEADER));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);

        CorsFilter filter = new CorsFilter(source);
        filter.setCorsProcessor(new CorsErrorProcessor(objectMapper));
        return filter;
    }

    // local 프로필에서만 등록되는 Swagger 전용 체인
    @Bean
    @Profile("local")
    @Order(1)   // 숫자가 작은 체인부터 매칭되도록. 1 -> 2 순으로 동작함.
    SecurityFilterChain swaggerFilterChain(HttpSecurity http) throws Exception {
        http.securityMatcher("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**")

                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        return http.build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain filterChain(HttpSecurity http, JwtUtil jwtUtil, SecurityErrorHandler securityErrorHandler,
                                    @Value("${cors.allowed-origins}") List<String> allowedOrigins,
                                    ObjectMapper objectMapper) throws Exception {
        // JWT + Authorization 이므로 csrf , 폼로그인 , httpBasic은 비활성화.
        http.csrf(csrf -> csrf.disable())
                .cors(cors -> cors.disable())
                .sessionManagement(s ->
                        s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(f -> f.disable())
                .httpBasic(b -> b.disable())
                .logout(l -> l.disable())
                .exceptionHandling(e ->
                        e.authenticationEntryPoint(securityErrorHandler)
                                .accessDeniedHandler(securityErrorHandler))
                .authorizeHttpRequests(auth ->
                        auth.requestMatchers("/api/health", "/api/auth/login", "/api/organizations",
                                        "/api/auth/refresh" , "/api/auth/logout")
                                .permitAll()

                                .requestMatchers("/", "/login", "/inbound", "/inbound/putaway", "/inventory",
                                        "/outbound", "/returns", "/subscription", "/error", "/css/**", "/js/**",
                                        "/favicon.ico")
                                .permitAll()

                                .requestMatchers(HttpMethod.POST, "/api/product-categories")
                                .hasAnyRole("INVENTORY_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/products", "/api/suppliers",
                                        "/api/warehouses", "/api/warehouses/{id}/locations")
                                .hasAnyRole("INVENTORY_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.PATCH, "/api/warehouses/{id}")
                                .hasAnyRole("INVENTORY_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.PATCH, "/api/products/{id}", "/api/suppliers/{id}",
                                        "/api/storage-locations/{locationId}")
                                .hasAnyRole("INVENTORY_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.PATCH, "/api/product-categories/{id}")
                                .hasAnyRole("INVENTORY_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.DELETE, "/api/product-categories/{id}", "/api/suppliers/{id}",
                                        "/api/products/{id}", "/api/warehouses/{id}", "/api/storage-locations/{id}")
                                .hasAnyRole("INVENTORY_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/stocktakes",
                                        "/api/stocktakes/{id}/complete",
                                        "/api/stocktakes/{id}/cancel")
                                .hasAnyRole("INVENTORY_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/inventory/adjustments")
                                .hasRole("ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/inventory/movements")
                                .hasAnyRole("INBOUND_STAFF", "INVENTORY_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST,
                                        "/api/inventory/movements/{id}/start",
                                        "/api/inventory/movements/{id}/complete",
                                        "/api/inventory/movements/{id}/cancel")
                                .hasAnyRole("INVENTORY_STAFF", "ORG_ADMIN")

                                .requestMatchers(HttpMethod.POST , "/api/users")
                                .hasRole("ORG_ADMIN")
                                .requestMatchers(HttpMethod.GET, "/api/users")
                                .hasRole("ORG_ADMIN")
                                .requestMatchers(HttpMethod.PATCH, "/api/users/*/status" , "/api/users/*/roles")
                                .hasRole("ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/outbound-orders/**")
                                .hasAnyRole("OUTBOUND_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.PATCH, "/api/outbound-orders/**")
                                .hasAnyRole("OUTBOUND_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/lot-recalls/**")
                                .hasRole("ORG_ADMIN")
                                .requestMatchers(HttpMethod.GET, "/api/picking-tasks/productivity")
                                .hasAnyRole("OUTBOUND_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.GET, "/api/picking-tasks/productivity/daily")
                                .hasAnyRole("OUTBOUND_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.GET, "/api/picking-tasks/stalled", "/api/picking-tasks/slow")
                                .hasAnyRole("OUTBOUND_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.GET, "/api/picking-tasks/short-reasons")
                                .hasAnyRole("OUTBOUND_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.GET, "/api/picking-tasks/short-stocks")
                                .hasAnyRole("OUTBOUND_STAFF", "INVENTORY_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.GET, "/api/outbound-orders/partial-allocations")
                                .hasAnyRole("OUTBOUND_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.PUT, "/api/outbound-settings/cutoff")
                                .hasRole("ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/picking-waves/**")
                                .hasAnyRole("OUTBOUND_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.DELETE, "/api/picking-waves/**")
                                .hasAnyRole("OUTBOUND_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.GET, "/api/shipping-inspections/fail-reasons")
                                .hasAnyRole("OUTBOUND_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.GET, "/api/picking-tasks/assignees")
                                .hasRole("ORG_ADMIN")
                                .requestMatchers(HttpMethod.PATCH, "/api/picking-tasks/*/assignee")
                                .hasRole("ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/picking-tasks/**")
                                .hasAnyRole("OUTBOUND_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.PATCH, "/api/customers/{id}")
                                .hasAnyRole("OUTBOUND_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/customers/{id}/deactivate", "/api/customers/{id}/activate")
                                .hasAnyRole("OUTBOUND_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/customers")
                                .hasAnyRole("OUTBOUND_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/returns/*/dispose")
                                .hasRole("ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/returns/**")
                                .hasAnyRole("QUALITY_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.GET, "/api/audit-logs")
                                .hasRole("ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/notices/**")
                                .hasRole("ORG_ADMIN")
                                .requestMatchers(HttpMethod.PATCH, "/api/notices/**")
                                .hasRole("ORG_ADMIN")
                                .requestMatchers(HttpMethod.DELETE, "/api/notices/**")
                                .hasRole("ORG_ADMIN")
                                .requestMatchers(HttpMethod.PATCH , "/api/inbound-orders/**")
                                .hasAnyRole("INBOUND_STAFF" , "ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/inbound-orders/**")
                                .hasAnyRole("INBOUND_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/putaway-tasks/**")
                                .hasAnyRole("INBOUND_STAFF", "INVENTORY_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/subscriptions/*/cancel", "/api/subscriptions/*/resume")
                                .hasRole("ORG_ADMIN")
                                .requestMatchers(HttpMethod.PATCH, "/api/subscriptions/*/billing-key")
                                .hasRole("ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/subscriptions")
                                .hasRole("ORG_ADMIN")
                                .requestMatchers(HttpMethod.GET, "/api/payments")
                                .hasRole("ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/payments/*/refund")
                                .hasRole("ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/payments/webhook")
                                .permitAll()

                                .requestMatchers(HttpMethod.POST, "/api/inventory/disposal-requests/*/approve",
                                        "/api/inventory/disposal-requests/*/reject")
                                .hasRole("ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/inventory/disposal-requests",
                                        "/api/inventory/disposal-requests/*/process")
                                .hasAnyRole("INVENTORY_STAFF", "ORG_ADMIN")
                                .anyRequest()
                                .authenticated())
                .addFilterBefore(corsFilter(allowedOrigins, objectMapper), UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(new JwtAuthenticationFilter(jwtUtil) , UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
}
