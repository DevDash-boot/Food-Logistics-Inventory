package com.foodlogistics.returnquality.returnToSupplier;

import com.foodlogistics.account.user.User;
import com.foodlogistics.inbound.inbound_order.InboundOrder;
import com.foodlogistics.returnquality.qualityHold.QualityHold;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Entity
@Getter
@Table(name = "return_to_supplier_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReturnToSupplier {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY , optional = false)
    @JoinColumn(name = "inbound_order_id" , nullable = false)
    private InboundOrder inboundOrder;

    @ManyToOne(fetch = FetchType.LAZY , optional = false)
    @JoinColumn(name = "quality_hold_id" , nullable = false)
    private QualityHold qualityHold;

    @Column(nullable = false)
    private int returnQuantity; // 반송수량.

    @Column(nullable = false , length = 1000)
    private String reason; // 거래처 반송사유.

    @ManyToOne(fetch = FetchType.LAZY , optional = false)
    @JoinColumn(name = "processor", nullable = false)
    private User processor; // 반송 처리 직원.

    @CreationTimestamp
    private LocalDateTime processedAt; // 반송 처리 시간.

    @Builder
    public ReturnToSupplier(QualityHold qualityHold , int returnQuantity , String reason ,
                            User processor) {
        this.inboundOrder = qualityHold.getInboundOrder();
        this.qualityHold = qualityHold;
        this.returnQuantity = returnQuantity;
        this.reason = reason;
        this.processor = processor;
    }
}
