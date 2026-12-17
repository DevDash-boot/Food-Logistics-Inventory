package com.foodlogistics.assistant;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "wms.assistant.enabled", havingValue = "true")
public class AssistantOutboundTools {

    private final OutboundOrderService outboundOrderService;

    // AI가 부르는 조회 도구: 로그인한 조직의 출고 요청만 읽어 온다
    @Tool(description = "출고 요청 번호로 저장된 출고 요청의 상태, 요청일, 출고처, 상품별 수량을 조회한다")
    public Object getOutboundOrder(@ToolParam(description = "출고 요청 번호") Long orderId,
                                   ToolContext toolContext) {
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
