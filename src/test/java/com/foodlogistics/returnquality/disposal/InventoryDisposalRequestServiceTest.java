package com.foodlogistics.returnquality.disposal;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.User;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransaction;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransactionType;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import com.foodlogistics.returnquality.returnorder.ReturnSubscriptionFixture;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@Transactional
class InventoryDisposalRequestServiceTest {

    @Autowired
    private EntityManager em;

    @Autowired
    private InventoryDisposalRequestService service;

    @Autowired
    private InventoryDisposalScheduler scheduler;

    private <T> T persist(T entity) {
        em.persist(entity);
        return entity;
    }

    private record Fixture(
            Long organizationId,
            Long userId,
            Long balanceId
    ) {}

    private Fixture createStock() {
        var organization = persist(new Organization("폐기 테스트 조직"));

        var user = persist(new User(
                "disposal-test-user",
                "test-password",
                "폐기 담당자",
                organization
        ));

        ReturnSubscriptionFixture.create(
                em, organization.getId(), user.getId()
        );

        var product = persist(Product.builder()
                .organization(organization)
                .sku("DISPOSAL-SKU")
                .name("만료 테스트 상품")
                .storageType(StorageType.AMBIENT)
                .build());

        var lot = persist(new InventoryLot(
                product,
                "DISPOSAL-LOT",
                LocalDate.now().minusYears(1),
                LocalDate.now().minusDays(1)
        ));

        var warehouse = persist(Warehouse.builder()
                .organization(organization)
                .code("DISPOSAL-W")
                .name("폐기 테스트 창고")
                .build());

        var location = StorageLocation.builder()
                .warehouse(warehouse)
                .code("DISPOSAL-L")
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
                user.getId(),
                balance.getId()
        );
    }

    private InventoryDisposalRequest createRequest(Fixture fixture) {
        return service.createRequest(
                fixture.organizationId(),
                fixture.userId(),
                fixture.balanceId(),
                "TEST-DISPOSAL-001",
                5,
                "유통기한 만료",
                InventoryDisposalRequestSource.MANUAL
        );
    }

    private List<InventoryTransaction> transactions(Long requestId) {
        return em.createQuery("""
                SELECT t
                FROM InventoryTransaction t
                WHERE t.referenceType = 'INVENTORY_DISPOSAL_REQUEST'
                  AND t.referenceId = :requestId
                ORDER BY t.id
                """, InventoryTransaction.class)
                .setParameter("requestId", requestId)
                .getResultList();
    }

    private long countAuditLogs(Long requestId, String action) {
        return em.createQuery("""
            SELECT COUNT(a)
            FROM AuditLog a
            WHERE a.targetType = 'InventoryDisposalRequest'
              AND a.targetId = :requestId
              AND a.action = :action
            """, Long.class)
                .setParameter("requestId", requestId)
                .setParameter("action", action)
                .getSingleResult();
    }

    @Test
    void 승인과_부분폐기와_전량폐기의_감사로그를_기록한다() {
        var fixture = createStock();
        Long requestId = createRequest(fixture).getId();

        service.approve(
                fixture.organizationId(),
                fixture.userId(),
                requestId
        );

        service.process(
                fixture.organizationId(),
                fixture.userId(),
                requestId,
                2
        );

        service.process(
                fixture.organizationId(),
                fixture.userId(),
                requestId,
                3
        );

        em.flush();

        assertThat(countAuditLogs(
                requestId, "INVENTORY_DISPOSAL_REQUESTED"
        )).isEqualTo(1);

        assertThat(countAuditLogs(
                requestId, "INVENTORY_DISPOSAL_APPROVED"
        )).isEqualTo(1);

        assertThat(countAuditLogs(
                requestId, "INVENTORY_DISPOSAL_PROCESSED"
        )).isEqualTo(2);
    }

    @Test
    void 반려하면_감사로그를_한번_기록한다() {
        var fixture = createStock();
        Long requestId = createRequest(fixture).getId();

        service.reject(
                fixture.organizationId(),
                fixture.userId(),
                requestId,
                "폐기 대상 재확인 필요"
        );

        em.flush();

        assertThat(countAuditLogs(
                requestId, "INVENTORY_DISPOSAL_REJECTED"
        )).isEqualTo(1);

        assertThat(countAuditLogs(
                requestId, "INVENTORY_DISPOSAL_PROCESSED"
        )).isZero();
    }

    @Test
    void 미승인_폐기실패는_처리감사로그를_남기지_않는다() {
        var fixture = createStock();
        Long requestId = createRequest(fixture).getId();

        assertThrows(ApiException.class, () -> service.process(
                fixture.organizationId(),
                fixture.userId(),
                requestId,
                1
        ));

        assertThat(countAuditLogs(
                requestId, "INVENTORY_DISPOSAL_PROCESSED"
        )).isZero();
    }

    @Test
    void 승인하면_가용재고가_격리재고로_이동한다() {
        var fixture = createStock();
        var request = createRequest(fixture);
        Long requestId = request.getId();

        service.approve(
                fixture.organizationId(),
                fixture.userId(),
                requestId
        );

        em.flush();
        em.clear();

        var saved = em.find(InventoryDisposalRequest.class, requestId);
        var balance = em.find(InventoryBalance.class, fixture.balanceId());

        assertThat(saved.getStatus())
                .isEqualTo(InventoryDisposalRequestStatus.APPROVED);

        assertThat(balance.getAvailableQuantity()).isZero();
        assertThat(balance.getQuarantinedQuantity()).isEqualTo(5);

        var history = transactions(requestId);

        assertThat(history).hasSize(1);
        assertThat(history.get(0).getType())
                .isEqualTo(InventoryTransactionType.QUARANTINE);
        assertThat(history.get(0).getAvailableDelta()).isEqualTo(-5);
        assertThat(history.get(0).getQuarantinedDelta()).isEqualTo(5);
    }

    @Test
    void 반려하면_재고와_거래이력은_변경되지_않는다() {
        var fixture = createStock();
        Long requestId = createRequest(fixture).getId();

        service.reject(
                fixture.organizationId(),
                fixture.userId(),
                requestId,
                "폐기 대상 재확인 필요"
        );

        em.flush();
        em.clear();

        var saved = em.find(InventoryDisposalRequest.class, requestId);
        var balance = em.find(InventoryBalance.class, fixture.balanceId());

        assertThat(saved.getStatus())
                .isEqualTo(InventoryDisposalRequestStatus.REJECTED);
        assertThat(saved.getRejectionReason())
                .isEqualTo("폐기 대상 재확인 필요");

        assertThat(balance.getAvailableQuantity()).isEqualTo(5);
        assertThat(balance.getQuarantinedQuantity()).isZero();
        assertThat(transactions(requestId)).isEmpty();
    }

    @Test
    void 부분_폐기후_전량_폐기하면_완료된다() {
        var fixture = createStock();
        Long requestId = createRequest(fixture).getId();

        service.approve(
                fixture.organizationId(),
                fixture.userId(),
                requestId
        );

        service.process(
                fixture.organizationId(),
                fixture.userId(),
                requestId,
                2
        );

        em.flush();
        em.clear();

        var partial = em.find(InventoryDisposalRequest.class, requestId);
        var balance = em.find(InventoryBalance.class, fixture.balanceId());

        assertThat(partial.getStatus())
                .isEqualTo(InventoryDisposalRequestStatus.IN_PROGRESS);
        assertThat(partial.getDisposedQuantity()).isEqualTo(2);
        assertThat(balance.getQuarantinedQuantity()).isEqualTo(3);

        service.process(
                fixture.organizationId(),
                fixture.userId(),
                requestId,
                3
        );

        em.flush();
        em.clear();

        var completed = em.find(InventoryDisposalRequest.class, requestId);
        var finalBalance = em.find(
                InventoryBalance.class,
                fixture.balanceId()
        );

        assertThat(completed.getStatus())
                .isEqualTo(InventoryDisposalRequestStatus.COMPLETED);
        assertThat(completed.getDisposedQuantity()).isEqualTo(5);
        assertThat(completed.getCompletedAt()).isNotNull();

        assertThat(finalBalance.getAvailableQuantity()).isZero();
        assertThat(finalBalance.getQuarantinedQuantity()).isZero();
        assertThat(finalBalance.getStorageLocation().getUsedCapacity())
                .isZero();

        var history = transactions(requestId);

        assertThat(history).hasSize(3);

        assertThat(history)
                .extracting(InventoryTransaction::getType)
                .containsExactly(
                        InventoryTransactionType.QUARANTINE,
                        InventoryTransactionType.DISPOSAL,
                        InventoryTransactionType.DISPOSAL
                );

        assertThat(history)
                .extracting(InventoryTransaction::getQuarantinedDelta)
                .containsExactly(5, -2, -3);
    }

    @Test
    void 승인되지_않은_요청은_폐기할_수_없다() {
        var fixture = createStock();
        Long requestId = createRequest(fixture).getId();

        assertThrows(ApiException.class, () -> service.process(
                fixture.organizationId(),
                fixture.userId(),
                requestId,
                1
        ));
    }

    @Test
    void 같은_재고에_진행중인_폐기요청을_중복_생성할_수_없다() {
        var fixture = createStock();
        createRequest(fixture);

        assertThrows(ApiException.class, () -> service.createRequest(
                fixture.organizationId(),
                fixture.userId(),
                fixture.balanceId(),
                "TEST-DISPOSAL-002",
                5,
                "중복 요청",
                InventoryDisposalRequestSource.MANUAL
        ));
    }

    @Test
    void 자동폐기요청은_중복생성되지_않고_승인전까지_재고를_유지한다() {
        var fixture = createStock();

        scheduler.createExpiredDisposalRequests();
        em.flush();
        em.clear();

        var requests = em.createQuery("""
            SELECT r
            FROM InventoryDisposalRequest r
            WHERE r.inventoryBalance.id = :balanceId
            """, InventoryDisposalRequest.class)
                .setParameter("balanceId", fixture.balanceId())
                .getResultList();

        assertThat(requests).hasSize(1);

        var request = requests.get(0);

        assertThat(request.getSource())
                .isEqualTo(InventoryDisposalRequestSource.SCHEDULED);

        assertThat(request.getStatus())
                .isEqualTo(InventoryDisposalRequestStatus.PENDING_APPROVAL);

        assertThat(request.getRequestedQuantity()).isEqualTo(5);
        assertThat(request.getRequestedBy()).isNull();

        Long requestId = request.getId();

        // 스케줄러를 다시 실행해도 요청이 중복 생성되지 않는다.
        scheduler.createExpiredDisposalRequests();
        em.flush();
        em.clear();

        Long count = em.createQuery("""
            SELECT COUNT(r)
            FROM InventoryDisposalRequest r
            WHERE r.inventoryBalance.id = :balanceId
            """, Long.class)
                .setParameter("balanceId", fixture.balanceId())
                .getSingleResult();

        assertThat(count).isEqualTo(1L);

        var balance = em.find(
                InventoryBalance.class,
                fixture.balanceId()
        );

        assertThat(balance.getAvailableQuantity()).isEqualTo(5);
        assertThat(balance.getQuarantinedQuantity()).isZero();
        assertThat(transactions(requestId)).isEmpty();
    }
}