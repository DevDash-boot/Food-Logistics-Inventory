package com.foodlogistics.inbound.inbound_order;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.supplier.Supplier;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Getter
@Entity
@Table(name = "inbound_order_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class InboundOrder {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JoinColumn(nullable = false)
    @ManyToOne(fetch = FetchType.LAZY , optional = false)
    private Organization organization;

    @JoinColumn(nullable = false)
    @ManyToOne(fetch = FetchType.LAZY , optional = false)
    private Supplier supplier;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private InboundStatus status;

    @Column(nullable = false)
    private LocalDate expectedDate;

    @CreationTimestamp
    @Column(nullable = false)
    private LocalDateTime createdAt;

    @Builder
    public InboundOrder(Organization organization , Supplier supplier , LocalDate expectedDate){
        this.organization = organization;
        this.supplier = supplier;
        this.expectedDate = expectedDate;
        this.status = InboundStatus.REQUESTED;
    }

    /// ------------------------------------------ 편의 메서드 ------------------------------------------

    public void startInspection(){
        if (status != InboundStatus.REQUESTED) {
            String message = switch (status) {
                case INSPECTING -> "이미 검수 중인 입고 건입니다.";
                case CANCELLED -> "취소된 입고 건은 검수할 수 없습니다.";
                default -> "이미 검수가 완료된 입고 건입니다. 입고 상세에서 검수 결과를 확인해 주세요.";
            };
            throw new ApiException(ErrorCode.INVALID_STATE , message);
        }
        this.status = InboundStatus.INSPECTING;
    }

    // 검수 결과 저장 전 도착 확인 취소. 수정과 취소가 다시 가능한 상태
    public void cancelInspection() {
        requireInspecting();
        this.status = InboundStatus.REQUESTED;
    }

    public void setPassed() {finishInspection(InboundStatus.PASSED);}

    public void setPartialPassed() {finishInspection(InboundStatus.PARTIAL_PASSED);}

    public void setFailed() {finishInspection(InboundStatus.FAILED);}

    private void finishInspection(InboundStatus result) {
        requireInspecting();
        status = result;
    }

    public void requireInspecting() {
        if (status == InboundStatus.REQUESTED) {
            throw new ApiException(ErrorCode.INVALID_STATE, "상품 도착을 확인하고 검수를 시작해 주세요.");
        }
        if (status != InboundStatus.INSPECTING) {
            throw new ApiException(ErrorCode.INVALID_STATE, status == InboundStatus.CANCELLED
                    ? "취소된 입고 건은 검수할 수 없습니다."
                    : "이미 검수가 완료된 입고 건입니다. 입고 상세에서 검수 결과를 확인해 주세요.");
        }
    }

    public void setConfirm() {
        switch (status) {
            case PASSED, PARTIAL_PASSED -> status = InboundStatus.PUTAWAY_PENDING;
            case REQUESTED -> throw new ApiException(ErrorCode.INVALID_STATE, "입고 검수를 먼저 진행해 주세요.");
            case INSPECTING -> throw new ApiException(ErrorCode.INVALID_STATE, "검수 중입니다. 검수를 마친 뒤 입고를 확정해 주세요.");
            case FAILED -> throw new ApiException(ErrorCode.INVALID_STATE, "전량 불합격으로 입고를 확정할 수 없습니다.");
            case PUTAWAY_PENDING -> throw new ApiException(ErrorCode.INVALID_STATE, "이미 입고 확정된 건으로 적치 대기 중입니다.");
            case COMPLETED -> throw new ApiException(ErrorCode.INVALID_STATE, "이미 적치가 완료되어 입고를 다시 확정할 수 없습니다.");
            case CANCELLED -> throw new ApiException(ErrorCode.INVALID_STATE, "취소된 입고 건은 확정할 수 없습니다.");
        }
    }

    public void setComplete(){
        if(this.status != InboundStatus.PUTAWAY_PENDING) {
            throw new ApiException(ErrorCode.INVALID_STATE , "적치 대기중인 작업만 완료가능합니다");
        }
        this.status = InboundStatus.COMPLETED;
    }

    // 거래처 , 입고예정일 수정.
    public void update(Supplier supplier , LocalDate expectedDate) {
        validateForUpdate("수정");
        if(supplier != null) this.supplier = supplier;
        if(expectedDate != null) this.expectedDate = expectedDate;
    }

    // 입고 요청 자체를 취소.
    public void cancel() {
        validateForUpdate("취소");
        this.status = InboundStatus.CANCELLED;
    }

    public void validateForUpdate(String action) {
        if (this.status == InboundStatus.CANCELLED){
            throw new ApiException(ErrorCode.INVALID_STATE , "이미 취소된 입고요청입니다");
        }
        if (this.status != InboundStatus.REQUESTED) {
            throw new ApiException(ErrorCode.INVALID_STATE , "검수가 이미 시작된 입고건은 %s 불가합니다".formatted(action));
        }
    }

}
