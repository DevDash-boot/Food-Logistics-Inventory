package com.foodlogistics.outbound.outboundOrder;

import com.foodlogistics.inventory.domain.product.Product;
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

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Column(nullable = false)
    private int requestedQuantity;  // 요청 수량

    // 출고 라인 생성
    OutboundLine(OutboundOrder outboundOrder, Product product, int requestedQuantity){
        if(product == null){
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "상품은 필수입니다.");
        }
        validateQuantity(requestedQuantity);

        this.outboundOrder = outboundOrder;
        this.product = product;
        this.requestedQuantity = requestedQuantity;
    }

    // 상품 ID
    public Long getProductId(){
        return product.getId();
    }

    // 상품명
    public String getProductName(){
        return product.getName();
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
