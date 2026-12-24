package com.foodlogistics.outbound.allocation;

import org.junit.jupiter.api.Tag;
import org.springframework.test.context.ActiveProfiles;

// 같은 동시성 시나리오를 실제 MySQL에서 돌린다. 갭 잠금과 REPEATABLE READ 때문에 H2에서는 드러나지 않는 문제를 잡는다.
// MysqlMigrationTest와 같은 환경 변수를 쓰며 `./gradlew mysqlMigrationTest`로 함께 돌린다.
@Tag("mysql")
@ActiveProfiles("prod")
class AllocationMysqlConcurrencyTest extends AllocationRealStockConcurrencyTest {
}
