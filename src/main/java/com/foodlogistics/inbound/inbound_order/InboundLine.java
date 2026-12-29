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
    private Integer expectedQuantity;

    // 입고요청등록 할때 InboundLine을 입력해야하는데 이 컬럼은 실제 입고됐을때의 실제 수량을 적는 컬럼이므로
    // 이 컬럼에 값을 넣는시점보다 앞선 입고요청등록할때 null 허용을 위해 Integer.
    private Integer receivedQuantity;

    // 입고상품들 중 미도착 상품이 있는 경우를 위한 필드.
    @Column(length = 1000)
    private String missingReason;

    @Builder
    public InboundLine(InboundOrder inboundOrder , Product product , int expectedQuantity){
        this.inboundOrder = inboundOrder;
        this.product = product;
        this.expectedQuantity = expectedQuantity;
    }

    /// ------------------------------------------ 편의 메서드 ------------------------------------------

    public void recordReceivedQuantity(int receivedQuantity) {this.receivedQuantity = receivedQuantity;}

    public void updateExpectedQuantity(int expectedQuantity) {
        inboundOrder.validateForUpdate("수정");
        this.expectedQuantity = expectedQuantity;
    }

    // 입고 상품이 미도착.
    public void recordNotArrived(String missingReason) {
        this.receivedQuantity = 0;
        this.missingReason = missingReason;
    }
}
