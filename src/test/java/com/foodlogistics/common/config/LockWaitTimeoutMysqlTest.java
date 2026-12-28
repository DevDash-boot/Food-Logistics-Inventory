package com.foodlogistics.common.config;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import com.foodlogistics.inventory.domain.warehouse.WarehouseRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 앞 요청이 잠근 행을 놓지 않으면 50초가 아니라 5초 만에 포기하는지 확인한다.
// 잠금 대기 시간은 MySQL 설정이라 H2에서는 확인할 수 없다. `./gradlew mysqlMigrationTest`로 돌린다.
@Tag("mysql")
@ActiveProfiles("prod")
@SpringBootTest
class LockWaitTimeoutMysqlTest {

    @Autowired WarehouseRepository warehouseRepository;
    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;

    @Test
    void 잠긴_행을_5초쯤_기다리다_실패한다() throws Exception {
        Warehouse warehouse = tx.execute(status -> {
            Organization organization = new Organization("Lock " + UUID.randomUUID());
            em.persist(organization);
            Warehouse created = Warehouse.builder().organization(organization).code("W").name("Test").build();
            em.persist(created);
            return created;
        });
        Long organizationId = warehouse.getOrganization().getId();
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            Future<?> holder = pool.submit(() -> tx.executeWithoutResult(status -> {
                warehouseRepository.findForUpdateByIdAndOrganizationId(warehouse.getId(), organizationId);
                locked.countDown();
                try {
                    release.await(40, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
            try {
                assertThat(locked.await(20, TimeUnit.SECONDS)).isTrue();
                long start = System.nanoTime();
                assertThatThrownBy(() -> tx.executeWithoutResult(status ->
                        warehouseRepository.findForUpdateByIdAndOrganizationId(warehouse.getId(), organizationId)))
                        .isInstanceOf(PessimisticLockingFailureException.class);
                assertThat(Duration.ofNanos(System.nanoTime() - start))
                        .isBetween(Duration.ofSeconds(4), Duration.ofSeconds(20));
            } finally {
                release.countDown();
            }
            holder.get(20, TimeUnit.SECONDS);
        }
    }
}
