package com.foodlogistics.outbound.outboundOrder;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Getter
@Table(name = "outbound_order_tb")
@NoArgsConstructor
public class OutboundOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // todo - Organization 엔터티가 생기면 @ManyToOne + @JoinColumn(name = "organization_id")로 바꾼다.
    @Column(nullable = false)
    private Long organizationId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OutboundStatus status;      // 요청 상태

    @Column(nullable = false)
    private LocalDate requestedDate;    // 요청일

    @OneToMany(mappedBy = "outboundOrder", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<OutboundLine> lines = new ArrayList<>();

    public static OutboundOrder create(Long organizationId, LocalDate requestedDate) {
        
        return null;
    }
}
