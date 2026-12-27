package com.foodlogistics.assistant;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalanceService;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderService;
import com.foodlogistics.outbound.picking.PickingService;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "wms.assistant.enabled", havingValue = "true")
public class AssistantOutboundTools {

    // 요청 한 번에서 도구를 부른 횟수를 세는 이름과 한도
    static final String CALL_COUNT = "toolCallCount";
    static final int MAX_CALLS = 3;
    // 피킹 현황 조회 권한 여부를 담는 이름
    static final String CAN_VIEW_PICKING = "canViewPicking";
    // 방치 작업 판정 기준 시간
    private static final int STALLED_MINUTES = 60;

    private final OutboundOrderService outboundOrderService;
    private final PickingService pickingService;
    private final InventoryBalanceService inventoryBalanceService;

    // AI가 부르는 조회 도구: 로그인한 조직의 출고 요청만 읽어 온다
    @Tool(description = "출고 요청 번호로 저장된 출고 요청의 상태, 요청일, 출고처, 상품별 수량을 조회한다")
    public Object getOutboundOrder(@ToolParam(description = "출고 요청 번호") Long orderId,
                                   ToolContext toolContext) {
        return lookup(toolContext, organizationId -> {
            try {
                return outboundOrderService.detail(organizationId, orderId);
            } catch (ApiException e) {
                return "출고 요청을 찾을 수 없습니다.";
            }
        });
    }

    @Tool(description = "출고 현황 요약을 조회한다. 상태별 건수, 오늘 출고 예정, 긴급 대기, 오늘 완료한 피킹 건수")
    public Object getOutboundSummary(ToolContext toolContext) {
        return lookup(toolContext, outboundOrderService::summary);
    }

    @Tool(description = "시작한 지 오래됐는데 끝나지 않은 피킹 작업을 조회한다")
    public Object getStalledPickingTasks(ToolContext toolContext) {
        return pickingLookup(toolContext, id -> pickingService.stalledTasks(id, STALLED_MINUTES));
    }

    @Tool(description = "피킹 부족 사유별 라인 수와 부족 수량을 조회한다")
    public Object getShortReasons(ToolContext toolContext) {
        return pickingLookup(toolContext, id -> pickingService.shortReasons(id, null, null));
    }

    @Tool(description = "유통기한이 임박한 재고의 상품, LOT 번호, 유통기한, 창고 위치, 수량을 조회한다. 첫 20건과 전체 건수를 돌려준다")
    public Object getExpiringInventory(ToolContext toolContext) {
        return lookup(toolContext, id -> inventoryBalanceService.getExpiringInventory(id, 0));
    }

    @Tool(description = "LOT 번호로 그 LOT의 유통기한, 가용·할당·격리 수량, 창고 위치별 수량을 조회한다")
    public Object getLotStock(@ToolParam(description = "LOT 번호") String lotNumber, ToolContext toolContext) {
        return lookup(toolContext, id -> {
            try {
                return inventoryBalanceService.getLotDetail(id, lotNumber);
            } catch (ApiException e) {
                // 없는 번호와 중복 번호의 구분
                return e.getErrorCode() == ErrorCode.NOT_FOUND ? "해당 LOT를 찾을 수 없습니다." : e.getMessage();
            }
        });
    }

    // 업무 API와 같은 역할 제한
    private Object pickingLookup(ToolContext toolContext, Function<Long, Object> query) {
        if (!Boolean.TRUE.equals(toolContext.getContext().get(CAN_VIEW_PICKING))) {
            return "피킹 현황을 조회할 권한이 없습니다.";
        }
        return lookup(toolContext, query);
    }

    // 모든 도구 공통의 횟수 제한과 조직 확인
    private Object lookup(ToolContext toolContext, Function<Long, Object> query) {
        if (toolContext.getContext().get(CALL_COUNT) instanceof AtomicInteger count
                && count.incrementAndGet() > MAX_CALLS) {
            return "조회 횟수를 초과했습니다. 지금까지 조회한 내용으로 답하세요.";
        }
        if (!(toolContext.getContext().get("organizationId") instanceof Long id)) {
            return "조직에 속한 사용자만 조회할 수 있습니다.";
        }
        return query.apply(id);
    }
}
