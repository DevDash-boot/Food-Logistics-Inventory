package com.foodlogistics.returnquality.returnorder;

import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.outbound.outboundOrder.OutboundLine;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class ReturnOrderService {

    private final ReturnOrderRepository returnOrderRepository;
    private final OutboundOrderRepository outboundOrderRepository;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public ReturnOrder register(Long organizationId, Long userId, ReturnOrderReq request) {
        OutboundOrder outboundOrder = outboundOrderRepository
                .findDetail(request.outboundOrderId(), organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        if (outboundOrder.getStatus() != OutboundStatus.SHIPPED) {
            throw new ApiException(
                    ErrorCode.INVALID_STATE,
                    "출고 완료된 건만 반품 접수할 수 있습니다."
            );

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
                throw new ApiException(
                        ErrorCode.VALIDATION_FAILED,
                        "원출고에 포함되지 않은 상품은 반품할 수 없습니다."
                );
            }

            long alreadyReturned =
                    returnOrderRepository.sumPreviouslyReturnedQuantity(
                            organizationId,
                            request.outboundOrderId(),
                            productId,
                            InspectionResult.REJECT
                    );

            if (entry.getValue() > originalQuantity - alreadyReturned) {
                throw new ApiException(
                        ErrorCode.VALIDATION_FAILED,
                        "반품 수량이 원출고의 남은 수량을 초과합니다."
                );
            }
        }

        ReturnOrder returnOrder =
                ReturnOrder.create(outboundOrder, request.reason());

        for (ReturnOrderReq.ReturnLineReq line : request.lines()) {
            returnOrder.addLine(
                    ReturnLine.create(line.productId(), line.quantity())
            );
        }

        ReturnOrder saved = returnOrderRepository.save(returnOrder);

        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "RETURN_REGISTERED",
                "ReturnOrder",
                saved.getId(),
                "반품 접수 상태: REQUESTED"
        ));

        return saved;

    }

    @Transactional
    public ReturnInspection inspection(
            Long organizationId,
            Long inspectorId,
            Long returnOrderId,
            ReturnInspectionReq request
    ) {
        ReturnOrder returnOrder = returnOrderRepository
                .findDetail(returnOrderId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        User inspector = userRepository.findById(inspectorId)
                .filter(user ->
                        user.getOrganization().getId().equals(organizationId))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        ReturnInspection inspection = ReturnInspection.create(
                returnOrder,
                request.result(),
                inspector,
                LocalDateTime.now(),
                request.note()
        );

        try {
            returnOrder.addInspection(inspection);
        } catch (IllegalStateException exception) {
            throw new ApiException(
                    ErrorCode.INVALID_STATE,
                    exception.getMessage()
            );
        }

        returnOrderRepository.save(returnOrder);

        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                inspectorId,
                "RETURN_INSPECTION_RECORDED",
                "ReturnOrder",
                returnOrder.getId(),
                "반품 검수 결과: " + inspection.getResult()
        ));

        return inspection;
    }

    @Transactional
    public PageResponse<ReturnOrderRes> search(
            Long organizationId,
            ReturnOrderStatus status,
            Long outboundOrderId,
            Pageable pageable
    ) {
        Page<ReturnOrder> returns = returnOrderRepository.search(
                organizationId,
                status,
                outboundOrderId,
                pageable
        );

        return PageResponse.from(returns.map(ReturnOrderRes::new));
    }

    @Transactional
    public ReturnOrderRes detail(Long organizationId, Long returnOrderId) {
        ReturnOrder returnOrder = returnOrderRepository
                .findDetail(returnOrderId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        return new ReturnOrderRes(returnOrder);
    }
}