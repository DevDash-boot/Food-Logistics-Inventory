package com.foodlogistics.inbound.inbound_order;

import com.foodlogistics.account.user.User;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@Entity
@Table(name = "receiving_inspection_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReceivingInspection {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JoinColumn(nullable = false)
    @ManyToOne(fetch = FetchType.LAZY , optional = false)
    private InboundLine inboundLine;

    @Column(length = 1000)
    private String reason; // 검수 불합격시 불합격 사유.

    @JoinColumn(name = "inspector" , nullable = false)
    @ManyToOne(fetch = FetchType.LAZY , optional = false)
    private User inspector;

    @CreationTimestamp
    @Column(nullable = false)
    private LocalDateTime inspectedAt;

    @Column(nullable = false)
    private LocalDateTime expirationDate;

    @Column(nullable = false)
    private LocalDateTime manufactureDate;

    @Column(nullable = false)
    private int receivedQuantity; //  입고 실 수량.

    @Column(nullable = false)
    private int passQuantity;

    @Column(nullable = false)
    private int failQuantity;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private InboundInspectionResult result;

    @Column(precision = 5 , scale = 2)
    private BigDecimal temperature;

    @JoinColumn(name = "inventory_lot_id")
    @OneToOne(fetch = FetchType.LAZY)
    private InventoryLot inventoryLot; // 검수 한건당 Lot 하나 생성.

    // Lot 저장.
    public void assignLot(InventoryLot inventoryLot) {
        if(this.inventoryLot != null) throw new ApiException(ErrorCode.INVALID_STATE , "이미 LOT가 생성된 검수항목입니다");
        if(this.receivedQuantity <= 0) throw new ApiException(ErrorCode.INVALID_STATE , "실제 입고된 상품이 없습니다");
        this.inventoryLot = inventoryLot;
    }

    @Builder
    public ReceivingInspection(LocalDateTime expirationDate , String reason , LocalDateTime manufactureDate ,
                               int receivedQuantity , int passQuantity , int failQuantity , BigDecimal temperature ,
                               User inspector , InboundLine line , InboundInspectionResult result){
        this.inboundLine = line;
        this.reason = result == InboundInspectionResult.PASSED ? null : reason;
        this.inspector = inspector;
        this.expirationDate = expirationDate;
        this.manufactureDate = manufactureDate;
        this.receivedQuantity = receivedQuantity;
        this.passQuantity = passQuantity;
        this.failQuantity = failQuantity;
        this.result = result;
        this.temperature = temperature;
    }
}
