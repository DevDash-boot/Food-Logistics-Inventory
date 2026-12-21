package com.foodlogistics.common;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.IOException;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

// 자동 테스트는 H2에서 Flyway를 끄므로 마이그레이션 파일 이름은 MySQL에서 앱을 켤 때만 검사된다.
// 버전이 겹치거나 이름 형식이 틀린 파일을 병합 전에 잡기 위해 파일 이름만 검사한다.
class MigrationVersionTest {

    private static final Pattern FILE_NAME = Pattern.compile("^V(\\d+(?:_\\d+)*)__(.+)\\.sql$");

    private static List<String> migrationFileNames() throws IOException {
        Resource[] resources = new PathMatchingResourcePatternResolver()
                .getResources("classpath:db/migration/*.sql");
        return Arrays.stream(resources).map(Resource::getFilename).sorted().toList();
    }

    // Flyway와 같은 방식으로 버전을 비교한다. 밑줄은 점이고 끝의 0은 같은 버전으로 본다.
    static String normalizedVersion(String version) {
        List<BigInteger> parts = new ArrayList<>();
        for (String part : version.split("_")) {
            parts.add(new BigInteger(part));
        }
        while (parts.size() > 1 && parts.get(parts.size() - 1).signum() == 0) {
            parts.remove(parts.size() - 1);
        }
        return String.join(".", parts.stream().map(BigInteger::toString).toList());
    }

    // 버전별로 파일 이름을 모아 둘 이상인 것만 돌려준다.
    static Map<String, List<String>> duplicates(List<String> fileNames) {
        Map<String, List<String>> byVersion = new HashMap<>();
        for (String name : fileNames) {
            Matcher matcher = FILE_NAME.matcher(name);
            if (matcher.matches()) {
                byVersion.computeIfAbsent(normalizedVersion(matcher.group(1)), k -> new ArrayList<>()).add(name);
            }
        }
        byVersion.values().removeIf(names -> names.size() < 2);
        return byVersion;
    }

    @Test
    void 마이그레이션_파일이_하나_이상_있다() throws IOException {
        assertThat(migrationFileNames()).isNotEmpty();
    }

    @Test
    void 마이그레이션_파일_이름은_V버전_밑줄_두_개_설명_형식이다() throws IOException {
        List<String> invalid = migrationFileNames().stream()
                .filter(name -> !FILE_NAME.matcher(name).matches())
                .toList();

        assertThat(invalid)
                .as("형식은 V<버전>__<설명>.sql이다. 버전과 설명 사이의 밑줄은 두 개다.")
                .isEmpty();
    }

    @Test
    void 마이그레이션_버전이_겹치지_않는다() throws IOException {
        Map<String, List<String>> duplicated = duplicates(migrationFileNames());

        assertThat(duplicated)
                .as("겹치면 MySQL에서 앱이 켜지지 않는다. 나중에 병합하는 쪽이 날짜나 순번을 바꾼다.")
                .isEmpty();
    }

    @Test
    void 겹침_검사는_같은_버전을_찾아낸다() {
        Map<String, List<String>> duplicated = duplicates(List.of(
                "V20261217_1__add_ai_session_tables.sql",
                "V20261217_1__add_lot_recall.sql",
                "V20261217_2__other.sql"));

        assertThat(duplicated).containsOnlyKeys("20261217.1");
        assertThat(duplicated.get("20261217.1")).hasSize(2);
    }

    @Test
    void 끝의_0만_다른_버전도_같은_버전으로_본다() {
        assertThat(normalizedVersion("1")).isEqualTo(normalizedVersion("1_0"));
        assertThat(duplicates(List.of("V1__init.sql", "V1_0__again.sql"))).hasSize(1);
        assertThat(normalizedVersion("20261221_1")).isNotEqualTo(normalizedVersion("20261221_2"));
    }
}
