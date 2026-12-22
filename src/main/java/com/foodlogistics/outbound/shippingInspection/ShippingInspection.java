package com.foodlogistics.outbound.shippingInspection;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

// 출고 검수 엔터티 (재검수 이력을 위해 출고 요청 1건에 여러 건)
@Entity
@Getter
@Table(name = "shipping_inspection_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ShippingInspection {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "outbound_order_id", nullable = false)
    private OutboundOrder outboundOrder;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ShippingInspectionResult result;

    // 불합격 사유 (FAILED일 때 필수)
    private String reason;

    // 검수한 시각. 이 컬럼을 추가하기 전의 이력은 null
    private LocalDateTime inspectedAt;

    private ShippingInspection(OutboundOrder outboundOrder, ShippingInspectionResult result, String reason,
                               LocalDateTime inspectedAt) {
        this.outboundOrder = outboundOrder;
        this.result = result;
        this.reason = reason;
        this.inspectedAt = inspectedAt;
    }

    public static ShippingInspection create(OutboundOrder outboundOrder, ShippingInspectionResult result, String reason,
                                            LocalDateTime inspectedAt) {
        if (result == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "검수 결과는 필수입니다.");
        }
        if (result == ShippingInspectionResult.FAILED && (reason == null || reason.isBlank())) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "불합격 사유는 필수입니다.");
        }
        return new ShippingInspection(outboundOrder, result, reason, inspectedAt);
    }
}
