package com.foodlogistics.returnquality.returnorder;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.User;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransaction;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import jakarta.persistence.EntityManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.UUID;

final class ReturnShipmentFixture {

    private ReturnShipmentFixture() {
    }

    // 테스트용 출고 거래 이력을 저장한다.
    static void saveShipment(
            EntityManager em,
            TransactionTemplate tx,
            Long organizationId,
            Long userId,
            Long outboundId,
            Long productId,
            int quantity
    ) {
        tx.executeWithoutResult(status -> {
            String code = UUID.randomUUID().toString();

            Organization organization = em.getReference(Organization.class, organizationId);
            User user = em.getReference(User.class, userId);
            Product product = em.getReference(Product.class, productId);

            Warehouse warehouse = Warehouse.builder()
                    .organization(organization)
                    .code("TEST-WH-" + code)
                    .name("출고 테스트 창고")
                    .build();
            em.persist(warehouse);

            StorageLocation location = StorageLocation.builder()
                    .warehouse(warehouse)
                    .code("TEST-LOC-" + code)
                    .storageType(StorageType.CHILLED)
                    .capacity(10000)
                    .usedCapacity(0)
                    .build();
            em.persist(location);

            InventoryLot lot = InventoryLot.builder()
                    .product(product)
                    .lotNumber("TEST-LOT-" + code)
                    .manufacturedDate(LocalDate.now().minusDays(10))
                    .expirationDate(LocalDate.now().plusMonths(6))
                    .build();
            em.persist(lot);

            InventoryBalance balance = InventoryBalance.builder()
                    .inventoryLot(lot)
                    .storageLocation(location)
                    .build();
            em.persist(balance);

            em.persist(InventoryTransaction.shipment(
                    balance, quantity, outboundId, user
            ));
        });
    }
}