package com.foodlogistics.assistant;

import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.inventoryBalance.dto.InventoryBalanceResponse;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRes;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import com.foodlogistics.outbound.picking.PickingRes;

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
    private static final Pattern LOT_NUMBER = Pattern.compile("LOT-[A-Za-z0-9-]+");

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

    // "1번 출고 요청 삭제해 줘"처럼 출고 요청을 지워 달라는 말인지 본다
    static boolean isDeleteRequest(String message) {
        return ORDER_NUMBER.matcher(message).find()
                && (message.contains("삭제해") || message.contains("삭제 해"))
                && HOW_TO_WORDS.stream().noneMatch(message::contains);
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

    // 재고를 묻는 말의 LOT 번호, 아니면 null
    static String plainLotNumber(String message) {
        if (ASK_WORDS.stream().noneMatch(message::contains)
                || HOW_TO_WORDS.stream().anyMatch(message::contains)
                || CHANGE_WORDS.stream().anyMatch(message::contains)
                || INTO_FIELD_WORDS.stream().anyMatch(message::contains)) {
            return null;
        }
        Matcher matcher = LOT_NUMBER.matcher(message);
        return matcher.find() ? matcher.group() : null;
    }

    // LOT 조회 결과의 답변 문장
    static String describeLot(Object result) {
        if (!(result instanceof InventoryBalanceResponse.LotDetail lot)) {
            return String.valueOf(result);
        }
        String locations = lot.locations().stream()
                .map(location -> "\n- %s %s: 가용 %d".formatted(location.warehouseName(),
                        location.locationCode(), location.availableQuantity()))
                .collect(Collectors.joining());
        return "%s %s, 유통기한 %s\n가용 %d, 할당 %d, 격리 %d".formatted(lot.productName(), lot.lotNumber(),
                lot.expirationDate(), lot.availableQuantity(), lot.allocatedQuantity(),
                lot.quarantinedQuantity()) + locations;
    }

    static LookupKind plainStatusQuestion(String message) {
        if (HOW_TO_WORDS.stream().anyMatch(message::contains) || CHANGE_WORDS.stream().anyMatch(message::contains)
                || INTO_FIELD_WORDS.stream().anyMatch(message::contains)) {
            return null;
        }
        if (ASK_WORDS.stream().noneMatch(message::contains)) {
            return null;
        }
        if (message.contains("긴급 대기") || message.contains("출고 현황") || message.contains("오늘 피킹")) {
            return LookupKind.SUMMARY;
        }
        if (message.contains("방치") || message.contains("멈춘 작업")) {
            return LookupKind.STALLED;
        }
        if (message.contains("부족 사유")) {
            return LookupKind.SHORT_REASONS;
        }
        if (message.contains("임박")) {
            return LookupKind.EXPIRING;
        }
        return null;
    }

    // 현황 조회 결과를 사용자에게 보여 줄 문장으로 만든다.
    static String describeStatus(LookupKind lookupKind, Object result) {
        if (result instanceof String notice) {
            return notice;
        }
        return switch (lookupKind) {
            case SUMMARY -> describeSummary((OutboundOrderRes.SummaryDto) result);
            case STALLED -> describeStalled((List<?>) result);
            case SHORT_REASONS -> describeShortReasons((List<?>) result);
            case EXPIRING -> describeExpiring((PageResponse<?>) result);
        };
    }

    private static String describeSummary(OutboundOrderRes.SummaryDto summaryDto) {
        String counts = summaryDto.statusCounts().entrySet().stream()
                .map(entry -> statusLabel(entry.getKey()) + " " + entry.getValue() + "건")
                .collect(Collectors.joining(", "));
        return """
                출고 현황입니다.
                - 상태별: %s
                - 오늘 출고 예정: %d건
                - 긴급 대기: %d건
                - 오늘 완료한 피킹: %d건""".formatted(counts, summaryDto.todayScheduled(),
                summaryDto.urgentPending(), summaryDto.todayPickingCompleted());
    }

    private static String describeStalled(List<?> stalled) {
        if (stalled.isEmpty()) {
            return "방치된 작업이 없습니다.";
        }
        return stalled.stream()
                .map(PickingRes.StalledTaskDto.class::cast)
                .map(task -> "- 작업 %d번 (출고 요청 %d번), 담당 %s, %d분 경과".formatted(task.taskId(),
                        task.outboundOrderId(), task.assigneeName(), task.elapsedMinutes()))
                .collect(Collectors.joining("\n", "방치된 작업입니다.\n", ""));
    }

    private static String describeShortReasons(List<?> reasons) {
        if (reasons.isEmpty()) {
            return "부족 기록이 없습니다.";
        }
        return reasons.stream()
                .map(PickingRes.ShortReasonDto.class::cast)
                .map(row -> "- %s: %d라인, 부족 수량 %d".formatted(row.reason(),
                        row.lineCount(), row.shortQuantity()))
                .collect(Collectors.joining("\n", "부족 사유별 현황입니다.\n", ""));
    }

    private static String describeExpiring(PageResponse<?> page) {
        if (page.content().isEmpty()) {
            return "유통기한 임박 재고가 없습니다.";
        }
        String lines = page.content().stream()
                .map(InventoryBalanceResponse.ListItem.class::cast)
                .map(item -> "- %s %s, 유통기한 %s, 위치 %s, 가용 %d".formatted(item.productName(),
                        item.lotNumber(), item.expirationDate(), item.locationCode(), item.availableQuantity()))
                .collect(Collectors.joining("\n", "유통기한 임박 재고입니다.\n", ""));
        long rest = page.totalElements() - page.content().size();
        return rest > 0 ? lines + "\n외 " + rest + "건" : lines;
    }

    // 화면과 같은 상태 이름
    private static String statusLabel(OutboundStatus status) {
        return switch (status) {
            case REQUESTED -> "요청됨";
            case WAITING_STOCK -> "재고 대기";
            case ALLOCATED -> "할당 완료";
            case PICKING -> "피킹 중";
            case INSPECTING -> "검수 중";
            case SHIPPED -> "출고 완료";
            case CANCELLED -> "취소";
        };
    }

    // 조회 도구의 결과를 사용자에게 보여 줄 문장으로 만든다. 조회하지 못했으면 도구의 안내 문구를 그대로 쓴다
    static String describe(Object result) {
        if (!(result instanceof OutboundOrderRes.OrderDto order)) {
            return String.valueOf(result);
        }
        String quantities = order.lines().stream()
                .map(line -> String.valueOf(line.requestedQuantity()))
                .collect(Collectors.joining(", "));
        return """
                %d번 출고 요청입니다.
                - 상태: %s
                - 출고처: %s
                - 요청일: %s
                - 요청 수량: %s""".formatted(order.id(), statusLabel(order.status()), order.customerName(),
                order.requestedDate() == null ? "-" : order.requestedDate().format(DATE_FORMAT),
                quantities.isEmpty() ? "-" : quantities);
    }
}
