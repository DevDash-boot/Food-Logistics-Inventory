package com.foodlogistics.outbound.lotRecall;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Entity
@Getter
@Table(name = "lot_recall_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LotRecall {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false)
    private Organization organization;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "lot_id", nullable = false)
    private InventoryLot inventoryLot;

    private String reason;

    private boolean active;

    @CreationTimestamp
    private LocalDateTime createdAt;

    // 리콜 등록
    public static LotRecall create(Organization organization, InventoryLot inventoryLot, String reason) {
        LotRecall recall = new LotRecall();
        recall.organization = organization;
        recall.inventoryLot = inventoryLot;
        recall.reason = reason;
        recall.active = true;
        return recall;
    }

    // 리콜 해제
    public void release() {
        if (!active) {
            throw new ApiException(ErrorCode.INVALID_STATE, "이미 해제된 리콜입니다.");
        }
        active = false;
    }
}
