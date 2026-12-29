package com.foodlogistics.outbound.outboundOrder;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.outbound.customer.Customer;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Getter
@Table(name = "outbound_order_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OutboundOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false)
    private Organization organization;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OutboundStatus status;      // 요청 상태

    @Column(nullable = false)
    private LocalDateTime requestedDate;    // 요청일

    // 출고 우선순위. 기본 NORMAL
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OutboundPriority priority;

    @OneToMany(mappedBy = "outboundOrder", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<OutboundLine> lines = new ArrayList<>();

    private LocalDateTime shippedAt;

    // 출고 확정 때의 출고처 이름과 주소
    @Column(length = 100)
    private String shippedCustomerName;

    @Column(length = 255)
    private String shippedCustomerAddress;

    // 취소 사유와 메모, 사유 없이 취소한 요청은 비어 있다.
    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    private OutboundCancelReason cancelReason;

    @Column(length = 500)
    private String cancelMemo;


    @Column(nullable = false)
    private boolean sameDayTarget;  // 당일 피킹 대상 여부

    private OutboundOrder(Organization organization, Customer customer, LocalDateTime requestedDate) {
        this.organization = organization;
        this.customer = customer;
        this.requestedDate = requestedDate;
        this.status = OutboundStatus.REQUESTED;
        this.priority = OutboundPriority.NORMAL;
    }

    // 출고 요청 생성
    public static OutboundOrder create(Organization organization, Customer customer, LocalDateTime requestedDate) {
        if (organization == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "조직은 필수입니다.");
        }
        if (customer == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "출고처는 필수입니다.");
        }
        if (requestedDate == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "출고 요청일은 필수입니다.");
        }
        return new OutboundOrder(organization, customer, requestedDate);
    }

    // 출고 라인 추가
    public void addLine(Product product, int requestedQuantity) {
        validateModifiable();
        OutboundLine line = new OutboundLine(this, product, requestedQuantity);
        boolean duplicated = lines.stream().anyMatch(existing -> existing.getProductId().equals(product.getId()));
        if (duplicated) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "같은 상품은 한 라인으로 요청해야 합니다.");
        }
        lines.add(line);
    }

    // 가용 재고 판단 결과 반영
    public void applyStockCheck(boolean enoughStock) {
        validateModifiable();
        this.status = enoughStock ? OutboundStatus.REQUESTED : OutboundStatus.WAITING_STOCK;
    }

    // 할당 결과 반영
    public void applyAllocationResult(boolean fullyAllocated) {
        validateModifiable();
        this.status = fullyAllocated ? OutboundStatus.ALLOCATED : OutboundStatus.WAITING_STOCK;
    }

    // 할당 해제 반영
    public void releaseAllocation() {
        if (this.status != OutboundStatus.ALLOCATED && this.status != OutboundStatus.WAITING_STOCK
                && this.status != OutboundStatus.PICKING && this.status != OutboundStatus.INSPECTING) {
            throw new ApiException(ErrorCode.INVALID_STATE, "할당을 해제할 수 없는 상태입니다.");
        }
        this.status = OutboundStatus.REQUESTED;
    }

    // 피킹 시작
    public void startPicking() {
        if (this.status != OutboundStatus.ALLOCATED && this.status != OutboundStatus.PICKING) {
            throw new ApiException(ErrorCode.INVALID_STATE, "피킹을 시작할 수 없는 상태입니다.");
        }
        this.status = OutboundStatus.PICKING;
    }

    // 피킹 완료
    public void finishPicking() {
        if (this.status != OutboundStatus.PICKING) {
            throw new ApiException(ErrorCode.INVALID_STATE, "피킹 중인 출고 요청이 아닙니다.");
        }
        this.status = OutboundStatus.INSPECTING;
    }

    // 검수 불합격: INSPECTING → PICKING(재피킹)
    public void restartPicking() {
        if (this.status != OutboundStatus.INSPECTING) {
            throw new ApiException(ErrorCode.INVALID_STATE, "검수 중인 출고 요청이 아닙니다.");
        }
        this.status = OutboundStatus.PICKING;
    }

    // 출고 확정: INSPECTING → SHIPPED
    public void ship(LocalDateTime shippedAt) {
        if (this.status != OutboundStatus.INSPECTING) {
            throw new ApiException(ErrorCode.INVALID_STATE, "검수 중인 출고 요청만 확정할 수 있습니다.");
        }
        this.status = OutboundStatus.SHIPPED;
        this.shippedAt = shippedAt;
        this.shippedCustomerName = customer.getName();
        this.shippedCustomerAddress = customer.getAddress();
    }

    // 출고 요청 취소, 사유 없이도 취소할 수 있다.
    public void cancel() {
        cancel(null, null);
    }

    // 사유를 남기는 출고 요청 취소
    public void cancel(OutboundCancelReason reason, String memo) {
        validateModifiable();
        if (reason == OutboundCancelReason.OTHER && (memo == null || memo.isBlank())) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "기타 사유는 메모가 필요합니다.");
        }
        this.status = OutboundStatus.CANCELLED;
        this.cancelReason = reason;
        this.cancelMemo = memo == null || memo.isBlank() ? null : memo.strip();
    }

    // 요청일·출고처 변경, null인 값은 바꾸지 않는다.
    public void changeRequestInfo(LocalDateTime requestedDate, Customer customer) {
        validateModifiable();
        if (requestedDate == null && customer == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "변경할 요청일이나 출고처를 보내야 합니다.");
        }
        if (requestedDate != null) {
            this.requestedDate = requestedDate;
        }
        if (customer != null) {
            this.customer = customer;
        }
    }

    // 우선순위 변경
    public void changePriority(OutboundPriority priority) {
        if (priority == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "우선순위는 필수입니다.");
        }
        if (status == OutboundStatus.CANCELLED || status == OutboundStatus.SHIPPED) {
            throw new ApiException(ErrorCode.INVALID_STATE, "취소되었거나 출고 완료된 요청의 우선순위는 바꿀 수 없습니다.");
        }
        this.priority = priority;
    }

    // 라인 요청 수량 변경
    public void changeLineQuantity(Long lineId, int requestedQuantity) {
        validateModifiable();
        OutboundLine line = lines.stream().filter(outboundLine -> outboundLine.getId().equals(lineId)).findFirst().orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "출고 라인을 찾을 수 없습니다."));
        line.changeQuantity(requestedQuantity);
    }

    private void validateModifiable() {
        if (!status.isModifiable()) {
            throw new ApiException(ErrorCode.INVALID_STATE, "할당 이후이거나 취소된 출고 요청은 수정할 수 없습니다.");
        }
    }

    public void markSameDayTarget(boolean sameDayTarget) {
        this.sameDayTarget = sameDayTarget;
    }

}
