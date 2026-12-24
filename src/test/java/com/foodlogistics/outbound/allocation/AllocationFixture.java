package com.foodlogistics.outbound.allocation;

import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.outbound.outboundOrder.OutboundLine;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import jakarta.persistence.EntityManager;

// 재고 행을 만들지 않고 id만으로 Allocation을 만드는 테스트 도우미. 테스트 H2는 외래키 검사를 끄고 있어서 저장된다.
public final class AllocationFixture {
    private AllocationFixture() {
    }

    public static Allocation create(EntityManager em, OutboundOrder order, OutboundLine line,
                                    long balanceId, long lotId, int quantity) {
        return Allocation.create(order, line,
                em.getReference(InventoryBalance.class, balanceId),
                em.getReference(InventoryLot.class, lotId), quantity);
    }

    public static Allocation create(EntityManager em, OutboundOrder order, OutboundLine line, int quantity) {
        return create(em, order, line, 1L, 1L, quantity);
    }
}
