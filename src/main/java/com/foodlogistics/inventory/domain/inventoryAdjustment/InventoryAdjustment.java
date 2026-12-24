package com.foodlogistics.inventory.domain.inventoryAdjustment;

import com.foodlogistics.account.user.User;
import com.foodlogistics.inventory.domain.stocktake.StocktakeLine;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(
        name = "inventory_adjustment_tb",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_inventory_adjustment_request_id",
                columnNames = "request_id"
        )
)
//개별재고 조정 승인 기록
public class InventoryAdjustment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "stocktake_line_id", nullable = false)
    private StocktakeLine stocktakeLine; // 조정 대상 실사 상세

    @Column(name = "quantity_delta", nullable = false)
    private int quantityDelta; // 이번 승인에서 실제 조정한 수량

    @Enumerated(EnumType.STRING)
    @Column(name = "reason_type", nullable = false, length = 30)
    private AdjustmentReasonType reasonType; // 조정 사유 분류

    @Column(nullable = false, length = 255)
    private String reason; // 상세 조정 사유

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "approver_id", nullable = false)
    private User approver; // 조정 승인자

    @Column(name = "request_id", nullable = false, updatable = false, length = 36)
    private String requestId; // 동일 조정 요청 중복 처리 방지

    @Builder
    private InventoryAdjustment(
            StocktakeLine stocktakeLine,
            int quantityDelta,
            AdjustmentReasonType reasonType,
            String reason,
            User approver,
            String requestId
    ) {
        this.stocktakeLine = stocktakeLine;
        this.quantityDelta = quantityDelta;
        this.reasonType = reasonType;
        this.reason = reason.strip();
        this.approver = approver;
        this.requestId = requestId;
    }
}
