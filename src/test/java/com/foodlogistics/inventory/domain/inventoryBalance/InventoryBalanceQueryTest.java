package com.foodlogistics.inventory.domain.inventoryBalance;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.inventoryBalance.dto.InventoryBalanceResponse.ListItem;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@Transactional
class InventoryBalanceQueryTest {
    private static final LocalDate EXPIRY = LocalDate.of(2035, 1, 1);
    @Autowired EntityManager em;
    @Autowired InventoryBalanceRepository repository;
    @Autowired InventoryBalanceService service;

    private <T> T persist(T entity) {
        em.persist(entity);
        return entity;
    }

    private InventoryBalance stock(Organization owner, String key) {
        var product = persist(Product.builder().organization(owner).sku("SKU" + key)
                .name("상품" + key).storageType(StorageType.AMBIENT).build());
        var lot = persist(new InventoryLot(product, "LOT" + key, EXPIRY.minusYears(1), EXPIRY));
        var warehouse = persist(Warehouse.builder().organization(owner).code("W" + key)
                .name("창고" + key).build());
        var location = persist(StorageLocation.builder().warehouse(warehouse).code("L" + key)
                .capacity(100).storageType(StorageType.AMBIENT).build());
        var balance = pair(lot, location);
        balance.increaseAvailable(7);
        return persist(balance);
    }

    private InventoryBalance pair(InventoryLot lot, StorageLocation location) {
        return InventoryBalance.builder().inventoryLot(lot).storageLocation(location).build();
    }

    private void flushAndClear() {
        em.flush();
        em.clear();
    }

    @Test
    void 한쪽만_같으면_허용하고_동일_LOT와_위치의_중복만_거절한다() {
        var org = persist(new Organization("조직A"));
        var a = stock(org, "A");
        var b = stock(org, "B");
        persist(pair(a.getInventoryLot(), b.getStorageLocation()));
        persist(pair(b.getInventoryLot(), a.getStorageLocation()));
        em.flush();
        var duplicate = pair(a.getInventoryLot(), a.getStorageLocation());
        var error = assertThrows(DataIntegrityViolationException.class, () -> repository.saveAndFlush(duplicate));
        assertThat(error.getMostSpecificCause().getMessage()).containsIgnoringCase("uk_inventory_balance_lot_location");
    }

    @Test
    void 상품과_창고가_모두_같은_조직인_재고만_조회한다() {
        var a = persist(new Organization("조직A"));
        var b = persist(new Organization("조직B"));
        var first = stock(a, "A");
        var second = stock(b, "B");
        persist(pair(first.getInventoryLot(), second.getStorageLocation()));
        persist(pair(second.getInventoryLot(), first.getStorageLocation()));
        flushAndClear();
        assertThat(service.getInventoryBalances(a.getId(), 0, null).content())
                .extracting(ListItem::id).containsExactly(first.getId());
        assertThat(service.getInventoryBalances(b.getId(), 0, null).content())
                .extracting(ListItem::id).containsExactly(second.getId());
    }

