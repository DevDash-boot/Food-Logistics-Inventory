package com.foodlogistics.common;

import org.springframework.test.context.TestPropertySource;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

// 가짜 재고 id를 쓰는 테스트의 H2 외래키 검사 해제
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@TestPropertySource(properties = "spring.datasource.hikari.connection-init-sql=SET REFERENTIAL_INTEGRITY FALSE")
public @interface DisableForeignKeys {
}
