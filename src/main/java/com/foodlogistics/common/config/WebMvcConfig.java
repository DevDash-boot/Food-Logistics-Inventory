package com.foodlogistics.common.config;

import com.foodlogistics.common.web.ValidatedPageableArgumentResolver;
import com.foodlogistics.subscription.billing.SubscriptionAccessInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

// 리졸버 등록
@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

    private final SubscriptionAccessInterceptor subscriptionAccessInterceptor;

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(new ValidatedPageableArgumentResolver());
    }

    // 구독이 유효하지 않으면 업무 데이터 변경 요청을 차단
    // 인터셉터 내부에서 POST·PATCH만 검사하고 GET 조회는 통과
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(subscriptionAccessInterceptor)
                .addPathPatterns(
                        // 입고
                        "/api/inbound-orders/**",
                        "/api/putaway-tasks/**" ,

                        // 재고·창고
                        "/api/product-categories/**",
                        "/api/products/**",
                        "/api/suppliers/**",
                        "/api/warehouses/**",
                        "/api/storage-locations/**",

                        // 출고
                        "/api/outbound-orders/**",
                        "/api/picking-tasks/**",
                        "/api/customers/**",

                        // 반품·품질
                        "/api/returns/**"
                );
    }
}
