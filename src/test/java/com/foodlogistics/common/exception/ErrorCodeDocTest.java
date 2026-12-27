package com.foodlogistics.common.exception;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

// ErrorCode 전체 값이 API 명세의 공통 에러 코드표와 같은지 확인한다. (#14 14-1 ①)
class ErrorCodeDocTest {

    private static final Path API_SPEC = Path.of("docs", "설계", "API-명세.md");

    // 코드표의 한 행, 예 | 409 | `INVALID_STATE` | 설명 |
    private static final Pattern ROW = Pattern.compile("^\\|\\s*(\\d{3})\\s*\\|\\s*`([A-Z_]+)`\\s*\\|");

    // 공통 에러 코드표 구간의 행만 읽는다.
    private Map<String, Integer> readDocCodes() throws IOException {
        Map<String, Integer> codes = new TreeMap<>();
        boolean inTable = false;
        for (String line : Files.readAllLines(API_SPEC)) {
            if (line.startsWith("### 공통 에러 코드표")) {
                inTable = true;
                continue;
            }
            if (inTable && line.startsWith("#")) {
                break;
            }
            if (!inTable) {
                continue;
            }
            Matcher m = ROW.matcher(line);
            if (m.find()) {
                codes.put(m.group(2), Integer.parseInt(m.group(1)));
            }
        }
        return codes;
    }

    @Test
    void ErrorCode의_모든_값이_API_명세_에러_코드표에_있다() throws IOException {
        Map<String, Integer> doc = readDocCodes();
        assertThat(doc).as("에러 코드표를 읽지 못했다").isNotEmpty();

        TreeSet<String> missingInDoc = new TreeSet<>();
        for (ErrorCode code : ErrorCode.values()) {
            if (!doc.containsKey(code.name())) {
                missingInDoc.add(code.name());
            }
        }

        assertThat(missingInDoc)
                .as("ErrorCode에는 있지만 docs/설계/API-명세.md 공통 에러 코드표에 없는 값")
                .isEmpty();
    }

    @Test
    void API_명세_에러_코드표의_모든_값이_ErrorCode에_있다() throws IOException {
        TreeSet<String> enumNames = new TreeSet<>();
        for (ErrorCode code : ErrorCode.values()) {
            enumNames.add(code.name());
        }

        TreeSet<String> missingInCode = new TreeSet<>(readDocCodes().keySet());
        missingInCode.removeAll(enumNames);

        assertThat(missingInCode)
                .as("명세 코드표에는 있지만 ErrorCode에 없는 값")
                .isEmpty();
    }

    @Test
    void 명세의_HTTP_상태와_ErrorCode의_상태가_같다() throws IOException {
        Map<String, Integer> doc = readDocCodes();

        TreeSet<String> different = new TreeSet<>();
        for (ErrorCode code : ErrorCode.values()) {
            Integer docStatus = doc.get(code.name());
            if (docStatus != null && docStatus != code.getStatus().value()) {
                different.add(code.name() + " 명세=" + docStatus + " 코드=" + code.getStatus().value());
            }
        }

        assertThat(different).as("HTTP 상태가 다른 값").isEmpty();
    }
}
