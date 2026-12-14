package com.foodlogistics.inventory.domain;

import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import jakarta.persistence.*;
import lombok.Getter;

@Entity
@Getter

// StorageLocation.code는 warehouse_id와 묶어서 복합 UNIQUE
// 창고 Id와 위치코드를 한 쌍으로 구분해야하기때문
@Table(
        name = "storage_location",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_storage_location_warehouse_code",
                columnNames = {"warehouse_id", "code"}
        )
)
public class StorageLocation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id; //	보관위치의 DB 식별자

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "warehouse_id", nullable = false)
    private Warehouse warehouse;

    @Column(nullable = false)
    private String code;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, name = "storage_type")
    private StorageType storageType;

    @Column(nullable = false)
    private int capacity;

    @Column(nullable = false, name = "used_capacity")
    private int usedCapacity;

    @Column(nullable = false)
    private boolean active;

}
