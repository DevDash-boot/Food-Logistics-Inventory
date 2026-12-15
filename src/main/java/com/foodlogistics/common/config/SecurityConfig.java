package com.foodlogistics.common.config;

import com.foodlogistics.account.auth.JwtAuthenticationFilter;
import com.foodlogistics.account.auth.JwtUtil;
import com.foodlogistics.account.auth.LoginUserService;
import com.foodlogistics.common.security.SecurityErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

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
    SecurityFilterChain filterChain(HttpSecurity http , JwtUtil jwtUtil , SecurityErrorHandler securityErrorHandler) throws Exception {
        // JWT + Authorization 이므로 csrf , 폼로그인 , httpBasic은 비활성화.
        http.csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
                .sessionManagement(s ->
                        s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(f -> f.disable())
                .httpBasic(b -> b.disable())
                .logout(l -> l.disable())
                .exceptionHandling(e ->
                        e.authenticationEntryPoint(securityErrorHandler)
                                .accessDeniedHandler(securityErrorHandler))
                .authorizeHttpRequests(auth ->
                        auth.requestMatchers("/api/health", "/api/auth/login", "/api/organizations", "/api/auth/refresh")
                                .permitAll()

                                .requestMatchers("/", "/login", "/inbound", "/inbound/putaway", "/inventory",
                                        "/outbound", "/returns", "/subscription", "/error", "/css/**", "/js/**",
                                        "/favicon.ico")
                                .permitAll()

                                .requestMatchers(HttpMethod.POST , "/api/users")
                                .hasRole("ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/outbound-orders/**")
                                .hasAnyRole("OUTBOUND_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.PATCH, "/api/outbound-orders/**")
                                .hasAnyRole("OUTBOUND_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/customers")
                                .hasAnyRole("OUTBOUND_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/returns/**")
                                .hasAnyRole("QUALITY_STAFF", "ORG_ADMIN")
                                .requestMatchers(HttpMethod.GET, "/api/audit-logs")
                                .hasRole("ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/subscriptions")
                                .hasRole("ORG_ADMIN")
                                .requestMatchers(HttpMethod.POST, "/api/payments/webhook")
                                .permitAll()
                                .anyRequest()
                                .authenticated())
                .addFilterBefore(new JwtAuthenticationFilter(jwtUtil) , UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
}