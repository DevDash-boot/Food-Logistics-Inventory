package com.foodlogistics.common;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

// 실제 MySQL에 마이그레이션 전체를 적용하고 엔티티와 스키마가 맞는지 확인한다. (#15 15-1)
// prod 프로필은 Flyway를 켜고 ddl-auto를 validate로 둔다. 앱이 뜨는 것만으로 두 가지가 모두 검증된다.
// MySQL이 필요해 기본 test에서는 빠지고 `./gradlew mysqlMigrationTest`로 돌린다. CI는 migration-mysql 작업이 실행한다.
// 필요한 환경 변수: SPRING_DATASOURCE_URL, SPRING_DATASOURCE_USERNAME, SPRING_DATASOURCE_PASSWORD (빈 DB 권장)
@Tag("mysql")
@SpringBootTest
@ActiveProfiles("prod")
class MysqlMigrationTest {

    @Autowired
    DataSource dataSource;

    @Test
    void 마이그레이션_전체가_MySQL에_적용되고_엔티티와_스키마가_맞는다() throws IOException {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        Integer failed = jdbc.queryForObject(
                "select count(*) from flyway_schema_history where success = 0", Integer.class);
        Integer applied = jdbc.queryForObject(
                "select count(*) from flyway_schema_history where success = 1 and version is not null", Integer.class);
        int files = new PathMatchingResourcePatternResolver().getResources("classpath:db/migration/V*.sql").length;

        assertThat(failed).as("실패한 마이그레이션").isZero();
        assertThat(applied).as("적용된 마이그레이션 수와 db/migration의 파일 수").isEqualTo(files);
    }
}
