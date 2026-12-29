package com.foodlogistics.outbound.allocation;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransaction;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransactionType;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 실제 재고 어댑터: 수량 이동, 거래 이력, 조직 격리, 트랜잭션 계약
@SpringBootTest
class InventoryAllocationStockAdapterIntegrationTest {

    private static final long NO_ORDER = 900L;

    @Autowired InventoryAllocationStockAdapter adapter;
    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;

    private record Fixture(long org, long otherOrg, long user, long product, long otherProduct,
                           long balance, long emptyBalance, long otherBalance) { }

    // 가용 10인 재고와 가용 0인 재고, 다른 조직 재고를 만든다.
    private Fixture fixture() {
        return tx.execute(status -> {
            String suffix = UUID.randomUUID().toString();
            Organization org = save(new Organization("Allocation " + suffix));
            Organization other = save(new Organization("Foreign allocation " + suffix));
            User user = save(new User(null, suffix + "-u", "unused-test-hash", "Tester", org, UserStatus.ACTIVE));
            Warehouse warehouse = save(Warehouse.builder().organization(org).code("W").name("Test").build());
            Warehouse foreignWarehouse = save(Warehouse.builder().organization(other).code("W").name("Foreign").build());
            StorageLocation location = save(StorageLocation.builder().warehouse(warehouse).code("LOC-A")
                    .storageType(StorageType.CHILLED).capacity(1000).build());
            StorageLocation foreignLocation = save(StorageLocation.builder().warehouse(foreignWarehouse).code("LOC-F")
                    .storageType(StorageType.CHILLED).capacity(1000).build());

            Product product = save(Product.builder().organization(org).sku("P").name("P")
                    .storageType(StorageType.CHILLED).minShippableDays(3).build());
            Product otherProduct = save(Product.builder().organization(other).sku("P").name("P")
                    .storageType(StorageType.CHILLED).build());
            LocalDate today = LocalDate.now();
            InventoryLot lot = save(new InventoryLot(product, "L1", today, today.plusDays(30)));
            InventoryLot emptyLot = save(new InventoryLot(product, "L2", today, today.plusDays(60)));
            InventoryLot foreignLot = save(new InventoryLot(otherProduct, "LF", today, today.plusDays(30)));

            return new Fixture(org.getId(), other.getId(), user.getId(), product.getId(), otherProduct.getId(),
                    balance(lot, location, 10), balance(emptyLot, location, 0), balance(foreignLot, foreignLocation, 10));
        });
    }

    private long balance(InventoryLot lot, StorageLocation location, int available) {
        InventoryBalance balance = InventoryBalance.builder().inventoryLot(lot).storageLocation(location).build();
        if (available > 0) {
            balance.increaseAvailable(available);
        }
        return save(balance).getId();
    }

    private <T> T save(T entity) {
        em.persist(entity);
        return entity;
    }

    private InventoryBalance read(long balanceId) {
        return tx.execute(status -> em.find(InventoryBalance.class, balanceId));
    }

    private List<InventoryTransaction> history(long balanceId) {
        return tx.execute(status -> em.createQuery(
                        "select t from InventoryTransaction t where t.inventoryBalance.id = :id order by t.id",
                        InventoryTransaction.class)
                .setParameter("id", balanceId).getResultList());
    }

    @Test
    void 후보_조회는_가용_재고가_있는_것만_돌려주고_상품_정책값을_함께_준다() {
        Fixture f = fixture();

        AllocationStockPort.StockCandidates result = tx.execute(status ->
                adapter.getCandidatesForUpdate(f.org(), f.product()));

        assertThat(result.minShippableDays()).isEqualTo(3);
        assertThat(result.candidates()).hasSize(1);
        FefoAllocator.Candidate candidate = result.candidates().getFirst();
        assertThat(candidate.inventoryBalanceId()).isEqualTo(f.balance());
        assertThat(candidate.shippableQty()).isEqualTo(10);
        assertThat(candidate.expirationDate()).isEqualTo(LocalDate.now().plusDays(30));
    }

