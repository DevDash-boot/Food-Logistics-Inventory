package com.foodlogistics.inbound.putaway;

import com.foodlogistics.account.user.User;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Entity
@Getter
@Table(name = "putaway_line_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PutawayLine {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JoinColumn(nullable = false)
    @ManyToOne(fetch = FetchType.LAZY , optional = false)
    private PutawayTask task;

    @JoinColumn(nullable = false)
    @ManyToOne(fetch = FetchType.LAZY , optional = false)
    private StorageLocation location;

    @JoinColumn(nullable = false)
    @ManyToOne(fetch = FetchType.LAZY , optional = false)
    private User processor;

    @Column(nullable = false)
    private int quantity; // 현재 적치한 수량. 하나의 task에서 Line의 quantity 총합이 최초 합격상품의 적치 수량.

    @Column(nullable = false)
    private int remainingQuantity; // 적치 후 적치해야할 잔여 수량.

    @CreationTimestamp
    private LocalDateTime createdAt;

    @Builder
    public PutawayLine(PutawayTask task , StorageLocation location , User processor , int quantity) {
        if(quantity <= 0) throw new ApiException(ErrorCode.INVALID_REQUEST , "적치할 수량은 1이상이어야 합니다");
        this.task = task;
        this.location = location;
        this.processor = processor;
        this.quantity = quantity;
        this.remainingQuantity = task.getRemainingQuantity();
    }
}
