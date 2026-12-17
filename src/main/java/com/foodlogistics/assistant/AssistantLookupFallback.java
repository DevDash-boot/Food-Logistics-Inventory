package com.foodlogistics.assistant;

import com.foodlogistics.outbound.outboundOrder.OutboundOrderRes;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

// "1번 출고 요청 상태 알려줘" 같은 말을 서버가 직접 처리하기 위한 규칙. 4B 모델은 조회 도구를 부르지 않거나 도구 이름을 지어낼 때가 있다
final class AssistantLookupFallback {

    private static final Pattern ORDER_NUMBER =
            Pattern.compile("(\\d{1,18})\\s*번\\s*출고|출고\\s*요청\\s*(\\d{1,18})\\s*번");
    private static final List<String> LOOKUP_WORDS =
            List.of("상태", "출고처", "요청일", "수량", "조회", "알려", "보여");
    private static final List<String> ASK_WORDS = List.of("알려", "보여", "조회");
    private static final List<String> INTO_FIELD_WORDS = List.of("입력란", "칸", "적용", "채워");
    private static final List<String> EDIT_WORDS = List.of("바꿔", "변경해", "고쳐", "수정해");
    private static final List<String> HOW_TO_WORDS = List.of("어떻게", "방법", "왜");
    private static final List<String> CHANGE_WORDS =
            List.of("바꿔", "바꾸", "변경해", "고쳐", "고치", "수정", "넣어", "입력해", "취소해");
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private AssistantLookupFallback() {
    }

    // 메시지가 특정 출고 요청의 값을 묻는 말이면 그 번호를, 아니면 null을 돌려준다
    static Long orderIdAskedFor(String message) {
        if (HOW_TO_WORDS.stream().anyMatch(message::contains)
                || CHANGE_WORDS.stream().anyMatch(message::contains)
                || LOOKUP_WORDS.stream().noneMatch(message::contains)) {
            return null;
        }
        Matcher matcher = ORDER_NUMBER.matcher(message);
        if (!matcher.find()) {
            return null;
        }
        return Long.valueOf(matcher.group(1) != null ? matcher.group(1) : matcher.group(2));
    }

    // 조회만 해 달라는 말이 분명하면 모델을 부르기 전에 처리할 수 있도록 번호를, 아니면 null을 돌려준다
    static Long plainLookupOrderId(String message) {
        if (ASK_WORDS.stream().noneMatch(message::contains)
                || INTO_FIELD_WORDS.stream().anyMatch(message::contains)) {
            return null;
        }
        return orderIdAskedFor(message);
    }

    // "1번 출고 요청 수량 고쳐줘"처럼 고쳐 달라면서 무슨 값인지 말하지 않았는지 본다
    static boolean isEditWithoutValue(String message) {
        Matcher matcher = ORDER_NUMBER.matcher(message);
        if (!matcher.find() || EDIT_WORDS.stream().noneMatch(message::contains)
                || HOW_TO_WORDS.stream().anyMatch(message::contains)) {
            return false;
        }
        String rest = matcher.replaceFirst("");
        return !rest.contains("로") && rest.chars().noneMatch(Character::isDigit);
    }

    // 조회 도구의 결과를 사용자에게 보여 줄 문장으로 만든다. 조회하지 못했으면 도구의 안내 문구를 그대로 쓴다
    static String describe(Object result) {
        if (!(result instanceof OutboundOrderRes.OrderDto order)) {
            return String.valueOf(result);
        }
        String quantities = order.getLines().stream()
                .map(line -> String.valueOf(line.getRequestedQuantity()))
                .collect(Collectors.joining(", "));
        return """
                %d번 출고 요청입니다.
                - 상태: %s
                - 출고처: %s
                - 요청일: %s
                - 요청 수량: %s""".formatted(order.getId(), order.getStatus(), order.getCustomerName(),
                order.getRequestedDate() == null ? "-" : order.getRequestedDate().format(DATE_FORMAT),
                quantities.isEmpty() ? "-" : quantities);
    }
}
