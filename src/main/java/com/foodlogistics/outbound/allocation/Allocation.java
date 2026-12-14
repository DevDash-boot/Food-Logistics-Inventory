package com.foodlogistics.outbound.allocation;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.outbound.outboundOrder.OutboundLine;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Entity
@Getter
@Table(name = "allocation_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Allocation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "outbound_order_id", nullable = false)
    private OutboundOrder outboundOrder;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "outbound_line_id", nullable = false)
    private OutboundLine outboundLine;

    // TODO 머지 후 inventoryBalanceId, inventoryLotId를 @ManyToOne으로 바꾼다. 그전까지는 ID 값만 보관한다.
    private Long inventoryBalanceId;
    private Long inventoryLotId;

    @Column(nullable = false)
    private int quantity;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private AllocationStatus allocationStatus;

    @CreationTimestamp
    private LocalDateTime createdAt;

    private Allocation(OutboundOrder outboundOrder, OutboundLine outboundLine, Long inventoryBalanceId,
                       Long inventoryLotId, int quantity) {
        this.outboundOrder = outboundOrder;
        this.outboundLine = outboundLine;
        this.inventoryBalanceId = inventoryBalanceId;
        this.inventoryLotId = inventoryLotId;
        this.quantity = quantity;
        this.allocationStatus = AllocationStatus.ALLOCATED;
    }

    // 상태는 생성자에서 ALLOCATED로 고정
    public static Allocation create(OutboundOrder outboundOrder, OutboundLine outboundLine, Long inventoryBalanceId,
                                    Long inventoryLotId, int quantity) {
        return new Allocation(outboundOrder, outboundLine, inventoryBalanceId, inventoryLotId, quantity);
    }

    // 피킹 완료: ALLOCATED → PICKED
    public void markPicked() {
        if (this.allocationStatus != AllocationStatus.ALLOCATED) {
            throw new ApiException(ErrorCode.INVALID_STATE, "할당 상태가 ALLOCATED일 때만 피킹할 수 있습니다.");
        }
        this.allocationStatus = AllocationStatus.PICKED;
    }

    // 검수 불합격(재피킹): PICKED → ALLOCATED
    public void unpick(){
        if (this.allocationStatus != AllocationStatus.PICKED) {
            throw new ApiException(ErrorCode.INVALID_STATE, "피킹 완료 상태만 되돌릴 수 있습니다.");
        }
        this.allocationStatus = AllocationStatus.ALLOCATED;
    }

    // 출고 확정: PICKED → SHIPPED
    public void markShipped(){
        if (this.allocationStatus != AllocationStatus.PICKED) {
            throw new ApiException(ErrorCode.INVALID_STATE, "피킹 완료 상태의 할당만 출고 확정할 수 있습니다.");
        }
        this.allocationStatus = AllocationStatus.SHIPPED;
    }

    // 할당 해제: PICKED는 검수 중 LOT가 출고 기준에 미달한 경우에만 서비스가 넘긴다
    void release() {
        if (this.allocationStatus != AllocationStatus.ALLOCATED && this.allocationStatus != AllocationStatus.PICKED) {
            throw new ApiException(ErrorCode.INVALID_STATE, "할당했거나 피킹을 마친 상태만 해제할 수 있습니다.");
        }
        this.allocationStatus = AllocationStatus.RELEASED;
    }
}
