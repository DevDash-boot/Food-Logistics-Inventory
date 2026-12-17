package com.foodlogistics.assistant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// 출처를 붙일지 정하는 규칙 단위 테스트
class AssistantSourcePolicyTest {

    private final List<AssistantReq.FieldDto> fields = List.of(
            new AssistantReq.FieldDto("price", "단가", AssistantReq.FieldType.NUMBER, "1000", List.of()));

    @ParameterizedTest
    @ValueSource(strings = {"FEFO는 유통기한이 빠른 LOT를 우선으로 선택합니다.",
            "검수 전에는 가용 재고로 복귀하지 않습니다."})
    void 문서_내용으로_한_답에는_출처를_붙인다(String answer) {
        assertThat(AssistantSourcePolicy.isFromDocuments(answer, fields, 0)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"현재 화면의 단가는 1000입니다.", "색상을 변경할 수 있는 입력란이 없습니다.",
            "구내식당 메뉴는 알 수 없습니다.",
            "구내식당 메뉴에 대한 정보는 알지 못합니다."})
    void 화면_값이거나_답하지_못한_경우에는_붙이지_않는다(String answer) {
        assertThat(AssistantSourcePolicy.isFromDocuments(answer, fields, 0)).isFalse();
    }

    @Test
    void DB를_조회해서_한_답에는_붙이지_않는다() {
        assertThat(AssistantSourcePolicy.isFromDocuments("상태는 REQUESTED입니다.", fields, 1)).isFalse();
    }
}
