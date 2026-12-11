package com.foodlogistics.inbound.inbound_order;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.inventory.domain.Supplier;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Getter
@Entity
@Table(name = "inbound_order_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class InboundOrder {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JoinColumn(nullable = false)
    @ManyToOne(fetch = FetchType.LAZY , optional = false)
    private Organization organization;

    @JoinColumn(nullable = false)
    @ManyToOne(fetch = FetchType.LAZY , optional = false)
    private Supplier supplier;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private InboundStatus status;

    @Column(nullable = false)
    private LocalDate expectedDate;

    @CreationTimestamp
    @Column(nullable = false)
    private LocalDateTime createdAt;
    private LocalDate createdAt;
}
