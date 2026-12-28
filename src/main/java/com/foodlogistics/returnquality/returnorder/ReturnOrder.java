package com.foodlogistics.returnquality.returnorder;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Getter
@Entity
@Table(name = "return_order_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReturnOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToMany(mappedBy = "returnOrder", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ReturnLine> lines = new ArrayList<>();

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false)
    private Organization organization;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "outbound_order_id", nullable = false)
    private OutboundOrder outboundOrder;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ReturnOrderStatus status;

    @Column(nullable = false)
    private String reason;

    @OneToMany(mappedBy = "returnOrder", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ReturnInspection> inspections = new ArrayList<>();

    public void addLine(ReturnLine line) {
        if (line == null) {
            throw new IllegalArgumentException("반품 상품 정보는 필수입니다");
        }
        line.assignTo(this);
        lines.add(line);
    }

    public void addInspection(ReturnInspection inspection) {
        if (status != ReturnOrderStatus.REQUESTED) {
            throw new IllegalStateException("검수 대기 상태의 반품만 검수할 수 있습니다");
        }
        if (inspection == null || inspection.getReturnOrder() != this) {
            throw new IllegalArgumentException("이 반품 건에 연결된 검수 정보가 필요합니다");
        }
        inspections.add(inspection);
        status = inspection.getResult() == InspectionResult.REJECT
                ? ReturnOrderStatus.REJECTED
                : ReturnOrderStatus.INSPECTING;
    }

    public void validateDisposal(int quantity, long alreadyDisposedQuantity) {
        validateDisposalState();

        long totalReturnQuantity = lines.stream()
                .mapToLong(ReturnLine::getQuantity)
                .sum();
        if (quantity <= 0 || alreadyDisposedQuantity < 0 || alreadyDisposedQuantity + quantity > totalReturnQuantity) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "폐기 누계는 1 이상이고 전체 반품 수량을 초과할 수 없습니다");
        }
    }

    public void completeDisposal(long disposedQuantity) {
        validateDisposalState();
        long totalReturnQuantity = lines.stream()
                .mapToLong(ReturnLine::getQuantity)
                .sum();
        if (disposedQuantity != totalReturnQuantity) {
            throw new ApiException(ErrorCode.INVALID_STATE, "전체 반품 수량의 폐기가 끝난 뒤 완료할 수 있습니다");
        }
        this.status = ReturnOrderStatus.DISPOSED;
    }

    public void validateQuarantine(int quantity, long alreadyQuarantinedQuantity) {
        validateQuarantineState();

        long totalReturnQuantity = lines.stream()
                .mapToLong(ReturnLine::getQuantity)
                .sum();
        if (quantity <= 0
                || alreadyQuarantinedQuantity < 0
                || alreadyQuarantinedQuantity + quantity > totalReturnQuantity) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "격리 누계는 1 이상이고 전체 반품 수량을 초과할 수 없습니다");
        }
    }

    public void completeQuarantine(long quarantinedQuantity) {
        validateQuarantineState();

        long totalReturnQuantity = lines.stream()
                .mapToLong(ReturnLine::getQuantity)
                .sum();
        if (quarantinedQuantity != totalReturnQuantity) {
            throw new ApiException(ErrorCode.INVALID_STATE, "전체 반품 수량의 격리가 끝난 뒤 완료할 수 있습니다");
        }
        this.status = ReturnOrderStatus.QUARANTINED;
    }

    private void validateQuarantineState() {
        if (status != ReturnOrderStatus.INSPECTING) {
            throw new ApiException(ErrorCode.INVALID_STATE, "검수 중인 반품만 격리할 수 있습니다");
        }
        ReturnInspection latestInspection = inspections.stream()
                .max(Comparator.comparing(ReturnInspection::getInspectedAt))
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_STATE, "반품 검수 후 격리할 수 있습니다"));
        if (latestInspection.getResult() != InspectionResult.QUARANTINE) {
            throw new ApiException(ErrorCode.INVALID_STATE, "격리 판정을 받은 반품만 격리할 수 있습니다");
        }
    }

    private void validateDisposalState() {
        if (status != ReturnOrderStatus.INSPECTING) {
            throw new ApiException(ErrorCode.INVALID_STATE, "검수 중인 반품만 폐기할 수 있습니다");
        }
        ReturnInspection latestInspection = inspections.stream()
                .max(Comparator.comparing(ReturnInspection::getInspectedAt))
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_STATE, "반품 검수 후 폐기할 수 있습니다"));
        if (latestInspection.getResult() != InspectionResult.DISPOSE) {
            throw new ApiException(ErrorCode.INVALID_STATE, "폐기 판정을 받은 반품만 폐기할 수 있습니다");
        }
    }

    // 재입고 판정과 반품 상품 수량 확인
    public void validateRestock(Long productId, int quantity) {
        if (status != ReturnOrderStatus.INSPECTING) {
            throw new ApiException(ErrorCode.INVALID_STATE, "검수 중인 반품만 재입고할 수 있습니다");
        }
        ReturnInspection latestInspection = inspections.stream()
                .max(Comparator.comparing(ReturnInspection::getInspectedAt))
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_STATE, "반품 검수 후 재입고할 수 있습니다"));
        if (latestInspection.getResult() != InspectionResult.RESTOCKABLE) {
            throw new ApiException(ErrorCode.INVALID_STATE, "재판매 가능 판정을 받은 반품만 재입고할 수 있습니다");
        }
        long returnedQuantity = lines.stream()
                .filter(line -> line.getProductId().equals(productId))
                .mapToLong(ReturnLine::getQuantity)
                .sum();
        if (productId == null || quantity <= 0 || quantity > returnedQuantity) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "반품 상품이 없거나 재입고 수량이 올바르지 않습니다");
        }
    }

    public void completeRestock() {
        if (status != ReturnOrderStatus.INSPECTING) {
            throw new ApiException(ErrorCode.INVALID_STATE, "검수 중인 반품만 재입고 완료할 수 있습니다");
        }
        ReturnInspection latestInspection = inspections.stream()
                .max(Comparator.comparing(ReturnInspection::getInspectedAt))
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_STATE, "반품 검수 후 재입고할 수 있습니다"));
        if (latestInspection.getResult() != InspectionResult.RESTOCKABLE) {
            throw new ApiException(ErrorCode.INVALID_STATE, "재판매 가능 판정을 받은 반품만 재입고할 수 있습니다");
        }
        this.status = ReturnOrderStatus.RESTOCKED;
    }

    public static ReturnOrder create(OutboundOrder outboundOrder, String reason) {
        if (outboundOrder == null || outboundOrder.getOrganization() == null) {
            throw new IllegalArgumentException("원출고와 조직 정보는 필수입니다");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("반품 사유는 필수입니다");
        }

        ReturnOrder returnOrder = new ReturnOrder();
        returnOrder.organization = outboundOrder.getOrganization();
        returnOrder.outboundOrder = outboundOrder;
        returnOrder.reason = reason;
        returnOrder.status = ReturnOrderStatus.REQUESTED;
        return returnOrder;
    }
}
