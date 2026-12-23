package com.foodlogistics.inventory.domain.inventoryBalance;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(
        name = "inventory_balance_tb",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_inventory_balance_lot_location",
                        columnNames = {
                                "inventory_lot_id",
                                "storage_location_id"
                        }
                )
        }
)
@NoArgsConstructor(access = AccessLevel.PROTECTED)

//특정 LOT가 특정 보관 위치에 어떤 상태로 몇 개 존재하는지 관리하는 엔티티.
public class InventoryBalance {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "inventory_lot_id", nullable = false)
    private InventoryLot inventoryLot; // 상품의 생산분 및 유통기한 식별

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "storage_location_id", nullable = false)
    private StorageLocation storageLocation; // 실제 보관 위치 식별

    @Column(name = "available_quantity", nullable = false)
    private int availableQuantity; // 가용 재고 수량

    @Column(name = "allocated_quantity", nullable = false)
    private int allocatedQuantity; // 	출고를 위해 확보한 재고 수량

    @Column(name = "quarantined_quantity", nullable = false)
    private int quarantinedQuantity; // 품질 등의 이유로 격리한 수량

    @Version // 낙관적 락
    @Column(nullable = false)
    private Long version; // 동시 수정 충돌 감지

    @Builder
    private InventoryBalance(
            InventoryLot inventoryLot,
            StorageLocation storageLocation
    ) {
        this.inventoryLot = inventoryLot;
        this.storageLocation = storageLocation;
    }

    public void increaseAvailable(int quantity) {
        requirePositive(quantity);

//        오버플로우 검사
        this.availableQuantity = Math.addExact(this.availableQuantity, quantity);
    }

    public void increaseQuarantined(int quantity) {
        if (quantity <= 0) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        this.quarantinedQuantity = Math.addExact(this.quarantinedQuantity, quantity);
    }


    public void decreaseAvailable(int quantity) {
        requirePositive(quantity);

        if (this.availableQuantity < quantity) {
            throw new ApiException(ErrorCode.INVALID_STATE);
        }

        this.availableQuantity -= quantity;
    }

    // 할당
    public void allocate(int quantity) {
        int newAllocated = Math.addExact(this.allocatedQuantity, quantity);
        decreaseAvailable(quantity);
        this.allocatedQuantity = newAllocated;
    }

    // 할당 해제
    public void releaseAllocation(int quantity) {
        int newAvailable = Math.addExact(this.availableQuantity, quantity);
        decreaseAllocated(quantity);
        this.availableQuantity = newAvailable;
    }

    // 출고 확정, 할당 수량을 내보내고 덜 나간 수량은 가용 수량으로 되돌린다.
    public void ship(int allocatedQuantity, int shippedQuantity) {
        if (shippedQuantity < 0 || shippedQuantity > allocatedQuantity) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }
        int newAvailable = Math.addExact(this.availableQuantity, allocatedQuantity - shippedQuantity);
        decreaseAllocated(allocatedQuantity);
        this.availableQuantity = newAvailable;
    }

    // 할당 수량 차감
    private void decreaseAllocated(int quantity) {
        requirePositive(quantity);

        if (this.allocatedQuantity < quantity) {
            throw new ApiException(ErrorCode.INVALID_STATE);
        }

        this.allocatedQuantity -= quantity;
    }

    private static void requirePositive(int quantity) {
        if (quantity <= 0) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }
    }

    // 가용 수량 격리와 격리 수량 차감
    public void quarantineAvailable(int quantity) {
        if (quantity <= 0) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }
        if (availableQuantity < quantity) {
            throw new ApiException(ErrorCode.INVALID_STATE, "격리할 가용 재고가 부족합니다");
        }

        availableQuantity -= quantity;
        quarantinedQuantity = Math.addExact(quarantinedQuantity, quantity);
    }

    public void decreaseQuarantined(int quantity) {
        if (quantity <= 0) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }
        if (quarantinedQuantity < quantity) {
            throw new ApiException(ErrorCode.INVALID_STATE, "폐기할 격리 재고가 부족합니다");
        }

        quarantinedQuantity -= quantity;
    }
}
