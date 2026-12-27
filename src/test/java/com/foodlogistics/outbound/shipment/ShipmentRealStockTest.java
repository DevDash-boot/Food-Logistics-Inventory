package com.foodlogistics.outbound.shipment;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransaction;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransactionType;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 실제 재고 어댑터가 출고 확정 때 수량을 차감하고 거래 이력을 남기는지 확인한다. (#10)
@SpringBootTest
@Transactional
class ShipmentRealStockTest {

    private static final LocalDate EXPIRATION = LocalDate.of(2030, 3, 1);
    private static final Long ORDER_ID = 777L;

    @Autowired ShipmentStockPort shipmentStockPort;
    @Autowired EntityManager em;

    private Organization org;
    private User user;
    private InventoryBalance balance;

    @BeforeEach
    void setUp() {
        String suffix = UUID.randomUUID().toString();
        org = persist(new Organization("Ship " + suffix));
        user = persist(new User(null, suffix + "-u", "unused-test-hash", "Tester", org, UserStatus.ACTIVE));
        Warehouse warehouse = persist(Warehouse.builder().organization(org).code("W").name("Test").build());
        StorageLocation location = persist(StorageLocation.builder().warehouse(warehouse).code("LOC")
                .storageType(StorageType.CHILLED).capacity(100000).build());
        Product product = persist(Product.builder().organization(org).sku("P").name("P")
                .storageType(StorageType.CHILLED).build());
        InventoryLot lot = persist(new InventoryLot(product, "L1", EXPIRATION.minusMonths(2), EXPIRATION));
        balance = InventoryBalance.builder().inventoryLot(lot).storageLocation(location).build();
        balance.increaseAvailable(10);
        balance.allocate(7);
        location.increaseUsedCapacity(10);
        persist(balance);
    }

    private <T> T persist(T entity) {
        em.persist(entity);
        return entity;
    }

    private List<InventoryTransaction> history() {
        em.flush();
        return em.createQuery("select t from InventoryTransaction t where t.inventoryBalance.id = :id order by t.id",
                        InventoryTransaction.class)
                .setParameter("id", balance.getId()).getResultList();
    }

    @Test
    void LOT_정보는_실제_유통기한과_상품의_출고_기준_일수다() {
        ShipmentStockPort.LotInfo lot = shipmentStockPort.getLotForUpdate(org.getId(), balance.getId());

        assertThat(lot.expirationDate()).isEqualTo(EXPIRATION);
        assertThat(lot.minShippableDays()).isEqualTo(1);
    }

    @Test
    void 전부_출고하면_할당이_줄고_출고_이력_한_건이_남는다() {
        shipmentStockPort.ship(org.getId(), user.getId(), ORDER_ID, balance.getId(), 7, 7);

        assertThat(balance.getAllocatedQuantity()).isZero();
        assertThat(balance.getAvailableQuantity()).isEqualTo(3);
        List<InventoryTransaction> history = history();
        assertThat(history).hasSize(1);
        assertThat(history.get(0).getType()).isEqualTo(InventoryTransactionType.SHIPMENT);
        assertThat(history.get(0).getAllocatedDelta()).isEqualTo(-7);
        assertThat(history.get(0).getAvailableDelta()).isZero();
        assertThat(history.get(0).getReferenceId()).isEqualTo(ORDER_ID);
        assertThat(balance.getStorageLocation().getUsedCapacity()).isEqualTo(3);
    }

    @Test
    void 덜_나간_수량은_가용으로_되돌리고_해제_이력도_남긴다() {
        shipmentStockPort.ship(org.getId(), user.getId(), ORDER_ID, balance.getId(), 7, 5);

        assertThat(balance.getAllocatedQuantity()).isZero();
        assertThat(balance.getAvailableQuantity()).isEqualTo(5);
        List<InventoryTransaction> history = history();
        assertThat(history).extracting(InventoryTransaction::getType)
                .containsExactly(InventoryTransactionType.SHIPMENT, InventoryTransactionType.RELEASE);
        // 이력의 합계가 재고 변화와 같다.
        assertThat(history.stream().mapToInt(InventoryTransaction::getAllocatedDelta).sum()).isEqualTo(-7);
        assertThat(3 + history.stream().mapToInt(InventoryTransaction::getAvailableDelta).sum()).isEqualTo(5);
        assertThat(balance.getStorageLocation().getUsedCapacity()).isEqualTo(5);
    }

    @Test
    void 하나도_나가지_않으면_해제_이력만_남는다() {
        shipmentStockPort.ship(org.getId(), user.getId(), ORDER_ID, balance.getId(), 7, 0);

        assertThat(balance.getAvailableQuantity()).isEqualTo(10);
        assertThat(history()).extracting(InventoryTransaction::getType)
                .containsExactly(InventoryTransactionType.RELEASE);
        assertThat(balance.getStorageLocation().getUsedCapacity()).isEqualTo(10);
    }

    @Test
    void 할당보다_많이_출고하면_수량과_이력이_바뀌지_않는다() {
        assertThatThrownBy(() -> shipmentStockPort.ship(org.getId(), user.getId(), ORDER_ID, balance.getId(), 7, 8))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> shipmentStockPort.ship(org.getId(), user.getId(), ORDER_ID, balance.getId(), 8, 8))
                .isInstanceOf(ApiException.class);

        assertThat(balance.getAllocatedQuantity()).isEqualTo(7);
        assertThat(balance.getAvailableQuantity()).isEqualTo(3);
        assertThat(history()).isEmpty();
    }

    @Test
    void 다른_조직의_재고와_없는_재고는_NOT_FOUND다() {
        Organization other = persist(new Organization("Other " + UUID.randomUUID()));

        assertThatThrownBy(() -> shipmentStockPort.getLotForUpdate(other.getId(), balance.getId()))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
        assertThatThrownBy(() -> shipmentStockPort.ship(other.getId(), user.getId(), ORDER_ID, balance.getId(), 7, 7))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
        assertThatThrownBy(() -> shipmentStockPort.getLotForUpdate(org.getId(), Long.MAX_VALUE))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));

        assertThat(balance.getAllocatedQuantity()).isEqualTo(7);
    }

    @Test
    void 다른_조직의_처리자로는_출고할_수_없다() {
        Organization other = persist(new Organization("Other " + UUID.randomUUID()));
        User stranger = persist(new User(null, UUID.randomUUID() + "-u", "unused-test-hash", "Stranger", other, UserStatus.ACTIVE));

        assertThatThrownBy(() -> shipmentStockPort.ship(org.getId(), stranger.getId(), ORDER_ID, balance.getId(), 7, 7))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    }
}
