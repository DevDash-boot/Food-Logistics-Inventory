package com.foodlogistics.assistant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// 이름이 비슷한 입력란에 대한 되묻기 규칙 단위 테스트
class AssistantAmbiguityGuardTest {

    private final List<AssistantReq.FieldDto> fields = List.of(
            field("in", "입고 수량"), field("out", "출고 수량"), field("memo", "메모"));

    private static AssistantReq.FieldDto field(String id, String label) {
        return new AssistantReq.FieldDto(id, label, AssistantReq.FieldType.TEXT, "1", List.of());
    }

    private AssistantRes.MessageDto guard(String message, String... changedIds) {
        List<AssistantRes.ChangeDto> changes = Arrays.stream(changedIds)
                .map(id -> new AssistantRes.ChangeDto(id, "1", "20"))
                .toList();
        return AssistantAmbiguityGuard.apply(
                new AssistantRes.MessageDto("c1", AssistantResponseType.CHANGE, changes, null, List.of(), null),
                message, fields);
    }

    private List<String> ids(AssistantRes.MessageDto res) {
        return res.getChanges().stream().map(AssistantRes.ChangeDto::getFieldId).toList();
    }

    @Test
    void 어느_쪽인지_말하지_않았는데_두_칸을_바꾸면_되묻는다() {
        AssistantRes.MessageDto res = guard("수량 20으로 바꿔줘", "in", "out");

        assertThat(res.getType()).isEqualTo(AssistantResponseType.CLARIFY);
        assertThat(res.getChanges()).isEmpty();
        assertThat(res.getAnswer()).contains("입고 수량", "출고 수량");
    }

    @Test
    void 어느_쪽인지_말하지_않았는데_모델이_한_칸을_골라도_되묻는다() {
        assertThat(guard("수량 20으로 바꿔줘", "in").getType()).isEqualTo(AssistantResponseType.CLARIFY);
    }

    @ParameterizedTest
    @ValueSource(strings = {"입고", "입고 쪽이야", "입고 수량 20으로 바꿔줘", "입고수량 20"})
    void 한쪽을_말하면_그_입력란만_남긴다(String message) {
        assertThat(ids(guard(message, "in", "out"))).containsExactly("in");
    }

    @ParameterizedTest
    @ValueSource(strings = {"둘 다 20으로", "수량 모두 20으로", "입고 수량이랑 출고 수량 20으로"})
    void 둘_다_말하면_둘_다_바꾼다(String message) {
        assertThat(ids(guard(message, "in", "out"))).containsExactly("in", "out");
    }

    @Test
    void 이어지는_지시에서_한_칸만_바꾸면_통과한다() {
        assertThat(ids(guard("아니 30으로", "in"))).containsExactly("in");
    }

    @Test
    void 이름이_겹치지_않는_입력란은_그대로_통과한다() {
        assertThat(ids(guard("메모에 파손주의", "memo"))).containsExactly("memo");
    }

    @Test
    void 이름에_숫자가_있는_입력란도_짧은_답으로_고른다() {
        List<AssistantReq.FieldDto> candidates = List.of(
                new AssistantReq.FieldDto("a", "LOT 3 피킹 수량", AssistantReq.FieldType.NUMBER, "1", null),
                new AssistantReq.FieldDto("b", "LOT 4 피킹 수량", AssistantReq.FieldType.NUMBER, "1", null));

        assertThat(AssistantAmbiguityGuard.pick("LOT 4 피킹", candidates)).isEqualTo(candidates.get(1));
        assertThat(AssistantAmbiguityGuard.pick("LOT 4 피킹 수량 30으로", candidates)).isNull();
    }
}
