package com.foodlogistics.returnquality.qualityHold;

import com.foodlogistics.account.user.User;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inbound.inbound_order.InboundOrder;
import com.foodlogistics.inbound.inbound_order.ReceivingInspection;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.returnquality.returnorder.ReturnOrder;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Entity
@Getter
@Table(name = "quality_hold_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
// 해당 엔티티는 검수 불합격으로 격리(inboundOrder) 또는 고객의 반품으로 격리(returnOrder) 공통으로 사용하므로 둘다 null 허용.
public class QualityHold {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JoinColumn(name = "inbound_order_id")
    @ManyToOne(fetch = FetchType.LAZY)
    private InboundOrder inboundOrder;

    @JoinColumn(name = "return_order_id")
    @ManyToOne(fetch = FetchType.LAZY )
    private ReturnOrder returnOrder;

    @ManyToOne(fetch = FetchType.LAZY , optional = false)
    @JoinColumn(name = "inventory_lot_id" , nullable = false)
    private InventoryLot inventoryLot;

    @Column(nullable = false)
    private int quantity; // 최초 격리 수량.

    @Column(nullable = false)
    private int remainingQuantity; // 현재 남아있는 격리 수량.

    @Column(length = 1000 , nullable = false)
    private String reason; // 격리 사유.

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private QualityHoldSourceType sourceType; // 격리 출처 (검수 불합격 | 고객반품)

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private QualityHoldStatus status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "processor")
    private User processor; // 격리 기록한 직원. 불합격시 처음 격리는 자동이므로 직원 null 허용.

    @CreationTimestamp
    @Column(nullable = false)
    private LocalDateTime createdAt;

    // 불합격 | 반품  공통 사용이므로 구분을 위해 정적 팩토리 메서드 사용.
    private QualityHold(InboundOrder inboundOrder , ReturnOrder returnOrder , InventoryLot lot , int quantity , String reason ,
                        User inspector){
        if(inboundOrder == null && returnOrder == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED , "격리 사유가 정해져있지 않습니다");
        }
        if(inboundOrder != null && returnOrder != null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED , "반송 , 반품 사유 중 하나만 선택해주세요");
        }
        if(quantity <= 0) throw new ApiException(ErrorCode.VALIDATION_FAILED , "격리 수량은 1이상이어야 합니다");

        this.sourceType = inboundOrder != null ? QualityHoldSourceType.INBOUND : QualityHoldSourceType.RETURN;
        this.inboundOrder = inboundOrder;
        this.returnOrder = returnOrder;
        this.inventoryLot = lot;
        this.quantity = quantity;
        this.reason = reason;
        this.remainingQuantity = quantity;
        this.processor = inspector;
        this.status = QualityHoldStatus.HELD;
    }

    // 불합격으로 인한 격리.
    public static QualityHold fromInbound(ReceivingInspection inspection) {
        return new QualityHold(inspection.getInboundLine().getInboundOrder() , null , inspection.getInventoryLot() ,
        inspection.getFailQuantity() , inspection.getReason() , inspection.getInspector());
    }

    // 반품 상품을 격리 기록으로 생성
    public static QualityHold fromReturn(
            ReturnOrder returnOrder,
            InventoryLot lot,
            int quantity,
            String reason,
            User processor
    ) {
        return new QualityHold(
                null,
                returnOrder,
                lot,
                quantity,
                reason,
                processor
        );
    }

    // 격리분 폐기
    public void dispose(int quantity) {
        if (this.status != QualityHoldStatus.HELD || quantity <= 0 || quantity > this.remainingQuantity) {
            throw new ApiException(ErrorCode.INVALID_STATE, "폐기할 수 없는 격리 기록입니다");
        }
        this.remainingQuantity -= quantity;
        if (remainingQuantity == 0) this.status = QualityHoldStatus.DISPOSED;
    }

    public void returnToSupplier(int quantity) {
        if(this.sourceType != QualityHoldSourceType.INBOUND) {
            throw new ApiException(ErrorCode.INVALID_STATE , "불합격 상품만 반송 가능합니다");
        }
        if(this.status != QualityHoldStatus.HELD) {
            throw new ApiException(ErrorCode.INVALID_STATE , "격리 중인 상품만 반송 가능합니다");
        }
        if(quantity <= 0 || quantity > this.remainingQuantity) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED , "반송 수량이 올바르지 않습니다");
        }
        this.remainingQuantity -= quantity;
        if(remainingQuantity == 0) this.status = QualityHoldStatus.RETURNED_TO_SUPPLIER;
    }
}
