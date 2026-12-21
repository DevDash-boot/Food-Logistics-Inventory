package com.foodlogistics.outbound.allocation;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import com.foodlogistics.outbound.lotRecall.LotRecall;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 실제 재고로 출고 가능 수량을 구하는 어댑터. 만료·기준 미달·할당분·리콜 LOT를 뺀 값이고 실제 할당과 같은 규칙인지 확인한다. (#6)
// 트랜잭션을 커밋하는 통합 테스트이며 조직마다 새 데이터를 만들어 서로 간섭하지 않는다.
@SpringBootTest
class InventoryShippableStockAdapterIntegrationTest {

    private static final LocalDate BASE = LocalDate.now();

    @Autowired InventoryShippableStockAdapter shippable;
    @Autowired InventoryAllocationStockAdapter allocationAdapter;
    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;

    // 조직 하나, 상품 하나, 창고 위치 하나. LOT는 테스트가 추가한다.
    private record Fixture(long org, long user, long product, long location) { }

    private Fixture fixture(int minShippableDays) {
        return tx.execute(status -> {
            String suffix = UUID.randomUUID().toString();
            Organization org = save(new Organization("Shippable " + suffix));
            User user = save(new User(null, suffix + "-u", "unused-test-hash", "Tester", org, UserStatus.ACTIVE));
            Warehouse warehouse = save(Warehouse.builder().organization(org).code("W").name("Test").build());
            StorageLocation location = save(StorageLocation.builder().warehouse(warehouse).code("LOC-A")
                    .storageType(StorageType.CHILLED).capacity(10000).build());
            Product product = save(Product.builder().organization(org).sku("P").name("P")
                    .storageType(StorageType.CHILLED).minShippableDays(minShippableDays).build());
            return new Fixture(org.getId(), user.getId(), product.getId(), location.getId());
        });
    }

    // 유통기한이 오늘 + days인 LOT에 가용 수량 qty를 적치하고 balance id를 돌려준다.
    private long lot(Fixture f, String number, int days, int qty) {
        return tx.execute(status -> {
            Product product = em.find(Product.class, f.product());
            StorageLocation location = em.find(StorageLocation.class, f.location());
            InventoryLot lot = save(new InventoryLot(product, number, BASE.minusDays(10), BASE.plusDays(days)));
            InventoryBalance balance = InventoryBalance.builder().inventoryLot(lot).storageLocation(location).build();
            if (qty > 0) {
                balance.increaseAvailable(qty);
            }
            return save(balance).getId();
        });
    }

    private <T> T save(T entity) {
        em.persist(entity);
        return entity;
    }

    private int quantity(Fixture f, LocalDate baseDate) {
        Map<Long, Integer> result = shippable.getShippableQuantities(f.org(), List.of(f.product()), baseDate);
        return result.get(f.product());
    }

    @Test
    void 기준과_같은_잔여_일수는_포함하고_하루_모자라면_제외한다() {
        Fixture f = fixture(3);
        lot(f, "EQ", 3, 10);      // 남은 일수 3, 기준과 같음
        lot(f, "SHORT", 2, 20);   // 하루 모자람
        lot(f, "FAR", 30, 5);

        assertThat(quantity(f, BASE)).isEqualTo(15);
    }

    @Test
    void 최소_잔여_일수가_0이면_유통기한_당일은_포함하고_만료일_다음날은_제외한다() {
        Fixture f = fixture(0);
        lot(f, "TODAY", 0, 10);
        lot(f, "EXPIRED", -1, 20);

        assertThat(quantity(f, BASE)).isEqualTo(10);
    }

    @Test
    void 기준일이_뒤로_가면_그_기준으로_다시_판정한다() {
        Fixture f = fixture(1);
        lot(f, "L10", 10, 10);
        lot(f, "L30", 30, 5);

        assertThat(quantity(f, BASE)).isEqualTo(15);
        // 오늘은 유효해도 출고 요청일이 20일 뒤면 L10은 만료다.
        assertThat(quantity(f, BASE.plusDays(20))).isEqualTo(5);
        assertThat(quantity(f, BASE.plusDays(29))).isEqualTo(5);
        assertThat(quantity(f, BASE.plusDays(30))).isZero();
    }

    @Test
    void 이미_할당한_수량은_출고_가능_수량에서_빠진다() {
        Fixture f = fixture(1);
        long balance = lot(f, "L1", 30, 10);

        tx.executeWithoutResult(status -> allocationAdapter.allocate(f.org(), f.user(), 900L, balance, 4));

        assertThat(quantity(f, BASE)).isEqualTo(6);
        // 해제하면 다시 가용으로 돌아온다.
        tx.executeWithoutResult(status -> allocationAdapter.release(f.org(), f.user(), 900L, balance, 4));
        assertThat(quantity(f, BASE)).isEqualTo(10);
    }

    @Test
    void 리콜_중인_LOT는_빼고_리콜을_해제하면_다시_포함한다() {
        Fixture f = fixture(1);
        long recalledBalance = lot(f, "RECALLED", 30, 10);
        lot(f, "OK", 40, 7);
        Long recallId = tx.execute(status -> {
            InventoryBalance balance = em.find(InventoryBalance.class, recalledBalance);
            Organization org = em.find(Organization.class, f.org());
            LotRecall recall = LotRecall.create(org, balance.getInventoryLot(), "테스트 리콜");
            em.persist(recall);
            return recall.getId();
        });

        assertThat(quantity(f, BASE)).isEqualTo(7);

        tx.executeWithoutResult(status -> em.find(LotRecall.class, recallId).release());
        assertThat(quantity(f, BASE)).isEqualTo(17);
    }

    @Test
    void 가용_수량이_0인_재고와_재고가_없는_상품은_0이다() {
        Fixture f = fixture(1);
        lot(f, "EMPTY", 30, 0);
        Fixture none = fixture(1);

        assertThat(quantity(f, BASE)).isZero();
        assertThat(quantity(none, BASE)).isZero();
    }

    @Test
    void 여러_상품을_한_번에_조회하고_후보가_없는_상품도_키가_있다() {
        Fixture f = fixture(1);
        lot(f, "L1", 30, 10);
        Long emptyProduct = tx.execute(status -> {
            Organization org = em.find(Organization.class, f.org());
            return save(Product.builder().organization(org).sku("E").name("E")
                    .storageType(StorageType.CHILLED).build()).getId();
        });

        Map<Long, Integer> result = shippable.getShippableQuantities(f.org(), List.of(f.product(), emptyProduct), BASE);

        assertThat(result).containsEntry(f.product(), 10).containsEntry(emptyProduct, 0);
    }

    @Test
    void 다른_조직의_상품은_조회할_수_없다() {
        Fixture f = fixture(1);
        Fixture foreign = fixture(1);
        lot(foreign, "L1", 30, 10);

        assertThatThrownBy(() -> shippable.getShippableQuantities(f.org(), List.of(foreign.product()), BASE))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    void 출고_가능_수량_조회와_실제_할당_가능_수량이_같다() {
        Fixture f = fixture(3);
        lot(f, "A", 2, 20);    // 기준 미달
        lot(f, "B", 3, 10);
        lot(f, "C", 40, 15);
        lot(f, "D", -2, 30);   // 만료
        int shippableQuantity = quantity(f, BASE);

        AllocationStockPort.StockCandidates candidates = allocationAdapter.getCandidates(f.org(), f.product());
        FefoAllocator.Result result = new FefoAllocator().allocate(shippableQuantity + 100,
                candidates.candidates(), BASE, candidates.minShippableDays());

        assertThat(shippableQuantity).isEqualTo(25);
        assertThat(result.picks().stream().mapToInt(FefoAllocator.Pick::quantity).sum()).isEqualTo(shippableQuantity);
        assertThat(result.shortage()).isEqualTo(100);
    }
}
