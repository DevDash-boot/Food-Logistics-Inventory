package com.foodlogistics.returnquality.returnorder;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(name = "return_line_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReturnLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "return_order_id", nullable = false)
    private ReturnOrder returnOrder;

    @Column(nullable = false)
    private Long productId;

    @Column(nullable = false)
    private int quantity;

    private ReturnLine(Long productId, int quantity) {
        if (productId == null) {
            throw new IllegalArgumentException("상품 ID는 필수입니다");
        }
        if (quantity < 1) {
            throw new IllegalArgumentException("반품 수량은 1이상이어야 합니다");
        }

        this.productId = productId;
        this.quantity = quantity;
    }

    public static ReturnLine create(Long productId, int quantity) {
        return new ReturnLine(productId, quantity);
    }

    void assignTo(ReturnOrder returnOrder) {
        if (returnOrder == null) {
            throw new IllegalArgumentException("반품 정보는 필수입니다");
        }
        this.returnOrder = returnOrder;
    }
}
