package com.foodlogistics.inbound.putaway;

import com.foodlogistics.account.user.User;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inbound.inbound_order.InboundOrder;
import com.foodlogistics.inbound.inbound_order.InboundStatus;
import com.foodlogistics.inbound.inbound_order.ReceivingInspection;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

// 동일 입고주문 , 동일 LOT의 적치 작업 중복 방지.
@Getter
@Entity
@Table(name = "putaway_task_tb" ,
        uniqueConstraints = @UniqueConstraint(columnNames = {"inbound_order_id" , "inventory_lot_id"}))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PutawayTask {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JoinColumn(nullable = false)
    @ManyToOne(fetch = FetchType.LAZY , optional = false)
    private InboundOrder inboundOrder;

    @JoinColumn(name = "inventory_lot_id" , nullable = false)
    @ManyToOne(fetch = FetchType.LAZY , optional = false)
    private InventoryLot lot;

    @ManyToOne(fetch = FetchType.LAZY)
    private User assignee; // 적치 작업자. 적치 진행 전에 자동으로 적치작업 생성함.

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private PutawayStatus status;

    @Column(nullable = false , updatable = false)
    private int plannedQuantity; // 최초 적치 예정 수량. 검수 합격 수량과 동일.

    @Column(nullable = false)
    private int remainingQuantity; // 적치해야할 잔여 수량.

    @Column(length = 1000)
    private String holdReason; // 보류 사유.

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "held_by")
    private User heldStaff; // 보류 처리자.

    @CreationTimestamp
    private LocalDateTime createdAt;

    private LocalDateTime startedAt; // 적치 시작시간.
    private LocalDateTime completedAt; // 적치 완료시간.
    private LocalDateTime heldAt; // 적치 보류 시간.


    private PutawayTask(InboundOrder order , InventoryLot lot , int plannedQuantity) {
        if(order.getStatus() != InboundStatus.PUTAWAY_PENDING) {
            throw new ApiException(ErrorCode.INVALID_STATE , "적치 대기중인 상품만 처리 가능합니다");
        }
        if(lot == null) {
            throw new ApiException(ErrorCode.INVALID_STATE , "LOT가 생성된 상품만 적치가능합니다");
        }
        if(plannedQuantity <= 0) {
            throw new ApiException(ErrorCode.INVALID_STATE , "적치할 수량은 1이상이어야 합니다");
        }
        this.inboundOrder = order;
        this.lot = lot;
        this.plannedQuantity = plannedQuantity;
        this.remainingQuantity = plannedQuantity;
        this.status = PutawayStatus.PENDING;
    }

    public static PutawayTask fromInbound(ReceivingInspection inspection){
        return new PutawayTask(inspection.getInboundLine().getInboundOrder() ,
                inspection.getInventoryLot() , inspection.getPassQuantity());
    }

    /// 적치 작업 시작 , 보류 작업 재개.
    public void startPutaway(User assignee , LocalDateTime now) {
        if(this.status != PutawayStatus.PENDING && this.status != PutawayStatus.ON_HOLD) {
            throw new ApiException(ErrorCode.INVALID_STATE , "적치 대기 및 보류중인 작업만 적치 진행가능합니다.");
        }

        if(this.status == PutawayStatus.PENDING) this.startedAt = now;
        this.status = PutawayStatus.IN_PROGRESS;
        this.assignee = assignee;
    }

    /// 적치 완료 + 적치 실행.
    public void completePutaway(int quantity , int remainingQuantity , LocalDateTime now) {
        if(this.status != PutawayStatus.IN_PROGRESS) {
            throw new ApiException(ErrorCode.INVALID_STATE , "적치 진행중인 작업이 아닙니다");
        }
        if(this.remainingQuantity != remainingQuantity) {
            throw new ApiException( ErrorCode.INVALID_REQUEST , "남은 잔여 수량이 일치하지 않습니다");
        }
        if(quantity <= 0 || quantity > this.remainingQuantity) {
            throw new ApiException(ErrorCode.INVALID_REQUEST , "올바른 적치 수량을 입력해주세요");
        }
        this.remainingQuantity -= quantity;
        if(this.remainingQuantity == 0) {
            this.status = PutawayStatus.COMPLETED;
            this.completedAt = now;
        }
    }

    /// 적치 진행중인 작업 보류.
    public void holdPutaway(User heldStaff , String holdReason , LocalDateTime now) {
        if(this.status != PutawayStatus.IN_PROGRESS) {
            throw new ApiException(ErrorCode.INVALID_STATE , "적치 진행중인 작업만 보류가능합니다");
        }
        if(heldStaff == null) {
            throw new ApiException(ErrorCode.INVALID_REQUEST , "보류를 진행할 작업자가 없습니다");
        }
        if(holdReason == null || holdReason.isBlank()) {
            throw new ApiException(ErrorCode.INVALID_REQUEST , "보류시킨 사유를 입력해주세요");
        }

        this.heldStaff = heldStaff;
        this.holdReason = holdReason;
        this.heldAt = now;
        this.status = PutawayStatus.ON_HOLD;
    }
}
