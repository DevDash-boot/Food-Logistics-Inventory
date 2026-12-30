package com.foodlogistics.inventory.domain.stocktake;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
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
@Table(name = "stocktake_tb")
//실사 작업 관리
public class Stocktake {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "organization_id", nullable = false)
    private Organization organization; // 실사 진행 조직

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "warehouse_id", nullable = false)
    private Warehouse warehouse; // 실사 대상 창고

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private StocktakeStatus status; // 실사 진행 상태

    @Column(name = "started_at", nullable = false, updatable = false)
    private LocalDateTime startedAt; // 실사 시작 일시

    @Column(name = "completed_at")
    private LocalDateTime completedAt; // 실사 완료 일시

    @Builder
    private Stocktake(Warehouse warehouse, LocalDateTime startedAt) {
        this.organization = warehouse.getOrganization();
        this.warehouse = warehouse;
        this.status = StocktakeStatus.IN_PROGRESS;
        this.startedAt = startedAt.truncatedTo(ChronoUnit.MICROS); // 시간 정밀도 문제 해결
    }

    // 실사 완료 처리 및 완료 일시 기록
    public void complete(LocalDateTime now) {

        // 이미 완료되거나 조정된 실사의 중복 완료를 방지한다.
        if (this.status != StocktakeStatus.IN_PROGRESS) {
            throw new ApiException(ErrorCode.INVALID_STATE);
        }

        this.status = StocktakeStatus.COMPLETED;
        this.completedAt = now.truncatedTo(ChronoUnit.MICROS);
    }

    // 모든 실사 상세의 재고 조정이 끝난 경우 호출한다.
    public void markAdjusted() {

        // 실사가 완료된 상태에서만 조정 완료로 변경할 수 있다.
        if (this.status != StocktakeStatus.COMPLETED) {
            throw new ApiException(ErrorCode.INVALID_STATE);
        }

        this.status = StocktakeStatus.ADJUSTED;
    }

    // 실사 취소 처리
    // 남은 차이를 조정하지 않고 종료
    public void close() {
        if (this.status != StocktakeStatus.COMPLETED) {
            throw new ApiException(ErrorCode.INVALID_STATE, "마감할 수 없는 실사 상태입니다.");
        }

        this.status = StocktakeStatus.CLOSED;
    }

    public void cancel() {

        // 진행 중이거나 실사 완료 상태에서만 취소 가능
        if (this.status != StocktakeStatus.IN_PROGRESS
                && this.status != StocktakeStatus.COMPLETED) {
            throw new ApiException(
                    ErrorCode.INVALID_STATE,
                    "취소할 수 없는 실사 상태입니다."
            );
        }

        this.status = StocktakeStatus.CANCELLED;
    }

}
