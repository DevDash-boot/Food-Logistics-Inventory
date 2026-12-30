package com.foodlogistics.returnquality.returnorder;

import java.util.List;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryChangeService;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLotRepository;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransactionRepository;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransactionType;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import com.foodlogistics.returnquality.disposal.DisposalRecord;
import com.foodlogistics.returnquality.disposal.DisposalRecordRepository;
import com.foodlogistics.returnquality.disposal.ReturnDisposalReq;
import com.foodlogistics.returnquality.qualityHold.QualityHold;
import com.foodlogistics.returnquality.qualityHold.QualityHoldRepository;
import com.foodlogistics.subscription.billing.SubscriptionAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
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
    private final InventoryChangeService inventoryChangeService;
    private final InventoryLotRepository inventoryLotRepository;
    private final InventoryTransactionRepository inventoryTransactionRepository;
    private final DisposalRecordRepository disposalRecordRepository;
    private final QualityHoldRepository qualityHoldRepository;
    private final ReturnProcessingRequestRepository returnProcessingRequestRepository;
    private final SubscriptionAccessService subscriptionAccessService;
    private final Clock clock;

    private void ensureRequestKeyAvailable(Long returnOrderId, String requestKey) {
        if (requestKey == null || requestKey.isBlank() || requestKey.length() > 100) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Idempotency-Key는 1자 이상 100자 이하여야 합니다");
        }
        if (returnProcessingRequestRepository
                .existsByReturnOrder_IdAndRequestKey(returnOrderId, requestKey)) {
            throw new ApiException(ErrorCode.DUPLICATE_REQUEST, "이미 처리된 반품 요청입니다");
        }
    }

    private User findProcessingUser(Long organizationId, Long userId) {
        return userRepository.findById(userId)
                .filter(user -> user.getOrganization() != null
                        && organizationId.equals(user.getOrganization().getId()))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
    }

    private void saveProcessingRequest(
            ReturnOrder returnOrder,
            String requestKey,
            ReturnProcessingType processingType,
            User user
    ) {
        returnProcessingRequestRepository.save(
                ReturnProcessingRequest.create(
                        returnOrder,
                        requestKey,
                        processingType,
                        user
                )
        );
    }

    // 같은 원출고의 LOT별 반품 처리를 순서대로 진행한다.
    private void lockOriginalShipment(Long organizationId, ReturnOrder returnOrder) {
        outboundOrderRepository.findForUpdate(
                returnOrder.getOutboundOrder().getId(),
                organizationId
        ).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
    }

    // 출고하지 않은 LOT와 LOT별 누적 처리 수량 초과를 차단한다.
    private void validateShippedLot(
            Long organizationId,
            ReturnOrder returnOrder,
            Long lotId,
            int quantity
    ) {
        Long outboundId = returnOrder.getOutboundOrder().getId();

        long shipped = inventoryTransactionRepository.sumShippedQuantityByLot(
                organizationId, outboundId, lotId, InventoryTransactionType.SHIPMENT
        );

        long processed = inventoryTransactionRepository.sumProcessedReturnQuantityByLot(
                organizationId,
                outboundId,
                lotId,
                java.util.List.of(
                        InventoryTransactionType.RETURN,
                        InventoryTransactionType.QUARANTINE
                )
        );

        if (quantity <= 0 || quantity > shipped - processed) {
            throw new ApiException(
                    ErrorCode.VALIDATION_FAILED,
                    "원출고에 없는 LOT이거나 해당 LOT의 남은 출고 수량을 초과합니다."
            );
        }
    }

    @Transactional
    public ReturnOrder register(Long organizationId, Long userId, ReturnOrderReq request) {
        // 구독 상태를 잠그고 반품 접수와 사용 기록을 함께 처리한다.
        subscriptionAccessService.beginBusinessMutation(organizationId);

        // 같은 원출고에 대한 동시 반품 접수를 직렬화한다.
        OutboundOrder outboundOrder = outboundOrderRepository
                .findForUpdate(request.outboundOrderId(), organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        if (outboundOrder.getStatus() != OutboundStatus.SHIPPED) {
            throw new ApiException(
                    ErrorCode.INVALID_STATE,
                    "출고 완료된 건만 반품 접수할 수 있습니다."
            );

        }

        // 실제 SHIPMENT 거래 이력을 기준으로 상품별 반품 한도를 계산한다.
        Map<Long, Long> originalQuantities = new HashMap<>();

        for (var shipped : inventoryTransactionRepository.findShippedQuantitiesByProduct(
                organizationId,
                outboundOrder.getId(),
                InventoryTransactionType.SHIPMENT
        )) {
            originalQuantities.put(
                    shipped.getProductId(),
                    shipped.getShippedQuantity()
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
        subscriptionAccessService.beginBusinessMutation(organizationId);

        // 같은 반품의 동시 검수 판정을 방지한다.
        ReturnOrder returnOrder = returnOrderRepository
                .findDetailForUpdate(returnOrderId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        User inspector = userRepository.findById(inspectorId)
                .filter(user ->
                        user.getOrganization().getId().equals(organizationId))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        ReturnInspection inspection = ReturnInspection.create(
                returnOrder,
                request.result(),
                inspector,
                LocalDateTime.now(clock),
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
    public ReturnOrderRes restock(
            Long organizationId,
            Long userId,
            Long returnOrderId,
            String requestKey,
            ReturnRestockReq request
    ) {
        subscriptionAccessService.beginBusinessMutation(organizationId);

        ReturnOrder returnOrder = returnOrderRepository
                .findDetailForUpdate(returnOrderId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        lockOriginalShipment(organizationId, returnOrder);
        ensureRequestKeyAvailable(returnOrderId, requestKey);
        User approver = findProcessingUser(organizationId, userId);
        InventoryLot lot = inventoryLotRepository
                .findByIdAndProductOrganizationId(request.inventoryLotId(), organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        Long productId = lot.getProduct().getId();
        int quantity = request.quantity();
        validateShippedLot(organizationId, returnOrder, lot.getId(), quantity);
        returnOrder.validateRestock(productId, quantity);
        long alreadyRestockedForProduct = inventoryTransactionRepository.sumReturnRestockedQuantityByProduct(
                returnOrderId,
                productId,
                InventoryTransactionType.RETURN
        );
        long productReturnQuantity = returnOrder.getLines().stream()
                .filter(line -> line.getProductId().equals(productId))
                .mapToLong(ReturnLine::getQuantity)
                .sum();
        if (alreadyRestockedForProduct + quantity > productReturnQuantity) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "이미 재입고한 수량을 포함하면 반품 상품 수량을 초과합니다");
        }
        long alreadyRestocked = inventoryTransactionRepository
                .sumReturnRestockedQuantity(returnOrderId, InventoryTransactionType.RETURN);
        long totalReturnQuantity = returnOrder.getLines().stream()
                .mapToLong(ReturnLine::getQuantity)
                .sum();
        if (alreadyRestocked + quantity > totalReturnQuantity) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "이미 재입고한 수량을 포함하면 전체 반품 수량을 초과합니다");
        }
        inventoryChangeService.returnRestock(
                organizationId,
                request.inventoryLotId(),
                request.storageLocationId(),
                quantity,
                returnOrderId,
                userId
        );
        if (alreadyRestocked + quantity == totalReturnQuantity) {
            returnOrder.completeRestock();
        }
        saveProcessingRequest(
                returnOrder,
                requestKey,
                ReturnProcessingType.RESTOCK,
                approver
        );
        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "RETURN_RESTOCKED",
                "ReturnOrder",
                returnOrderId,
                "반품 상품 재입고 수량: " + quantity
        ));
        return new ReturnOrderRes(returnOrder);
    }

    @Transactional
    public ReturnOrderRes dispose(
            Long organizationId,
            Long userId,
            Long returnOrderId,
            String requestKey,
            ReturnDisposalReq request
    ) {
        subscriptionAccessService.beginBusinessMutation(organizationId);

        ReturnOrder returnOrder = returnOrderRepository
                .findDetailForUpdate(returnOrderId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        ensureRequestKeyAvailable(returnOrderId, requestKey);
        User approver = userRepository.findById(userId)
                .filter(user -> user.getOrganization() != null &&
                        organizationId.equals(user.getOrganization().getId()))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        long alreadyDisposedQuantity = disposalRecordRepository.sumQuantityByReturnOrderId(returnOrderId);
        returnOrder.validateDisposal(request.quantity(), alreadyDisposedQuantity);
        DisposalRecord record = DisposalRecord.create(
                returnOrder,
                request.quantity(),
                request.reason(),
                approver,
                LocalDateTime.now(clock)
        );
        disposalRecordRepository.save(record);
        long disposedQuantity = alreadyDisposedQuantity + request.quantity();
        long totalReturnQuantity = returnOrder.getLines().stream()
                .mapToLong(ReturnLine::getQuantity)
                .sum();
        if (disposedQuantity == totalReturnQuantity) {
            returnOrder.completeDisposal(disposedQuantity);
        }
        saveProcessingRequest(
                returnOrder,
                requestKey,
                ReturnProcessingType.DISPOSE,
                approver
        );
        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "RETURN_DISPOSED",
                "ReturnOrder",
                returnOrderId,
                "반품 폐기 수량: " + request.quantity()
        ));
        return new ReturnOrderRes(returnOrder);
    }

    @Transactional
    public ReturnOrderRes quarantine(
            Long organizationId,
            Long userId,
            Long returnOrderId,
            String requestKey,
            ReturnQuarantineReq request
    ) {
        subscriptionAccessService.beginBusinessMutation(organizationId);

        ReturnOrder returnOrder = returnOrderRepository
                .findDetailForUpdate(returnOrderId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        lockOriginalShipment(organizationId, returnOrder);
        ensureRequestKeyAvailable(returnOrderId, requestKey);
        InventoryLot lot = inventoryLotRepository
                .findByIdAndProductOrganizationId(request.inventoryLotId(), organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        User processor = userRepository.findById(userId)
                .filter(user -> user.getOrganization() != null &&
                        organizationId.equals(user.getOrganization().getId()))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        Long productId = lot.getProduct().getId();
        int quantity = request.quantity();
        validateShippedLot(organizationId, returnOrder, lot.getId(), quantity);
        long alreadyQuarantined = qualityHoldRepository.sumReturnQuarantinedQuantity(returnOrderId);
        returnOrder.validateQuarantine(quantity, alreadyQuarantined);
        long alreadyQuarantinedForProduct = qualityHoldRepository.sumReturnQuarantinedQuantityByProduct(
                returnOrderId, productId
        );
        long productReturnQuantity = returnOrder.getLines().stream()
                .filter(line -> line.getProductId().equals(productId))
                .mapToLong(ReturnLine::getQuantity)
                .sum();
        if (alreadyQuarantinedForProduct + quantity > productReturnQuantity) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "이미 격리한 수량을 포함하면 해당 상품의 반품 수량을 초과합니다");
        }
        inventoryChangeService.returnQuarantine(
                organizationId,
                request.inventoryLotId(),
                request.storageLocationId(),
                quantity,
                returnOrderId,
                userId
        );
        qualityHoldRepository.save(
                QualityHold.fromReturn(
                        returnOrder,
                        lot,
                        quantity,
                        request.reason(),
                        processor
                )
        );
        long quarantinedQuantity = alreadyQuarantined + quantity;
        long totalReturnQuantity = returnOrder.getLines().stream()
                .mapToLong(ReturnLine::getQuantity)
                .sum();
        if (quarantinedQuantity == totalReturnQuantity) {
            returnOrder.completeQuarantine(quarantinedQuantity);
        }
        saveProcessingRequest(
                returnOrder,
                requestKey,
                ReturnProcessingType.QUARANTINE,
                processor
        );
        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "RETURN_QUARANTINED",
                "ReturnOrder",
                returnOrderId,
                "반품 격리 수량: " + quantity
        ));
        return new ReturnOrderRes(returnOrder);
    }

    // 격리한 반품 재고의 폐기
    @Transactional
    public ReturnOrderRes disposeQuarantine(
            Long organizationId,
            Long userId,
            Long returnOrderId,
            String requestKey,
            ReturnQuarantineReq request
    ) {
        subscriptionAccessService.beginBusinessMutation(organizationId);

        ReturnOrder returnOrder = returnOrderRepository
                .findDetailForUpdate(returnOrderId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        ensureRequestKeyAvailable(returnOrderId, requestKey);
        User approver = findProcessingUser(organizationId, userId);

        List<QualityHold> holds = qualityHoldRepository
                .findHeldForUpdate(returnOrderId, request.inventoryLotId());
        int quantity = request.quantity();
        if (holds.stream().mapToLong(QualityHold::getRemainingQuantity).sum() < quantity) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "남은 격리 수량보다 많이 폐기할 수 없습니다");
        }

        inventoryChangeService.disposeReturnQuarantine(
                organizationId,
                request.inventoryLotId(),
                request.storageLocationId(),
                quantity,
                returnOrderId,
                userId
        );

        int left = quantity;
        for (QualityHold hold : holds) {
            int used = Math.min(left, hold.getRemainingQuantity());
            if (used == 0) break;
            hold.dispose(used);
            left -= used;
        }

        saveProcessingRequest(returnOrder, requestKey, ReturnProcessingType.DISPOSE_QUARANTINE, approver);
        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "RETURN_QUARANTINE_DISPOSED",
                "ReturnOrder",
                returnOrderId,
                "반품 격리분 폐기 수량: " + quantity + ", 사유: " + request.reason()
        ));
        return new ReturnOrderRes(returnOrder);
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