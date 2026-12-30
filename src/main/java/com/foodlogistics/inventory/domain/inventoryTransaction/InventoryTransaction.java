package com.foodlogistics.inventory.domain.inventoryTransaction;

import com.foodlogistics.account.user.User;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Getter
@Entity
@Table(name = "inventory_transaction_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)

//재고가 언제, 누구에 의해, 어떤 이유로, 얼마나 변경되었는지 기록하는 엔티티.
public class InventoryTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "inventory_balance_id", nullable = false)
    private InventoryBalance inventoryBalance; // 변경대상 재고

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 30)
    private InventoryTransactionType type; // 거래유형

    @Column(name = "available_delta", nullable = false)
    private int availableDelta; // 가용 재고 증감량

    @Column(name = "allocated_delta", nullable = false)
    private int allocatedDelta; // 할당재고 증감량

    @Column(name = "quarantined_delta", nullable = false)
    private int quarantinedDelta; // 격리재고 증감량

    @Column(name = "reference_type", nullable = false, length = 50)
    private String referenceType; // 변경 원인이 된 업무 종류

    @Column(name = "reference_id", nullable = false)
    private Long referenceId; // 변경 원인이 된 업무 ID

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by", nullable = false)
    private User createdBy; // 처리 사용자

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt; // 처리 일시

    @Builder
    private InventoryTransaction(
            InventoryBalance inventoryBalance,
            InventoryTransactionType type,
            int availableDelta,
            int allocatedDelta,
            int quarantinedDelta,
            String referenceType,
            Long referenceId,
            User createdBy
    ) {
        this.inventoryBalance = inventoryBalance;
        this.type = type;
        this.availableDelta = availableDelta;
        this.allocatedDelta = allocatedDelta;
        this.quarantinedDelta = quarantinedDelta;
        this.referenceType = referenceType;
        this.referenceId = referenceId;
        this.createdBy = createdBy;
    }

    public static InventoryTransaction putaway(
            InventoryBalance inventoryBalance,
            int quantity,
            Long putawayLineId,
            User createdBy
    ) {
        if (quantity <= 0) {
            throw new ApiException(
                    ErrorCode.INVALID_REQUEST,
                    "적치 수량은 1 이상이어야 합니다."
            );
        }

        return InventoryTransaction.builder()
                .inventoryBalance(inventoryBalance)
                .type(InventoryTransactionType.PUTAWAY)
                .availableDelta(quantity)
                .allocatedDelta(0)
                .quarantinedDelta(0)
                .referenceType("PUTAWAY_LINE")
                .referenceId(putawayLineId)
                .createdBy(createdBy)
                .build();
    }

    // 할당 거래 이력
    public static InventoryTransaction allocation(InventoryBalance inventoryBalance, int quantity,
                                                  Long outboundOrderId, User createdBy) {
        return outbound(inventoryBalance, InventoryTransactionType.ALLOCATION,
                -quantity, quantity, outboundOrderId, createdBy, "할당 수량은 1 이상이어야 합니다.", quantity);
    }

    // 할당 해제 거래 이력
    public static InventoryTransaction release(InventoryBalance inventoryBalance, int quantity,
                                               Long outboundOrderId, User createdBy) {
        return outbound(inventoryBalance, InventoryTransactionType.RELEASE,
                quantity, -quantity, outboundOrderId, createdBy, "할당 해제 수량은 1 이상이어야 합니다.", quantity);
    }

    // 출고 확정 거래 이력, 할당 수량만 줄어든다.
    public static InventoryTransaction shipment(InventoryBalance inventoryBalance, int quantity,
                                                Long outboundOrderId, User createdBy) {
        return outbound(inventoryBalance, InventoryTransactionType.SHIPMENT,
                0, -quantity, outboundOrderId, createdBy, "출고 수량은 1 이상이어야 합니다.", quantity);
    }

    // 출고 요청 때문에 생기는 이력의 공통 생성
    private static InventoryTransaction outbound(InventoryBalance inventoryBalance, InventoryTransactionType type,
                                                 int availableDelta, int allocatedDelta, Long outboundOrderId,
                                                 User createdBy, String invalidMessage, int quantity) {
        if (quantity <= 0) {
            throw new ApiException(ErrorCode.INVALID_REQUEST, invalidMessage);
        }

        return InventoryTransaction.builder()
                .inventoryBalance(inventoryBalance)
                .type(type)
                .availableDelta(availableDelta)
                .allocatedDelta(allocatedDelta)
                .quarantinedDelta(0)
                .referenceType("OUTBOUND_ORDER")
                .referenceId(outboundOrderId)
                .createdBy(createdBy)
                .build();
    }

    // 실사 조정 승인에 따른 재고 거래 이력 생성
    public static InventoryTransaction adjustment(
            InventoryBalance inventoryBalance,
            int quantityDelta,
            Long adjustmentId,
            User createdBy
    ) {

        if (quantityDelta == 0 || adjustmentId == null) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        return InventoryTransaction.builder()
                .inventoryBalance(inventoryBalance)
                .type(InventoryTransactionType.ADJUSTMENT)
                .availableDelta(quantityDelta)
                .allocatedDelta(0)
                .quarantinedDelta(0)
                .referenceType("INVENTORY_ADJUSTMENT")
                .referenceId(adjustmentId)
                .createdBy(createdBy)
                .build();
    }

    // 반품 재입고 거래 이력 생성
    public static InventoryTransaction returnRestock(
            InventoryBalance balance,
            int quantity,
            Long returnOrderId,
            User createdBy
    ) {
        if (balance == null || quantity <= 0
                || returnOrderId == null || createdBy == null) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }
        return InventoryTransaction.builder()
                .inventoryBalance(balance)
                .type(InventoryTransactionType.RETURN)
                .availableDelta(quantity)
                .allocatedDelta(0)
                .quarantinedDelta(0)
                .referenceType("RETURN_ORDER")
                .referenceId(returnOrderId)
                .createdBy(createdBy)
                .build();
    }

    // 반품 격리 거래 이력 생성
    public static InventoryTransaction returnQuarantine(
            InventoryBalance balance,
            int quantity,
            Long returnOrderId,
            User createdBy
    ) {
        if (balance == null || quantity <= 0
                || returnOrderId == null || createdBy == null) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }
        return InventoryTransaction.builder()
                .inventoryBalance(balance)
                .type(InventoryTransactionType.QUARANTINE)
                .availableDelta(0)
                .allocatedDelta(0)
                .quarantinedDelta(quantity)
                .referenceType("RETURN_ORDER")
                .referenceId(returnOrderId)
                .createdBy(createdBy)
                .build();
    }

    // 반품 격리 재고를 폐기한 거래 이력
    public static InventoryTransaction returnQuarantineDisposal(
            InventoryBalance balance,
            int quantity,
            Long returnOrderId,
            User createdBy
    ) {
        if (balance == null || quantity <= 0
                || returnOrderId == null || createdBy == null) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        return InventoryTransaction.builder()
                .inventoryBalance(balance)
                .type(InventoryTransactionType.DISPOSAL)
                .availableDelta(0)
                .allocatedDelta(0)
                .quarantinedDelta(-quantity)
                .referenceType("RETURN_ORDER")
                .referenceId(returnOrderId)
                .createdBy(createdBy)
                .build();
    }

    // 만료 LOT를 폐기 대기 격리 재고로 이동한 거래 이력
    public static InventoryTransaction expiredLotQuarantine(
            InventoryBalance balance,
            int quantity,
            Long disposalRequestId,
            User createdBy
    ) {
        if (balance == null || quantity <= 0
                || disposalRequestId == null || createdBy == null) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        return InventoryTransaction.builder()
                .inventoryBalance(balance)
                .type(InventoryTransactionType.QUARANTINE)
                .availableDelta(-quantity)
                .allocatedDelta(0)
                .quarantinedDelta(quantity)
                .referenceType("INVENTORY_DISPOSAL_REQUEST")
                .referenceId(disposalRequestId)
                .createdBy(createdBy)
                .build();
    }

    // 승인된 만료 LOT를 실제 폐기한 거래 이력
    public static InventoryTransaction expiredLotDisposal(
            InventoryBalance balance,
            int quantity,
            Long disposalRequestId,
            User createdBy
    ) {
        if (balance == null || quantity <= 0
                || disposalRequestId == null || createdBy == null) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        return InventoryTransaction.builder()
                .inventoryBalance(balance)
                .type(InventoryTransactionType.DISPOSAL)
                .availableDelta(0)
                .allocatedDelta(0)
                .quarantinedDelta(-quantity)
                .referenceType("INVENTORY_DISPOSAL_REQUEST")
                .referenceId(disposalRequestId)
                .createdBy(createdBy)
                .build();
    }

    // 재고 이동에 따른 출발 위치 거래 이력 생성
    public static InventoryTransaction moveOut(
            InventoryBalance inventoryBalance,
            int quantity,
            Long movementId,
            User createdBy
    ) {
        if (quantity <= 0 || movementId == null) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        return InventoryTransaction.builder()
                .inventoryBalance(inventoryBalance)
                .type(InventoryTransactionType.MOVE_OUT)
                .availableDelta(-quantity)
                .allocatedDelta(0)
                .quarantinedDelta(0)
                .referenceType("INVENTORY_MOVEMENT")
                .referenceId(movementId)
                .createdBy(createdBy)
                .build();
    }

    // 재고 이동에 따른 도착 위치 거래 이력 생성
    public static InventoryTransaction moveIn(
            InventoryBalance inventoryBalance,
            int quantity,
            Long movementId,
            User createdBy
    ) {
        if (quantity <= 0 || movementId == null) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        return InventoryTransaction.builder()
                .inventoryBalance(inventoryBalance)
                .type(InventoryTransactionType.MOVE_IN)
                .availableDelta(quantity)
                .allocatedDelta(0)
                .quarantinedDelta(0)
                .referenceType("INVENTORY_MOVEMENT")
                .referenceId(movementId)
                .createdBy(createdBy)
                .build();
    }
}
