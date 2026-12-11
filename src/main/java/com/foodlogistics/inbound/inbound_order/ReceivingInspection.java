package com.foodlogistics.inbound.inbound_order;

import com.foodlogistics.account.user.User;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import lombok.AccessLevel;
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

    @Column(length = 1000 , nullable = false)
    private String reason;

    @JoinColumn(name = "inspector" , nullable = false)
    @ManyToOne(fetch = FetchType.LAZY , optional = false)
    private User inspector;

    @CreationTimestamp
    @Column(nullable = false)
    private LocalDateTime inspectedAt;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private InboundInspectionResult result;

    @Column(precision = 5 , scale = 2)
    private BigDecimal temperature;
}
