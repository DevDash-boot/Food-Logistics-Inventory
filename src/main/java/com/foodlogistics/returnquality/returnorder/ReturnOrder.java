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
        status = ReturnOrderStatus.INSPECTING;
    }

    public void completeDisposal(int disposalQuantity) {
        if (status != ReturnOrderStatus.INSPECTING) {
            throw new ApiException(ErrorCode.INVALID_STATE, "검수 중인 반품만 폐기할 수 있습니다");
        }
        ReturnInspection latestInspection = inspections.stream()
                .max(Comparator.comparing(ReturnInspection::getInspectedAt))
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_STATE, "반품 검수 후 폐기할 수 있습니다"));
        if (latestInspection.getResult() != InspectionResult.DISPOSE) {
            throw new ApiException(ErrorCode.INVALID_STATE, "폐기 판정을 받은 반품만 폐기할 수 있습니다");
        }
        int totalReturnQuantity = lines.stream()
                .mapToInt(ReturnLine::getQuantity)
                .sum();
        if (disposalQuantity <= 0 || disposalQuantity > totalReturnQuantity) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "폐기 수량은 1 이상이고 반품 수량을 초과할 수 없습니다");
        }
        this.status = ReturnOrderStatus.DISPOSED;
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
