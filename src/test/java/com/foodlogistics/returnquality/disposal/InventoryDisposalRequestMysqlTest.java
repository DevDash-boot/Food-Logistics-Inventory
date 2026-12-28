package com.foodlogistics.returnquality.disposal;

import org.junit.jupiter.api.Tag;
import org.springframework.test.context.ActiveProfiles;

// MySQL에서 조직별 폐기 요청 키 제약을 검증한다.
@Tag("mysql")
@ActiveProfiles("prod")
class InventoryDisposalRequestMysqlTest
        extends InventoryDisposalRequestRepositoryTest {
}