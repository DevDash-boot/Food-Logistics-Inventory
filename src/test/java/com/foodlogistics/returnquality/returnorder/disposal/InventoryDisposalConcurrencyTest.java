package com.foodlogistics.returnquality.disposal;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "spring.datasource.generate-unique-name=true")
class InventoryDisposalConcurrencyTest {

    @Autowired
    private EntityManager em;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private InventoryDisposalRequestService service;

    private record Fixture(
            Long organizationId,
            Long balanceId
    ) {}

    private <T> T persist(T entity) {
        em.persist(entity);
        return entity;
    }

    // 두 요청이 사용할 동일한 만료 재고를 준비한다.
    private Fixture createStock() {
        return Objects.requireNonNull(
                transactionTemplate.execute(status -> {
                    String key = UUID.randomUUID().toString();

                    var organization = persist(
                            new Organization("폐기 동시성 테스트 조직")
                    );

                    var product = persist(Product.builder()
                            .organization(organization)
                            .sku("DC-" + key)
                            .name("만료 테스트 상품")
                            .storageType(StorageType.AMBIENT)
                            .build());

                    var lot = persist(new InventoryLot(
                            product,
                            "LOT-" + key,
                            LocalDate.now().minusYears(1),
                            LocalDate.now().minusDays(1)
                    ));

                    var warehouse = persist(Warehouse.builder()
                            .organization(organization)
                            .code("W-" + key.substring(0, 8))
                            .name("동시성 테스트 창고")
                            .build());

                    var location = StorageLocation.builder()
                            .warehouse(warehouse)
                            .code("L-01")
                            .capacity(100)
                            .storageType(StorageType.AMBIENT)
                            .build();

                    location.increaseUsedCapacity(5);
                    persist(location);

                    var balance = InventoryBalance.builder()
                            .inventoryLot(lot)
                            .storageLocation(location)
                            .build();

                    balance.increaseAvailable(5);
                    persist(balance);

                    em.flush();

                    return new Fixture(
                            organization.getId(),
                            balance.getId()
                    );
                })
        );
    }

    @Test
    void 동시_폐기요청은_하나만_생성된다() throws Exception {
        var fixture = createStock();

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        ExecutorService executor = Executors.newFixedThreadPool(2);

        Callable<Boolean> request = () -> {
            String requestKey = "TEST-" + UUID.randomUUID();

            ready.countDown();

            if (!start.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("동시 요청 시작 시간 초과");
            }

            try {
                service.createRequest(
                        fixture.organizationId(),
                        null,
                        fixture.balanceId(),
                        requestKey,
                        5,
                        "동시 자동 폐기 요청 테스트",
                        InventoryDisposalRequestSource.SCHEDULED
                );

                return true;
            } catch (ApiException exception) {
                if (exception.getErrorCode() != ErrorCode.DUPLICATE_REQUEST) {
                    throw exception;
                }

                return false;
            }
        };

        try {
            Future<Boolean> first = executor.submit(request);
            Future<Boolean> second = executor.submit(request);

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();

            start.countDown();

            boolean firstSuccess = first.get(30, TimeUnit.SECONDS);
            boolean secondSuccess = second.get(30, TimeUnit.SECONDS);

            int successCount =
                    (firstSuccess ? 1 : 0)
                            + (secondSuccess ? 1 : 0);

            assertThat(successCount).isEqualTo(1);

            // DB에도 요청이 한 건만 저장되었는지 확인한다.
            Long requestCount = transactionTemplate.execute(status ->
                    em.createQuery("""
                            SELECT COUNT(r)
                            FROM InventoryDisposalRequest r
                            WHERE r.inventoryBalance.id = :balanceId
                            """, Long.class)
                            .setParameter("balanceId", fixture.balanceId())
                            .getSingleResult()
            );

            assertThat(requestCount).isEqualTo(1L);

        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }
}