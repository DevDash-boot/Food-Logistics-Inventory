package com.foodlogistics.inventory.domain.stocktake;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(
        name = "stocktake_line_tb",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_stocktake_line_stocktake_balance",
                        columnNames = {
                                "stocktake_id",
                                "inventory_balance_id"
                        }
                )
        }
)
// 개별 재고의 조사 결과 관리
public class StocktakeLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "stocktake_id", nullable = false)
    private Stocktake stocktake; // 소속 실사 작업

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "inventory_balance_id", nullable = false)
    private InventoryBalance inventoryBalance; // 실사 대상 재고

    @Column(name = "system_quantity", nullable = false, updatable = false)
    private int systemQuantity; // 실사 시작 당시 전산 수량

    @Column(name = "counted_quantity")
    private Integer countedQuantity; // 실측 수량

    @Column(name = "adjusted_quantity", nullable = false)
    private int adjustedQuantity; // 누적 조정 수량

    @Column(name = "expected_balance_version", nullable = false)
    private Long expectedBalanceVersion; // 다음 승인 시 기대하는 재고 버전

    @Column(name = "balance_version", nullable = false, updatable = false)
    private Long balanceVersion; // 실사 시작 당시 재고 버전

    @Builder
    private StocktakeLine(
            Stocktake stocktake,
            InventoryBalance inventoryBalance
    ) {
        this.stocktake = stocktake;
        this.inventoryBalance = inventoryBalance;

        // 실사 시작 당시 물리적으로 존재하는 전체 재고 수량을 기록한다.
        // 가용, 할당, 격리 재고를 모두 합산하며 오버플로우를 방지한다.
        long totalQuantity =
                (long) inventoryBalance.getAvailableQuantity()
                        + inventoryBalance.getAllocatedQuantity()
                        + inventoryBalance.getQuarantinedQuantity();

        if (totalQuantity > Integer.MAX_VALUE) {
            throw new ApiException(
                    ErrorCode.INVALID_STATE,
                    "전산재고 수량이 실사 가능한 범위를 초과했습니다."
            );
        }

        this.systemQuantity = Math.toIntExact(totalQuantity);

        // 실사 시작 당시 재고 버전을 보존한다.
        this.balanceVersion = inventoryBalance.getVersion();

        // 최초 승인 시 비교할 버전이며, 이후 부분 조정 승인마다 갱신한다.
        this.expectedBalanceVersion = this.balanceVersion;
    }

    // 실사 담당자가 실제로 확인한 재고 수량을 입력한다.
    public void recordCount(int countedQuantity) {

        // 실사 완료 이후 측정 결과가 변경되는 것을 방지한다.
        if (stocktake.getStatus() != StocktakeStatus.IN_PROGRESS) {
            throw new ApiException(ErrorCode.INVALID_STATE);
        }

        // 실제 재고가 없는 경우 0개 입력은 허용한다.
        if (countedQuantity < 0) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        this.countedQuantity = countedQuantity;
    }

    // 실측 수량과 전산 수량의 차이에서 이미 승인한 조정량을 제외한다.
    // 양수는 재고 증가, 음수는 재고 감소, 0은 조정 불필요를 의미한다.
    public int getRemainingQuantity() {

        // 실측 수량이 입력되지 않은 상태에서는 차이를 계산할 수 없다.
        if (this.countedQuantity == null) {
            throw new ApiException(ErrorCode.INVALID_STATE);
        }

        return this.countedQuantity
                - this.systemQuantity
                - this.adjustedQuantity;
    }

    // 조정 요청이 실사 결과와 일치하는지 검증한다.
    public void validateAdjustment(int quantityDelta) {

        // 실사가 완료된 상태에서만 재고 조정을 허용한다.
        if (stocktake.getStatus() != StocktakeStatus.COMPLETED) {
            throw new ApiException(ErrorCode.INVALID_STATE);
        }

        // 수량 변화가 없는 조정 요청을 차단한다.
        if (quantityDelta == 0) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        // 기존 부분 조정 내역을 반영한 남은 조정 수량을 계산한다.
        int remainingQuantity = getRemainingQuantity();

        // 이미 조정이 완료됐거나 재고 차이가 없는 경우 추가 조정을 차단한다.
        if (remainingQuantity == 0) {
            throw new ApiException(ErrorCode.INVALID_STATE);
        }

        // signum()은 음수 -1, 양수 1, 0은 0을 반환한다.
        // 증가가 필요한 상황에서 감소하거나 그 반대로 조정하는 것을 방지한다.
        if (Integer.signum(remainingQuantity)
                != Integer.signum(quantityDelta)) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        // 절댓값으로 비교하여 증가와 감소 모두 남은 조정 가능 수량을 초과하지 못하게 한다.
        // Integer.MIN_VALUE의 절댓값 오버플로우를 방지하기 위해 long으로 변환한다.
        if (Math.abs((long) quantityDelta)
                > Math.abs((long) remainingQuantity)) {
            throw new ApiException(ErrorCode.CONFLICT);
        }
    }

    // 실사 시작 또는 마지막 부분 조정 이후 외부 재고 변경 여부를 확인한다.
    // 입고, 출고, 재고 이동 등으로 버전이 달라졌다면 기존 실사 결과의 적용을 차단한다.
    // Service에서 최신 재고를 잠금 조회한 후 호출한다.
    public void validateBalanceVersion() {
        if (!this.expectedBalanceVersion.equals(
                this.inventoryBalance.getVersion())) {
            throw new ApiException(ErrorCode.CONFLICT);
        }
    }

    // 승인된 재고 조정 결과를 실사 상세에 반영한다.
    public void applyAdjustment(
            int quantityDelta,
            Long updatedBalanceVersion
    ) {
        // 엔티티 내부에서도 잘못된 조정이 반영되는 것을 방지한다.
        validateAdjustment(quantityDelta);

        // 기존 조정 수량에 이번 승인 수량을 누적한다.
        // Math.addExact()를 사용하여 정수 오버플로우를 방지한다.
        this.adjustedQuantity = Math.addExact(
                this.adjustedQuantity,
                quantityDelta
        );

        // 실제 재고 변경 및 flush 이후 갱신된 버전을 저장한다.
        // 다음 부분 승인 시 정상적인 재고 조정을 외부 변경으로 판단하지 않도록 한다.
        this.expectedBalanceVersion = updatedBalanceVersion;
    }

    // 실측 수량이 입력됐으며 추가로 조정할 수량이 없는지 확인한다.
    public boolean isAdjustmentComplete() {
        return this.countedQuantity != null
                && getRemainingQuantity() == 0;
    }
}
