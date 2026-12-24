package com.foodlogistics.inventory.domain.storageLocation;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@AllArgsConstructor
@NoArgsConstructor
// StorageLocation.code는 warehouse_id와 묶어서 복합 UNIQUE
// 창고 Id와 위치코드를 한 쌍으로 구분해야하기때문
@Table(
        name = "storage_location",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_storage_location_warehouse_code",
                columnNames = {"warehouse_id", "code"}
        )
)
@Builder
public class StorageLocation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id; //	보관위치의 DB 식별자

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "warehouse_id", nullable = false)
    private Warehouse warehouse;

    @Column(nullable = false, length = 50)
    private String code;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, name = "storage_type")
    private StorageType storageType;

    @Column(nullable = false)
    private int capacity;

    @Column(nullable = false, name = "used_capacity")
    private int usedCapacity;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private InventoryStatus status = InventoryStatus.ACTIVE;

    public void changeCode(String code) {
        this.code = code;
    }

    public void changeActive(boolean active) {
        changeStatus(active ? InventoryStatus.ACTIVE : InventoryStatus.INACTIVE);
    }


    public boolean isActive() {
        return status == InventoryStatus.ACTIVE;
    }

    public void changeStatus(InventoryStatus status) {
        this.status = status;
    }

    public void validatePutaway(StorageType productStorageType) {
        if (!isActive()) {
            throw new ApiException(
                    ErrorCode.INVALID_STATE,
                    "사용할 수 없는 보관 위치입니다."
            );
        }

        if (this.storageType != productStorageType) {
            throw new ApiException(
                    ErrorCode.INVALID_REQUEST,
                    "상품과 보관 위치의 보관 유형이 일치하지 않습니다."
            );
        }
    }

    public void increaseUsedCapacity(int quantity) {
        if (quantity <= 0) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        if (quantity > this.capacity - this.usedCapacity) {
            throw new ApiException(
                    ErrorCode.INVALID_STATE,
                    "보관 위치의 최대 용량을 초과했습니다."
            );
        }

        this.usedCapacity += quantity;
    }

    // 재고 감소 시 보관 위치 사용 용량 감소
    public void decreaseUsedCapacity(int quantity) {

        if (quantity <= 0) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        // 현재 사용량보다 많은 수량을 차감하는 것을 방지한다.
        if (quantity > this.usedCapacity) {
            throw new ApiException(
                    ErrorCode.INVALID_STATE,
                    "보관 위치의 사용 용량보다 많은 수량을 차감할 수 없습니다."
            );
        }

        this.usedCapacity -= quantity;
    }
}
