package com.foodlogistics.inventory.domain.inventoryMovement;

import com.foodlogistics.account.user.User;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "inventory_movement_tb")
// 보관 위치 간 재고 이동 작업 관리
public class InventoryMovement {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "inventory_lot_id", nullable = false, updatable = false)
    private InventoryLot inventoryLot; // 이동 대상 LOT

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "from_location_id", nullable = false, updatable = false)
    private StorageLocation fromLocation; // 출발 위치

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "to_location_id", nullable = false, updatable = false)
    private StorageLocation toLocation; // 도착 위치

    @Column(nullable = false, updatable = false)
    private int quantity; // 이동 요청 수량

    @Column(nullable = false, updatable = false, length = 255)
    private String reason; // 이동 사유

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private InventoryMovementStatus status; // 이동 진행 상태

    @Enumerated(EnumType.STRING)
    @Column(name = "cancel_reason", length = 30)
    private MovementCancelReason cancelReason; // 이동 취소 사유

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "requested_by", nullable = false, updatable = false)
    private User requestedBy; // 이동 요청자

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "started_by")
    private User startedBy; // 이동 시작자

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "completed_by")
    private User completedBy; // 이동 완료자

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cancelled_by")
    private User cancelledBy; // 이동 취소자

    @Column(name = "requested_at", nullable = false, updatable = false)
    private LocalDateTime requestedAt; // 이동 요청 일시

    @Column(name = "started_at")
    private LocalDateTime startedAt; // 이동 시작 일시

    @Column(name = "completed_at")
    private LocalDateTime completedAt; // 이동 완료 일시

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt; // 이동 취소 일시

    @Builder
    private InventoryMovement(
            InventoryLot inventoryLot,
            StorageLocation fromLocation,
            StorageLocation toLocation,
            int quantity,
            String reason,
            User requestedBy
    ) {
        this.inventoryLot = inventoryLot;
        this.fromLocation = fromLocation;
        this.toLocation = toLocation;
        this.quantity = quantity;
        this.reason = reason.strip();
        this.requestedBy = requestedBy;
        this.status = InventoryMovementStatus.REQUESTED;
        this.requestedAt = LocalDateTime.now()
                .truncatedTo(ChronoUnit.MICROS);
    }

//    이동시작
    public void start(User startedBy) {

//        이동 요청 상태에서만 시작 가능
        if (this.status != InventoryMovementStatus.REQUESTED) {
            throw new ApiException(ErrorCode.INVALID_STATE);
        }

        this.status = InventoryMovementStatus.IN_PROGRESS;
        this.startedBy = startedBy;
        this.startedAt = LocalDateTime.now()
                .truncatedTo(ChronoUnit.MICROS);
    }

    // 이동 완료
    public void complete(User completedBy) {

        // 이동 진행 중인 경우에만 완료 가능
        if (this.status != InventoryMovementStatus.IN_PROGRESS) {
            throw new ApiException(ErrorCode.INVALID_STATE);
        }

        this.status = InventoryMovementStatus.COMPLETED;
        this.completedBy = completedBy;
        this.completedAt = LocalDateTime.now()
                .truncatedTo(ChronoUnit.MICROS);
    }

    // 사용자에 의한 이동 취소
    public void cancel(User cancelledBy) {

        // 이동 요청 또는 진행 중인 경우에만 취소 가능
        if (this.status != InventoryMovementStatus.REQUESTED
                && this.status != InventoryMovementStatus.IN_PROGRESS) {
            throw new ApiException(ErrorCode.INVALID_STATE);
        }

        this.status = InventoryMovementStatus.CANCELLED;
        this.cancelReason = MovementCancelReason.MANUAL_CANCEL;
        this.cancelledBy = cancelledBy;
        this.cancelledAt = LocalDateTime.now()
                .truncatedTo(ChronoUnit.MICROS);
    }

    // 재고 또는 보관 용량 부족에 따른 자동 취소
    public void autoCancel(MovementCancelReason cancelReason) {

        if (this.status != InventoryMovementStatus.IN_PROGRESS) {
            throw new ApiException(ErrorCode.INVALID_STATE);
        }

        // 자동 취소 사유만 허용
        if (cancelReason != MovementCancelReason.INSUFFICIENT_STOCK
                && cancelReason != MovementCancelReason.INSUFFICIENT_CAPACITY) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        this.status = InventoryMovementStatus.CANCELLED;
        this.cancelReason = cancelReason;
        this.cancelledAt = LocalDateTime.now()
                .truncatedTo(ChronoUnit.MICROS);
    }
}
