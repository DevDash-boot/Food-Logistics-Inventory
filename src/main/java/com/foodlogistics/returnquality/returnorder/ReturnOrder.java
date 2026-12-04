package com.foodlogistics.returnquality.returnorder;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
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

    @Column(nullable = false)
    private Long organizationId;

    @Column(nullable = false)
    private Long outboundOrderId;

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

    public static ReturnOrder create(Long organizationId, Long outboundOrderId, String reason) {
        if (organizationId == null || outboundOrderId == null) {
            throw new IllegalArgumentException("조직과 원출고 정보는 필수입니다");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("반품 사유는 필수입니다");
        }
        ReturnOrder returnOrder = new ReturnOrder();
        returnOrder.organizationId = organizationId;
        returnOrder.outboundOrderId = outboundOrderId;
        returnOrder.reason = reason;
        returnOrder.status = ReturnOrderStatus.REQUESTED;

        return returnOrder;
    }
}
