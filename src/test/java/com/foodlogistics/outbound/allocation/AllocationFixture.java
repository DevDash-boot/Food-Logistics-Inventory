package com.foodlogistics.outbound.allocation;

import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import com.foodlogistics.outbound.outboundOrder.OutboundLine;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import jakarta.persistence.EntityManager;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

// 할당 과정을 거치지 않고 Allocation을 만드는 테스트 도우미
public final class AllocationFixture {
    private AllocationFixture() {
    }

    // 이미 있는 재고 번호로 만드는 할당
    public static Allocation create(EntityManager em, OutboundOrder order, OutboundLine line,
                                    long balanceId, long lotId, int quantity) {
        return Allocation.create(order, line,
                em.getReference(InventoryBalance.class, balanceId),
                em.getReference(InventoryLot.class, lotId), quantity);
    }

    // 창고·위치·LOT·재고까지 새로 저장하는 할당
    public static Allocation create(EntityManager em, OutboundOrder order, OutboundLine line, int quantity) {
        String code = UUID.randomUUID().toString().substring(0, 8);
        LocalDate expirationDate = order.getRequestedDate().toLocalDate().plusDays(30);
        Warehouse warehouse = Warehouse.builder().organization(order.getOrganization()).code(code).name("테스트 창고").build();
        StorageLocation location = StorageLocation.builder().warehouse(warehouse).code(code)
                .storageType(StorageType.CHILLED).capacity(1000).build();
        InventoryLot lot = new InventoryLot(line.getProduct(), code, expirationDate.minusMonths(1), expirationDate);
        InventoryBalance balance = InventoryBalance.builder().inventoryLot(lot).storageLocation(location).build();
        List.of(warehouse, location, lot, balance).forEach(em::persist);
        return Allocation.create(order, line, balance, lot, quantity);
    }
}
