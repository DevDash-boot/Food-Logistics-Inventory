package com.foodlogistics.returnquality.returnorder;

import org.junit.jupiter.api.Tag;
import org.springframework.test.context.ActiveProfiles;

// 실제 MySQL에서 반품 접수와 재입고의 동시 처리를 검증한다.
@Tag("mysql")
@ActiveProfiles("prod")
class ReturnOrderMysqlConcurrencyTest extends ReturnOrderConcurrencyTest {
}