package com.foodlogistics.assistant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

// 서버가 대신 조회할 질문인지 가르는 규칙 단위 테스트
class AssistantLookupFallbackTest {

    @ParameterizedTest
    @ValueSource(strings = {"12번 출고 요청 상태 알려줘", "12 번 출고 요청의 출고처 이름 알려줘",
            "출고 요청 12번 요청일 알려줘", "12번 출고 수량 보여줘"})
    void 출고_요청의_값을_묻는_말에서_번호를_찾는다(String message) {
        assertThat(AssistantLookupFallback.orderIdAskedFor(message)).isEqualTo(12L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"수량 20으로 바꿔줘", "출고 상태에는 뭐가 있는지 알려줘",
            "12번 출고 요청은 어떻게 취소해? 알려줘", "12번 출고 요청 고마워",
            "12번 출고 요청 수량 고쳐줘", "12번 출고 요청 수량 바꿔줘", "12번 출고 요청 수량 변경해줘", "12번 출고 요청 수량 수정해줘"})
    void 조회_질문이_아니면_대신_조회하지_않는다(String message) {
        assertThat(AssistantLookupFallback.orderIdAskedFor(message)).isNull();
    }

    @Test
    void 조회만_해_달라는_말은_모델_전에_처리한다() {
        assertThat(AssistantLookupFallback.plainLookupOrderId("12번 출고 요청 상태 알려줘")).isEqualTo(12L);
        assertThat(AssistantLookupFallback.plainLookupOrderId("12번 출고 요청 수량 조회해서 적용해줘")).isNull();
        assertThat(AssistantLookupFallback.plainLookupOrderId("12번 출고 요청 수량을 수량 칸에 보여줘")).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"12번 출고 요청 수량 고쳐줘", "출고 요청 12번 수량 바꿔줘"})
    void 값_없이_고쳐_달라는_말을_알아본다(String message) {
        assertThat(AssistantLookupFallback.isEditWithoutValue(message)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"12번 출고 요청 수량 20으로 고쳐줘", "12번 출고 요청 수량으로 바꿔줘",
            "12번 출고 요청 수량 어떻게 고쳐?", "수량 고쳐줘"})
    void 값이_있거나_출고_번호가_없으면_모델에_맡긴다(String message) {
        assertThat(AssistantLookupFallback.isEditWithoutValue(message)).isFalse();
    }

    @Test
    void 조회하지_못했으면_도구의_안내_문구를_그대로_쓴다() {
        assertThat(AssistantLookupFallback.describe("출고 요청을 찾을 수 없습니다."))
                .isEqualTo("출고 요청을 찾을 수 없습니다.");
    }
}
