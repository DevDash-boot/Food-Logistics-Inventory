package com.foodlogistics.outbound.allocation;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.outbound.outboundOrder.OutboundLine;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;
import java.util.Comparator;

@Entity
@Getter
@Table(name = "allocation_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Allocation {

    // 재고 잠금 순서, 할당·해제·확정 공통
    public static final Comparator<Allocation> STOCK_LOCK_ORDER = Comparator
            .comparing((Allocation allocation) -> allocation.getOutboundLine().getProductId())
            .thenComparing(Allocation::getInventoryBalanceId);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "outbound_order_id", nullable = false)
    private OutboundOrder outboundOrder;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "outbound_line_id", nullable = false)
    private OutboundLine outboundLine;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "inventory_balance_id", nullable = false)
    private InventoryBalance inventoryBalance;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "inventory_lot_id", nullable = false)
    private InventoryLot inventoryLot;

    @Column(nullable = false)
    private int quantity;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private AllocationStatus allocationStatus;

    @CreationTimestamp
    private LocalDateTime createdAt;

    // 할당 생성자
    private Allocation(OutboundOrder outboundOrder, OutboundLine outboundLine, InventoryBalance inventoryBalance,
                       InventoryLot inventoryLot, int quantity) {
        this.outboundOrder = outboundOrder;
        this.outboundLine = outboundLine;
        this.inventoryBalance = inventoryBalance;
        this.inventoryLot = inventoryLot;
        this.quantity = quantity;
        this.allocationStatus = AllocationStatus.ALLOCATED;
    }

    // 상태는 생성자에서 ALLOCATED로 고정
    public static Allocation create(OutboundOrder outboundOrder, OutboundLine outboundLine, InventoryBalance inventoryBalance,
                                    InventoryLot inventoryLot, int quantity) {
        return new Allocation(outboundOrder, outboundLine, inventoryBalance, inventoryLot, quantity);
    }

    // 프록시여도 id는 조회 없이 읽는다.
    public Long getInventoryBalanceId() {
        return inventoryBalance.getId();
    }

    // 프록시여도 LOT id는 조회 없이 읽는다.
    public Long getInventoryLotId() {
        return inventoryLot.getId();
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