    @Test
    void 다른_조직의_상품은_후보로_조회되지_않는다() {
        Fixture f = fixture();

        assertThatThrownBy(() -> tx.execute(status -> adapter.getCandidatesForUpdate(f.org(), f.otherProduct())))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    void 할당하면_수량이_옮겨지고_할당_거래_이력이_남는다() {
        Fixture f = fixture();

        tx.executeWithoutResult(status -> adapter.allocate(f.org(), f.user(), NO_ORDER, f.balance(), 7));

        InventoryBalance balance = read(f.balance());
        assertThat(balance.getAvailableQuantity()).isEqualTo(3);
        assertThat(balance.getAllocatedQuantity()).isEqualTo(7);
        List<InventoryTransaction> history = history(f.balance());
        assertThat(history).hasSize(1);
        InventoryTransaction record = history.getFirst();
        assertThat(record.getType()).isEqualTo(InventoryTransactionType.ALLOCATION);
        assertThat(record.getAvailableDelta()).isEqualTo(-7);
        assertThat(record.getAllocatedDelta()).isEqualTo(7);
        assertThat(record.getReferenceType()).isEqualTo("OUTBOUND_ORDER");
        assertThat(record.getReferenceId()).isEqualTo(NO_ORDER);
    }

    @Test
    void 해제하면_수량이_되돌아오고_해제_거래_이력이_남는다() {
        Fixture f = fixture();
        tx.executeWithoutResult(status -> adapter.allocate(f.org(), f.user(), NO_ORDER, f.balance(), 7));

        tx.executeWithoutResult(status -> adapter.release(f.org(), f.user(), NO_ORDER, f.balance(), 7));

        InventoryBalance balance = read(f.balance());
        assertThat(balance.getAvailableQuantity()).isEqualTo(10);
        assertThat(balance.getAllocatedQuantity()).isZero();
        assertThat(history(f.balance())).extracting(InventoryTransaction::getType)
                .containsExactly(InventoryTransactionType.ALLOCATION, InventoryTransactionType.RELEASE);
    }

    @Test
    void 거래_이력의_증감_합계가_재고_수량_변화와_일치한다() {
        Fixture f = fixture();

        tx.executeWithoutResult(status -> adapter.allocate(f.org(), f.user(), NO_ORDER, f.balance(), 6));
        tx.executeWithoutResult(status -> adapter.allocate(f.org(), f.user(), NO_ORDER + 1, f.balance(), 3));
        tx.executeWithoutResult(status -> adapter.release(f.org(), f.user(), NO_ORDER, f.balance(), 4));

        InventoryBalance balance = read(f.balance());
        List<InventoryTransaction> history = history(f.balance());
        assertThat(10 + history.stream().mapToInt(InventoryTransaction::getAvailableDelta).sum())
                .isEqualTo(balance.getAvailableQuantity());
        assertThat(history.stream().mapToInt(InventoryTransaction::getAllocatedDelta).sum())
                .isEqualTo(balance.getAllocatedQuantity());
    }

    @Test
    void 가용_수량을_넘기면_예외가_나고_수량과_이력이_그대로다() {
        Fixture f = fixture();

        assertThatThrownBy(() -> tx.executeWithoutResult(status ->
                adapter.allocate(f.org(), f.user(), NO_ORDER, f.balance(), 11)))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_STATE));

