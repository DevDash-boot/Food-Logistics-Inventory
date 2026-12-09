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

    // todo - inventoryBalanceId, inventoryLotId 엔터티 생성시 @ManyToOne로 변경한다.
    //        (#5 B가 InventoryLot·InventoryBalance를 만든 뒤 연관관계로 바꾼다. 그전까지는 ID 값만 보관)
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

    // 할당 해제
    void release() {
        if (this.allocationStatus != AllocationStatus.ALLOCATED) {
            throw new ApiException(ErrorCode.INVALID_STATE, "할당 상태가 ALLOCATED일 때만 해제할 수 있습니다.");
        }
        this.allocationStatus = AllocationStatus.RELEASED;
    }
}