    @Test
    void 페이지별_ID순서와_조직별_합계와_DTO_전체_필드를_검증한다() {
        var org = persist(new Organization("조직A"));
        var other = stock(persist(new Organization("조직B")), "B");
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 21; i++) {
            var row = stock(org, String.valueOf(i));
            ids.add(row.getId());
            if (i == 0) {
                persist(pair(row.getInventoryLot(), other.getStorageLocation()));
                persist(pair(other.getInventoryLot(), row.getStorageLocation()));
            }
        }
        em.flush();
        em.createQuery("update InventoryBalance b set b.allocatedQuantity=2, b.quarantinedQuantity=3 where b.id=:id")
                .setParameter("id", ids.get(0)).executeUpdate();
        em.clear();
        var first = service.getInventoryBalances(org.getId(), 0, null);
        assertThat(first.page()).isZero();
        assertThat(first.size()).isEqualTo(20);
        assertThat(first.totalElements()).isEqualTo(21);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(first.content()).extracting(ListItem::id).containsExactlyElementsOf(ids.subList(0, 20));
        assertThat(first.content().get(0)).isEqualTo(new ListItem(ids.get(0), "SKU0", "상품0",
                "LOT0", EXPIRY, "창고0", "L0", 7, 2, 3, 12L));
        var last = service.getInventoryBalances(org.getId(), 1, null);
        assertThat(last.page()).isEqualTo(1);
        assertThat(last.content()).extracting(ListItem::id).containsExactly(ids.get(20));
        assertThat(service.getInventoryBalances(org.getId(), 2, null).content()).isEmpty();
    }

    @Test
    void 음수_페이지를_거절한다() {
        var org = persist(new Organization("조직A"));
        var error = assertThrows(ApiException.class, () -> service.getInventoryBalances(org.getId(), -1, null));
        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.INVALID_REQUEST);
    }

    @Test
    void 서로_다른_연관객체_20건을_DTO로_변환할_때_목록과_건수_SQL만_실행한다() {
        var org = persist(new Organization("조직A"));
        for (int i = 0; i < 21; i++) {
            stock(org, String.valueOf(i));
        }
        flushAndClear();
        var stats = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        long before = stats.getPrepareStatementCount();
        var page = service.getInventoryBalances(org.getId(), 0, null);
        assertThat(page.content()).hasSize(20);
        assertThat(page.totalElements()).isEqualTo(21);
        assertThat(stats.getPrepareStatementCount() - before).isEqualTo(2);
    }

    @Test
    void 잘못된_상태는_MVC_바인딩에서_400을_반환한다(@Autowired WebApplicationContext context) throws Exception {
        MockMvcBuilders.webAppContextSetup(context).build()
                .perform(get("/api/inventory").param("status", "UNKNOWN"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 격리_목록과_건수는_같은_조직의_격리량이_양수인_행만_포함한다() {
        var org = persist(new Organization("조직A"));
        var foreign = stock(persist(new Organization("조직B")), "B");
        var normal = stock(org, "normal");
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 21; i++) {
            var row = stock(org, String.valueOf(i));
            ids.add(row.getId());
            if (i == 0) {
                persist(pair(row.getInventoryLot(), foreign.getStorageLocation()));
                persist(pair(foreign.getInventoryLot(), row.getStorageLocation()));
            }
        }
        em.flush();
        em.createQuery("update InventoryBalance b set b.quarantinedQuantity=1 where b.id in :ids")
                .setParameter("ids", ids).executeUpdate();
        em.createQuery("update InventoryBalance b set b.quarantinedQuantity=2 where b.inventoryLot=:lot or b.storageLocation=:location")
                .setParameter("lot", foreign.getInventoryLot())
                .setParameter("location", foreign.getStorageLocation()).executeUpdate();
        em.createQuery("update InventoryBalance b set b.allocatedQuantity=3 where b.id=:id")
                .setParameter("id", ids.get(0)).executeUpdate();
        em.createQuery("update InventoryBalance b set b.availableQuantity=0 where b.id=:id")
                .setParameter("id", ids.get(1)).executeUpdate();
        em.clear();

        var stats = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        long before = stats.getPrepareStatementCount();
        var first = service.getInventoryBalances(org.getId(), 0, InventoryBalanceFilter.QUARANTINED);
        assertThat(stats.getPrepareStatementCount() - before).isEqualTo(2);
        assertThat(first.totalElements()).isEqualTo(21);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(first.size()).isEqualTo(20);
        assertThat(first.content()).extracting(ListItem::id).containsExactlyElementsOf(ids.subList(0, 20));
        assertThat(first.content()).allMatch(row -> row.quarantinedQuantity() > 0);
        assertThat(first.content().get(0)).isEqualTo(new ListItem(ids.get(0), "SKU0", "상품0",
                "LOT0", EXPIRY, "창고0", "L0", 7, 3, 1, 11L));
        assertThat(first.content().get(1)).isEqualTo(new ListItem(ids.get(1), "SKU1", "상품1",
                "LOT1", EXPIRY, "창고1", "L1", 0, 0, 1, 1L));
        var last = service.getInventoryBalances(org.getId(), 1, InventoryBalanceFilter.QUARANTINED);
        assertThat(last.content()).extracting(ListItem::id).containsExactly(ids.get(20));
        assertThat(last.totalElements()).isEqualTo(21);
        var all = service.getInventoryBalances(org.getId(), 0, null);
        assertThat(all.totalElements()).isEqualTo(22);
        assertThat(all.content().get(0).id()).isEqualTo(normal.getId());
    }
}
