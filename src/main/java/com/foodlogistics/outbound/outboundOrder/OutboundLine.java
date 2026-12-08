package com.foodlogistics.outbound.outboundOrder;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@Table(name = "outbound_line_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)  // 무분별한 객체 생성에 대해 한번 더 체크
public class OutboundLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "outbound_order_id", nullable = false)
    private OutboundOrder outboundOrder;

    // todo - Product 엔터티가 생기면 @ManyToOne + @JoinColumn(name = "product_id")로 바꾼다.
    @Column(nullable = false)
    private Long productId;

    @Column(nullable = false)
    private int requestedQuantity;  // 요청 수량

    // 출고 라인 생성
    OutboundLine(OutboundOrder outboundOrder, Long productId, int requestedQuantity){
        if(productId == null){
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "상품은 필수입니다.");
        }
        validateQuantity(requestedQuantity);

        this.outboundOrder = outboundOrder;
        this.productId = productId;
        this.requestedQuantity = requestedQuantity;
    }

    // 요청 수량 변경
    void changeQuantity(int requestedQuantity){
        validateQuantity(requestedQuantity);
        this.requestedQuantity = requestedQuantity;
    }

    private static void validateQuantity(int requestedQuantity){
        if(requestedQuantity <= 0){
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "요청 수량은 0보다 커야합니다.");
        }
    }
}
