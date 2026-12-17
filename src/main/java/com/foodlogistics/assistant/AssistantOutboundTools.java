package com.foodlogistics.assistant;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicInteger;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "wms.assistant.enabled", havingValue = "true")
public class AssistantOutboundTools {

    // 요청 한 번에서 도구를 부른 횟수를 세는 이름과 한도
    static final String CALL_COUNT = "toolCallCount";
    static final int MAX_CALLS = 3;

    private final OutboundOrderService outboundOrderService;

    // AI가 부르는 조회 도구: 로그인한 조직의 출고 요청만 읽어 온다
    @Tool(description = "출고 요청 번호로 저장된 출고 요청의 상태, 요청일, 출고처, 상품별 수량을 조회한다")
    public Object getOutboundOrder(@ToolParam(description = "출고 요청 번호") Long orderId,
                                   ToolContext toolContext) {
        if (toolContext.getContext().get(CALL_COUNT) instanceof AtomicInteger count
                && count.incrementAndGet() > MAX_CALLS) {
            return "조회 횟수를 초과했습니다. 지금까지 조회한 내용으로 답하세요.";
        }
        Object organizationId = toolContext.getContext().get("organizationId");
        if (!(organizationId instanceof Long id)) {
            return "조직에 속한 사용자만 조회할 수 있습니다.";
        }
        try {
            return outboundOrderService.detail(id, orderId);
        } catch (ApiException e) {
            return "출고 요청을 찾을 수 없습니다.";
        }
    }
}
