package com.foodlogistics.inbound.inbound_order;

import com.foodlogistics.inventory.domain.product.Product;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(name = "inbound_line_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class InboundLine {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JoinColumn(nullable = false)
    @ManyToOne(fetch = FetchType.LAZY , optional = false)
    private InboundOrder inboundOrder;

    @JoinColumn(nullable = false)
    @ManyToOne(fetch = FetchType.LAZY , optional = false)
    private Product product;

    @Column(nullable = false)
    private int expectedQuantity;

    // 입고요청등록 할때 InboundLine을 입력해야하는데 이 컬럼은 실제 입고됐을때의 실제 수량을 적는 컬럼이므로
    // 이 컬럼에 값을 넣는시점보다 앞선 입고요청등록할때 null 허용을 위해 Integer.
    private Integer receivedQuantity;

    @Builder
    public InboundLine(InboundOrder inboundOrder , Product product , int expectedQuantity){
        this.inboundOrder = inboundOrder;
        this.product = product;
        this.expectedQuantity = expectedQuantity;
    }

    /// ------------------------------------------ 편의 메서드 ------------------------------------------

    public void recordReceivedQuantity(int receivedQuantity) {this.receivedQuantity = receivedQuantity;}

    // 입고 상품 및 에정 수량 수정
    public void updateProduct(Product product , Integer expectedQuantity) {
        inboundOrder.validateForUpdate();
   
        if(product != null) this.product = product;
        if(expectedQuantity != null) this.expectedQuantity = expectedQuantity;
    }
}
