package com.foodlogistics.assistant;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

@Component
@ConditionalOnProperty(name = "wms.assistant.enabled", havingValue = "true")
public class AssistantChangeValidator {

    public AssistantRes.MessageDto validate(String conversationId,
                                            AssistantDraft draft,
                                            List<AssistantReq.FieldDto> fields) {
        return validate(conversationId, draft, fields, List.of());
    }

    // AI의 변경안을 검사해서 통과한 것만 응답으로 만든다
    public AssistantRes.MessageDto validate(String conversationId,
                                            AssistantDraft draft,
                                            List<AssistantReq.FieldDto> fields,
                                            List<String> sources) {
        // 준비: 통과한 변경안을 담을 리스트와 경고 문구
        List<AssistantRes.ChangeDto> changeDtoList = new ArrayList<>();
        String warningMessage = null;
        // 검사: AI가 제안한 변경안을 하나씩 확인한다
        if (draft.changes() != null) {
            for (AssistantDraft.Change change : draft.changes()) {
                // 모델이 목록 안에 null을 섞어 보낼 수 있다
                if (change == null) {
                    continue;
                }
                // AI가 말한 입력란을 화면에서 찾는다
                AssistantReq.FieldDto field = null;
                for (AssistantReq.FieldDto f : fields) {
                    if (f.fieldId().equals(change.fieldId())) {
                        field = f;
                        break;
                    }
                }

                // 화면에 없는 입력란이면 버린다
                if (field == null) {
                    warningMessage = "화면에 없는 입력란은 제외했습니다.";
                    continue;
                }

                // 비밀번호·카드·계좌 입력란이면 버린다
                if (isSensitive(field.label())) {
                    warningMessage = "민감한 입력란은 변경할 수 없습니다.";
                    continue;
                }

                // 숫자 입력란인데 숫자가 아니면 버린다
                if (field.type() == AssistantReq.FieldType.NUMBER && !isNumber(change.after())) {
                    warningMessage = "숫자 입력란에는 숫자만 넣을 수 있습니다.";
                    continue;
                }

                // 날짜 입력란인데 날짜가 아니면 버린다
                if (field.type() == AssistantReq.FieldType.DATE && !isDate(change.after())) {
                    warningMessage = "날짜 형식이 올바르지 않습니다.";
                    continue;
                }

                // 날짜+시각 형식 검사
                if (field.type() == AssistantReq.FieldType.DATETIME && !isDateTime(change.after())) {
                    warningMessage = "날짜와 시각 형식이 올바르지 않습니다.";
                    continue;
                }
                // 선택 입력란인데 선택지에 없는 값이면 버린다
                if (field.type() == AssistantReq.FieldType.SELECT && !isOption(change.after(), field.options())) {
                    warningMessage = "선택지에 없는 값입니다.";
                    continue;
                }

                // 모든 검사를 통과했으면 변경안으로 담는다
                AssistantRes.ChangeDto changeDto = new AssistantRes.ChangeDto(change.fieldId(), field.value(), change.after());
                changeDtoList.add(changeDto);
            }
        }

        // 종류 결정: 변경하라는데 통과한 게 하나도 없으면 되묻기로 바꾼다
        AssistantResponseType type = draft.type();
        if (type == AssistantResponseType.CHANGE && changeDtoList.isEmpty()) {
            type = AssistantResponseType.CLARIFY;
        }
        // 반환: 검사 결과를 응답 DTO로 만든다
        return new AssistantRes.MessageDto(conversationId, type, changeDtoList, AssistantAnswerCleaner.clean(draft.answer()),
                type == AssistantResponseType.ANSWER ? sources : List.of(), warningMessage);
    }

    // 숫자로 읽을 수 있는 값인지 확인한다
    private boolean isNumber(String value) {
        if (value == null) {
            return false;
        }
        try {
            new BigDecimal(value);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    // yyyy-MM-dd 형식의 실제 날짜인지 확인한다
    private boolean isDate(String value) {
        if (value == null) {
            return false;
        }
        try {
            LocalDate.parse(value);
            return true;
        } catch (DateTimeParseException e) {
            return false;
        }
    }

    // yyyy-MM-ddTHH:mm 형식 확인
    private boolean isDateTime(String value) {
        if (value == null) {
            return false;
        }
        try {
            LocalDateTime.parse(value);
            return true;
        } catch (DateTimeParseException e) {
            return false;
        }
    }

    // 선택지 목록에 있는 값인지 확인한다
    private boolean isOption(String value, List<String> options) {
        if (value == null || options == null) {
            return false;
        }
        return options.contains(value);
    }

    // 비밀번호·카드·계좌처럼 AI가 건드리면 안 되는 입력란인지 확인한다
    private boolean isSensitive(String label) {
        if (label.contains("비밀번호") || label.contains("카드") || label.contains("계좌")) {
            return true;
        }
        return false;
    }
}
