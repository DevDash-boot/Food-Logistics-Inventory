package com.foodlogistics.inventory.domain;


import com.foodlogistics.inbound.inbound_order.ReceivingInspection;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Getter
@Entity
@Table(name = "inventory_lot_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class InventoryLot {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JoinColumn(nullable = false)
    @ManyToOne(fetch = FetchType.LAZY) // 제조일자나 유통기한이 다르면 같은 상품이더라도 다른 로트번호를 매김.
    private Product product;

    @Column(nullable = false)
    private String lotNumber;

    @Column(nullable = false)
    private LocalDate manufacturedDate;

    @Column(nullable = false)
    private LocalDate expirationDate;

    @Builder
    public InventoryLot(Product product , String lotNumber , LocalDate manufacturedDate , LocalDate expirationDate){
        this.product = product;
        this.lotNumber = lotNumber;
        this.manufacturedDate = manufacturedDate;
        this.expirationDate = expirationDate;
    }

}
