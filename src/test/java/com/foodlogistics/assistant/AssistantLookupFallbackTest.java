package com.foodlogistics.assistant;

import com.foodlogistics.outbound.outboundOrder.OutboundOrderRes;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import org.junit.jupiter.params.provider.CsvSource;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.time.LocalDate;
import com.foodlogistics.inventory.domain.inventoryBalance.dto.InventoryBalanceResponse;
import com.foodlogistics.common.response.PageResponse;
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

    @ParameterizedTest
    @CsvSource({"REQUESTED,요청됨", "WAITING_STOCK,재고 대기", "ALLOCATED,할당 완료", "PICKING,피킹 중",
            "INSPECTING,검수 중", "SHIPPED,출고 완료", "CANCELLED,취소"})
    void 상태는_화면과_같은_이름으로_보여_준다(OutboundStatus status, String label) {
        OutboundOrderRes.OrderDto order = new OutboundOrderRes.OrderDto(1L, status, null, 1L, "행복마트",
                List.of(), null, null, null, false, null);

        assertThat(AssistantLookupFallback.describe(order)).contains("상태: " + label + "\n");
    }

    @Test
    void 조회하지_못했으면_도구의_안내_문구를_그대로_쓴다() {
        assertThat(AssistantLookupFallback.describe("출고 요청을 찾을 수 없습니다."))
                .isEqualTo("출고 요청을 찾을 수 없습니다.");
    }

    @Test
    void 출고_요청_삭제_요청은_방법을_묻는_말과_구분한다() {
        assertThat(AssistantLookupFallback.isDeleteRequest("1번 출고 요청을 삭제해 줘")).isTrue();
        assertThat(AssistantLookupFallback.isDeleteRequest("1번 출고 요청은 어떻게 삭제해?")).isFalse();
        assertThat(AssistantLookupFallback.isDeleteRequest("메모 삭제해 줘")).isFalse();
    }

    @Test
    void 임박_재고를_묻는_말을_판별한다() {
        assertThat(AssistantLookupFallback.plainStatusQuestion("유통기한 임박 재고 알려줘")).isEqualTo(LookupKind.EXPIRING);
        assertThat(AssistantLookupFallback.plainStatusQuestion("임박 재고는 어떻게 처리해? 알려줘")).isNull();
        assertThat(AssistantLookupFallback.plainStatusQuestion("재고 알려줘")).isNull();
    }

    @Test
    void 재고를_묻는_말에서_LOT_번호를_꺼낸다() {
        assertThat(AssistantLookupFallback.plainLotNumber("LOT-20261201-1의 재고 알려줘")).isEqualTo("LOT-20261201-1");
        assertThat(AssistantLookupFallback.plainLotNumber("LOT-20261201-1 수량 바꿔줘")).isNull();
        assertThat(AssistantLookupFallback.plainLotNumber("LOT-20261201-1 칸에 적용해 보여줘")).isNull();
        assertThat(AssistantLookupFallback.plainLotNumber("재고 알려줘")).isNull();
    }

    @Test
    void 출고_현황의_상태를_화면과_같은_이름으로_보여_준다() {
        var summary = new OutboundOrderRes.SummaryDto(new EnumMap<>(Map.of(OutboundStatus.REQUESTED, 3L,
                OutboundStatus.WAITING_STOCK, 1L)), 2, 1, 4, 0);

        assertThat(AssistantLookupFallback.describeStatus(LookupKind.SUMMARY, summary))
                .contains("상태별: 요청됨 3건, 재고 대기 1건")
                .doesNotContain("REQUESTED", "WAITING_STOCK");
    }

    @Test
    void 임박_재고를_줄마다_보여_주고_남은_건수를_알린다() {
        var item = new InventoryBalanceResponse.ListItem(1L, "SKU", "우유", "LOT-1",
                LocalDate.of(2026, 12, 25), "1창고", "A-01", 7, 0, 0, 7);

        assertThat(AssistantLookupFallback.describeStatus(LookupKind.EXPIRING,
                new PageResponse<>(List.of(item), 0, 20, 3, 1)))
                .contains("우유 LOT-1, 유통기한 2026-12-25, 위치 A-01, 가용 7", "외 2건");
        assertThat(AssistantLookupFallback.describeStatus(LookupKind.EXPIRING,
                new PageResponse<>(List.of(), 0, 20, 0, 0)))
                .isEqualTo("유통기한 임박 재고가 없습니다.");
    }

    @Test
    void LOT_상세를_수량과_위치로_보여_준다() {
        var location = new InventoryBalanceResponse.LocationItem(1L, "1창고", "A-01", 7, 2, 1, 10);
        var lot = new InventoryBalanceResponse.LotDetail(1L, "LOT-1", "SKU", "우유", LocalDate.of(2026, 12, 1),
                LocalDate.of(2026, 12, 25), 7, 2, 1, 10, List.of(location));

        assertThat(AssistantLookupFallback.describeLot(lot))
                .contains("우유 LOT-1, 유통기한 2026-12-25", "가용 7, 할당 2, 격리 1", "1창고 A-01: 가용 7");
        assertThat(AssistantLookupFallback.describeLot("해당 LOT를 찾을 수 없습니다."))
                .isEqualTo("해당 LOT를 찾을 수 없습니다.");
    }
}
