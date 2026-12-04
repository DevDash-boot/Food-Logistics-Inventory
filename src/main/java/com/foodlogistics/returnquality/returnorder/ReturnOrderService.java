package com.foodlogistics.returnquality.returnorder;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.outbound.outboundOrder.OutboundLine;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class ReturnOrderService {

    private final ReturnOrderRepository returnOrderRepository;
    private final OutboundOrderRepository outboundOrderRepository;

    @Transactional
    public ReturnOrder register(Long organizationId, ReturnOrderReq request) {
        OutboundOrder outboundOrder = outboundOrderRepository
                .findDetail(request.outboundOrderId(), organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        if (outboundOrder.getStatus() != OutboundStatus.SHIPPED) {
            throw new ApiException(ErrorCode.INVALID_STATE, "출고 완료된 건만 반품 접수할 수 있습니다");
        }

        Map<Long, Long> originalQuantities = new HashMap<>();
        for (OutboundLine line : outboundOrder.getLines()) {
            originalQuantities.merge(
                    line.getProductId(),
                    (long) line.getRequestedQuantity(),
                    Long::sum
            );
        }
        Map<Long, Long> requestedQuantities = new HashMap<>();
        for (ReturnOrderReq.ReturnLineReq line : request.lines()) {
            requestedQuantities.merge(
                    line.productId(),
                    line.quantity().longValue(),
                    Long::sum
            );
        }
        for (Map.Entry<Long, Long> entry : requestedQuantities.entrySet()) {
            Long productId = entry.getKey();
            Long originalQuantity = originalQuantities.get(productId);
            if (originalQuantity == null) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "원출고에 포함되지 않은 상품은 반품할 수 없습니다");
            }
            long alreadyReturned = returnOrderRepository.sumPreviouslyReturnedQuantity(
                    organizationId,
                    request.outboundOrderId(),
                    productId,
                    InspectionResult.REJECT
            );

            if (entry.getValue() > originalQuantity - alreadyReturned) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "반품 수량이 원출고의 남은 수량을 초과합니다");
            }
        }
        ReturnOrder returnOrder = ReturnOrder.create(
                organizationId,
                request.outboundOrderId(),
                request.reason()
        );

        for (ReturnOrderReq.ReturnLineReq line : request.lines()) {
            returnOrder.addLine(ReturnLine.create(line.productId(), line.quantity()));
        }
        return returnOrderRepository.save(returnOrder);
    }

    @Transactional
    public ReturnInspection inspection(Long organizationId, Long inspectorId, Long returnOrderId, ReturnInspectionReq request) {
        ReturnOrder returnOrder = returnOrderRepository
                .findDetail(returnOrderId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        ReturnInspection inspection = ReturnInspection.create(
                returnOrder,
                request.result(),
                inspectorId,
                LocalDateTime.now(),
                request.note()
        );

        try {
            returnOrder.addInspection(inspection);
        } catch (IllegalStateException e) {
            throw new ApiException(ErrorCode.INVALID_STATE, e.getMessage());
        }

        returnOrderRepository.save(returnOrder);
        return inspection;
    }

}
