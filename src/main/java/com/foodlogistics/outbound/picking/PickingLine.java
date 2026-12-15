package com.foodlogistics.outbound.picking;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.outbound.allocation.Allocation;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 피킹 상세 엔터티
@Entity
@Getter
@Table(name = "picking_line_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PickingLine {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "picking_task_id", nullable = false)
    private PickingTask pickingTask;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "allocation_id", nullable = false)
    private Allocation allocation;

    // 실제 피킹 수량. 피킹 완료 전에는 null
    private Integer quantity;

    // 부족 사유 (할당 수량보다 적게 피킹하면 필수)
    private String shortReason;

    PickingLine(PickingTask pickingTask, Allocation allocation) {
        this.pickingTask = pickingTask;
        this.allocation = allocation;
    }

    // 실제 피킹 수량 기록: 0 이상, 할당 수량 이하
    public void pick(int quantity, String shortReason) {
        if (quantity < 0 || quantity > allocation.getQuantity()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "피킹 수량은 0 이상, 할당 수량 이하여야 합니다.");
        }
        boolean shortPicked = quantity < allocation.getQuantity();
        if (shortPicked && (shortReason == null || shortReason.isBlank())) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "수량이 부족하면 사유가 필수입니다.");
        }
        this.quantity = quantity;
        this.shortReason = shortPicked ? shortReason : null;
    }

    // 재피킹 시 비우기
    public void reset() {
        this.quantity = null;
        this.shortReason = null;
    }
}
