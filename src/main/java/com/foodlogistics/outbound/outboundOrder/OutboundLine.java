package com.foodlogistics.outbound.outboundOrder;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@Table(name = "outbound_line_tb")
@NoArgsConstructor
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

    public void validate(){
        if(requestedQuantity <= 0){
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "요청 수량은 0보다 커야합니다.");
        }
    }
}
