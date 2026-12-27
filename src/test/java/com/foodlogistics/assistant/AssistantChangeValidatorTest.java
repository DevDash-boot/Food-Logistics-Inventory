package com.foodlogistics.assistant;

import com.foodlogistics.assistant.AssistantReq.FieldDto;
import com.foodlogistics.assistant.AssistantReq.FieldType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// 변경안 검증 규칙 단위 테스트. Spring, Ollama 없이 돈다. (#30)
class AssistantChangeValidatorTest {

    private final AssistantChangeValidator validator = new AssistantChangeValidator();

    // 테스트에서 쓸 화면의 입력란들
    private final List<FieldDto> fields = List.of(
            new FieldDto("quantity", "수량", FieldType.NUMBER, "10", null),
            new FieldDto("dueDate", "납기일", FieldType.DATE, "2026-12-17", null),
            new FieldDto("storage", "보관 방식", FieldType.SELECT, "냉장", List.of("냉장", "냉동")),
            new FieldDto("memo", "메모", FieldType.TEXT, "", null),
            new FieldDto("password", "비밀번호", FieldType.TEXT, "", null),
            new FieldDto("card", "카드 번호", FieldType.TEXT, "", null),
            new FieldDto("account", "계좌 번호", FieldType.TEXT, "", null));

    // AI가 이런 변경안을 보냈다고 치고 검사를 돌린다
    private AssistantRes.MessageDto validate(AssistantDraft.Change... changes) {
        AssistantDraft draft = new AssistantDraft(AssistantResponseType.CHANGE, Arrays.asList(changes), null);
        return validator.validate("conv-1", draft, fields);
    }

    private static AssistantDraft.Change change(String fieldId, String after) {
        return new AssistantDraft.Change(fieldId, after);
    }

    // ===== 통과하는 경우 =====

    @Test
    void 올바른_변경안은_통과하고_before는_화면의_현재값이다() {
        AssistantRes.MessageDto res = validate(change("quantity", "20"));

        assertThat(res.getType()).isEqualTo(AssistantResponseType.CHANGE);
        assertThat(res.getConversationId()).isEqualTo("conv-1");
        assertThat(res.getWarning()).isNull();
        assertThat(res.getChanges()).singleElement().satisfies(c -> {
            assertThat(c.getFieldId()).isEqualTo("quantity");
            assertThat(c.getBefore()).isEqualTo("10");
            assertThat(c.getAfter()).isEqualTo("20");
        });
    }

    @Test
    void 날짜_선택지_문자_입력란도_올바르면_통과한다() {
        AssistantRes.MessageDto res = validate(
                change("dueDate", "2026-12-21"), change("storage", "냉동"), change("memo", "파손주의"));

        assertThat(res.getChanges()).extracting(AssistantRes.ChangeDto::getFieldId)
                .containsExactly("dueDate", "storage", "memo");
    }

    // ===== 버리는 경우 =====

    @Test
    void 화면에_없는_입력란은_버린다() {
        AssistantRes.MessageDto res = validate(change("price", "5000"));

        assertThat(res.getChanges()).isEmpty();
        assertThat(res.getWarning()).isEqualTo("화면에 없는 입력란은 제외했습니다.");
    }

    @Test
    void 날짜와_시각_값이_없으면_버린다() {
        AssistantDraft draft = new AssistantDraft(AssistantResponseType.CHANGE,
                List.of(change("shipAt", null)), null);

        AssistantRes.MessageDto res = validator.validate("conv-1", draft,
                List.of(new FieldDto("shipAt", "출고일", FieldType.DATETIME, "", null)));

        assertThat(res.getChanges()).isEmpty();
        assertThat(res.getWarning()).isEqualTo("날짜와 시각 형식이 올바르지 않습니다.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"password", "card", "account"})
    void 민감한_입력란은_버린다(String fieldId) {
        AssistantRes.MessageDto res = validate(change(fieldId, "1234"));

        assertThat(res.getChanges()).isEmpty();
        assertThat(res.getWarning()).isEqualTo("민감한 입력란은 변경할 수 없습니다.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"스무개", "20개", ""})
    void 숫자_입력란에_숫자가_아니면_버린다(String after) {
        AssistantRes.MessageDto res = validate(change("quantity", after));

        assertThat(res.getChanges()).isEmpty();
        assertThat(res.getWarning()).isEqualTo("숫자 입력란에는 숫자만 넣을 수 있습니다.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-13-40", "내일", "2026/12/21"})
    void 날짜_입력란에_날짜가_아니면_버린다(String after) {
        AssistantRes.MessageDto res = validate(change("dueDate", after));

        assertThat(res.getChanges()).isEmpty();
        assertThat(res.getWarning()).isEqualTo("날짜 형식이 올바르지 않습니다.");
    }

    @Test
    void 선택지에_없는_값은_버린다() {
        AssistantRes.MessageDto res = validate(change("storage", "미지근"));

        assertThat(res.getChanges()).isEmpty();
        assertThat(res.getWarning()).isEqualTo("선택지에 없는 값입니다.");
    }

    @Test
    void 값이_없는_변경안은_버린다() {
        AssistantRes.MessageDto res = validate(change("quantity", null));

        assertThat(res.getChanges()).isEmpty();
    }

    @Test
    void 변경안_목록에_null이_섞여도_나머지는_검사한다() {
        AssistantRes.MessageDto res = validate(null, change("quantity", "20"));

        assertThat(res.getChanges()).extracting(AssistantRes.ChangeDto::getFieldId).containsExactly("quantity");
    }

    // ===== 응답 종류 =====

    @Test
    void 일부만_유효하면_유효한_것만_남기고_경고한다() {
        AssistantRes.MessageDto res = validate(change("quantity", "20"), change("price", "5000"));

        assertThat(res.getType()).isEqualTo(AssistantResponseType.CHANGE);
        assertThat(res.getChanges()).extracting(AssistantRes.ChangeDto::getFieldId).containsExactly("quantity");
        assertThat(res.getWarning()).isNotNull();
    }

    @Test
    void 전부_무효하면_되묻기로_바뀐다() {
        AssistantRes.MessageDto res = validate(change("price", "5000"), change("quantity", "스무개"));

        assertThat(res.getType()).isEqualTo(AssistantResponseType.CLARIFY);
        assertThat(res.getChanges()).isEmpty();
    }

    @Test
    void 변경안_목록이_null이면_되묻기로_바뀐다() {
        AssistantDraft draft = new AssistantDraft(AssistantResponseType.CHANGE, null, null);

        AssistantRes.MessageDto res = validator.validate("conv-1", draft, fields);

        assertThat(res.getType()).isEqualTo(AssistantResponseType.CLARIFY);
    }

    @Test
    void 답변은_종류와_문장을_그대로_돌려준다() {
        AssistantDraft draft = new AssistantDraft(AssistantResponseType.ANSWER, null, "현재 수량은 10입니다.");

        AssistantRes.MessageDto res = validator.validate("conv-1", draft, fields);

        assertThat(res.getType()).isEqualTo(AssistantResponseType.ANSWER);
        assertThat(res.getAnswer()).isEqualTo("현재 수량은 10입니다.");
        assertThat(res.getChanges()).isEmpty();
    }
}
