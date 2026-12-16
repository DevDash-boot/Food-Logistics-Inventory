package com.foodlogistics.inbound.inbound_order;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.supplier.Supplier;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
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

    @Builder
    public InboundOrder(Organization organization , Supplier supplier , LocalDate expectedDate){
        this.organization = organization;
        this.supplier = supplier;
        this.expectedDate = expectedDate;
        this.status = InboundStatus.REQUESTED;
    }

    public void startInspection(){
        if(this.status != InboundStatus.REQUESTED) throw new ApiException(ErrorCode.INVALID_STATE);
        this.status = InboundStatus.INSPECTING;
    }

    public void setPassed(){
        if(this.status != InboundStatus.INSPECTING) throw new ApiException(ErrorCode.INVALID_STATE);
        this.status = InboundStatus.PASSED;
    }

    public void setPartialPassed(){
        if(this.status != InboundStatus.INSPECTING) throw new ApiException(ErrorCode.INVALID_STATE);
        this.status = InboundStatus.PARTIAL_PASSED;
    }

    public void setFailed(){
        if(this.status != InboundStatus.INSPECTING) throw new ApiException(ErrorCode.INVALID_STATE);
        this.status = InboundStatus.FAILED;
    }

    public void setConfirm() {
        if(this.status != InboundStatus.PASSED && this.status != InboundStatus.PARTIAL_PASSED) throw new ApiException(ErrorCode.INVALID_STATE);
        this.status = InboundStatus.PUTAWAY_PENDING;
    }
}