        InventoryBalance balance = read(f.balance());
        assertThat(balance.getAvailableQuantity()).isEqualTo(10);
        assertThat(balance.getAllocatedQuantity()).isZero();
        assertThat(history(f.balance())).isEmpty();
    }

    @Test
    void 다른_조직의_재고는_할당하거나_해제할_수_없다() {
        Fixture f = fixture();

        assertThatThrownBy(() -> tx.executeWithoutResult(status ->
                adapter.allocate(f.org(), f.user(), NO_ORDER, f.otherBalance(), 1)))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
        assertThatThrownBy(() -> tx.executeWithoutResult(status ->
                adapter.release(f.org(), f.user(), NO_ORDER, f.otherBalance(), 1)))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));

        assertThat(read(f.otherBalance()).getAvailableQuantity()).isEqualTo(10);
        assertThat(history(f.otherBalance())).isEmpty();
    }

    @Test
    void 다른_조직의_처리자로는_할당할_수_없다() {
        Fixture f = fixture();
        Fixture foreign = fixture();

        assertThatThrownBy(() -> tx.executeWithoutResult(status ->
                adapter.allocate(f.org(), foreign.user(), NO_ORDER, f.balance(), 1)))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));

        assertThat(read(f.balance()).getAvailableQuantity()).isEqualTo(10);
    }

    @Test
    void 트랜잭션_밖에서_재고를_바꾸거나_잠그려_하면_거부한다() {
        Fixture f = fixture();

        assertThatThrownBy(() -> adapter.getCandidatesForUpdate(f.org(), f.product()))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> adapter.allocate(f.org(), f.user(), NO_ORDER, f.balance(), 1))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThat(read(f.balance()).getAllocatedQuantity()).isZero();
    }

    @Test
    void 창고와_위치는_같은_조직_재고만_돌려준다() {
        Fixture f = fixture();

        Map<Long, AllocationStockPort.StockLocation> locations = tx.execute(status ->
                adapter.getLocations(f.org(), List.of(f.balance(), f.otherBalance())));

        assertThat(locations).containsOnlyKeys(f.balance());
        assertThat(locations.get(f.balance()).locationCode()).isEqualTo("LOC-A");
        assertThat(locations.get(f.balance()).warehouseName()).isNotBlank();
    }

    @Test
    void LOT_유통기한은_같은_조직의_LOT만_돌려준다() {
        Fixture f = fixture();
        List<Long> lotIds = tx.execute(status -> List.of(
                em.find(InventoryBalance.class, f.balance()).getInventoryLot().getId(),
                em.find(InventoryBalance.class, f.otherBalance()).getInventoryLot().getId()));

        Map<Long, LocalDate> expirations = tx.execute(status -> adapter.getLotExpirations(f.org(), lotIds));

        assertThat(expirations).containsOnlyKeys(lotIds.getFirst());
        assertThat(expirations.get(lotIds.getFirst())).isEqualTo(LocalDate.now().plusDays(30));
        Map<Long, LocalDate> empty = tx.execute(status -> adapter.getLotExpirations(f.org(), List.of()));
        assertThat(empty).isEmpty();
    }

    @Test
    void LOT_번호는_같은_조직의_LOT만_돌려준다() {
        Fixture f = fixture();
        List<Long> lotIds = tx.execute(status -> List.of(
                em.find(InventoryBalance.class, f.balance()).getInventoryLot().getId(),
                em.find(InventoryBalance.class, f.otherBalance()).getInventoryLot().getId()));
        String expected = tx.execute(status ->
                em.find(InventoryBalance.class, f.balance()).getInventoryLot().getLotNumber());

        Map<Long, String> numbers = tx.execute(status -> adapter.getLotNumbers(f.org(), lotIds));

        assertThat(numbers).containsOnlyKeys(lotIds.getFirst());
        assertThat(numbers.get(lotIds.getFirst())).isEqualTo(expected);
        Map<Long, String> empty = tx.execute(status -> adapter.getLotNumbers(f.org(), List.of()));
        assertThat(empty).isEmpty();
    }

    @Test
    void 잠금_없는_후보_조회는_잠금_조회와_같은_후보와_정책값을_준다() {
        Fixture f = fixture();

        AllocationStockPort.StockCandidates locked = tx.execute(status ->
                adapter.getCandidatesForUpdate(f.org(), f.product()));
        // 트랜잭션 없이도 호출할 수 있다.
        AllocationStockPort.StockCandidates unlocked = adapter.getCandidates(f.org(), f.product());

        assertThat(unlocked).isEqualTo(locked);
        assertThat(unlocked.candidates()).extracting(FefoAllocator.Candidate::inventoryBalanceId)
                .containsExactly(f.balance());
    }

    @Test
    void 잠금_없는_후보_조회도_다른_조직의_상품은_거부한다() {
        Fixture f = fixture();

        assertThatThrownBy(() -> adapter.getCandidates(f.org(), f.otherProduct()))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    void 비활성_위치의_재고는_후보에서_뺀다() {
        Fixture f = fixture();
        tx.executeWithoutResult(status -> em.find(InventoryBalance.class, f.balance())
                .getStorageLocation().changeStatus(InventoryStatus.INACTIVE));

        assertThat(candidatesOf(f)).isEmpty();
    }

    @Test
    void 삭제한_창고의_재고는_후보에서_뺀다() {
        Fixture f = fixture();
        tx.executeWithoutResult(status -> em.find(InventoryBalance.class, f.balance())
                .getStorageLocation().getWarehouse().changeStatus(InventoryStatus.DELETED));

        assertThat(candidatesOf(f)).isEmpty();
    }

    @Test
    void 삭제한_상품의_재고는_후보에서_뺀다() {
        Fixture f = fixture();
        tx.executeWithoutResult(status -> em.createQuery(
                        "update Product p set p.status = :status where p.id = :id")
                .setParameter("status", InventoryStatus.DELETED).setParameter("id", f.product()).executeUpdate());

        assertThat(candidatesOf(f)).isEmpty();
    }

    private List<FefoAllocator.Candidate> candidatesOf(Fixture f) {
        return tx.execute(status -> adapter.getCandidatesForUpdate(f.org(), f.product())).candidates();
    }
}
