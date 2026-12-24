package com.foodlogistics.inventory.domain.inventoryBalance;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.User;
import com.foodlogistics.common.audit.AuditLog;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.AssertionsForClassTypes.assertThatThrownBy;

@SpringBootTest
@Transactional
class InventoryChangeAuditTest {

    @Autowired
    private EntityManager em;

    @Autowired
    private InventoryChangeService inventoryChangeService;

    // 대상 재고와 행위별 감사 로그 저장 건수를 조회한다.
    private long auditCount(Long balanceId, String action) {
        return em.createQuery("""
                SELECT COUNT(a)
                FROM AuditLog a
                WHERE a.targetType = 'InventoryBalance'
                  AND a.targetId = :balanceId
                  AND a.action = :action
                """, Long.class)
                .setParameter("balanceId", balanceId)
                .setParameter("action", action)
                .getSingleResult();
    }

    @Test
    void 재고_수량_변경_다섯_종류의_감사로그를_기록한다() {
        String unique = UUID.randomUUID().toString();

        var organization = new Organization("재고 감사 테스트 조직");
        em.persist(organization);

        var user = User.builder()
                .organization(organization)
                .loginId("inventory-audit-" + unique)
                .encodedPassword("test-password")
                .name("재고 감사 테스트 사용자")
                .build();
        em.persist(user);

        var product = Product.builder()
                .organization(organization)
                .sku("AUDIT-" + unique)
                .name("재고 감사 테스트 상품")
                .storageType(StorageType.AMBIENT)
                .build();
        em.persist(product);

        // 만료 재고 격리와 폐기 흐름에서 사용할 LOT를 만든다.
        var expiredLot = new InventoryLot(
                product,
                "AUDIT-EXPIRED-LOT-" + unique,
                LocalDate.now().minusYears(1),
                LocalDate.now().minusDays(1)
        );
        em.persist(expiredLot);

        // 반품 재입고와 격리는 유통기한이 남은 LOT로 검증한다.
        var returnLot = new InventoryLot(
                product,
                "AUDIT-RETURN-LOT-" + unique,
                LocalDate.now().minusDays(1),
                LocalDate.now().plusDays(30)
        );
        em.persist(returnLot);

        var warehouse = Warehouse.builder()
                .organization(organization)
                .code("AUDIT-W-" + unique)
                .name("재고 감사 테스트 창고")
                .build();
        em.persist(warehouse);

        var location = StorageLocation.builder()
                .warehouse(warehouse)
                .code("AUDIT-L-" + unique)
                .capacity(100)
                .storageType(StorageType.AMBIENT)
                .build();
        em.persist(location);

        em.flush();

        // 만료 LOT를 적치해 만료 재고 처리 테스트용 가용 수량을 만든다.
        inventoryChangeService.putaway(
                organization.getId(),
                expiredLot.getId(),
                location.getId(),
                4,
                101L,
                user.getId()
        );

        Long expiredBalanceId = em.createQuery("""
                SELECT b.id
                FROM InventoryBalance b
                WHERE b.inventoryLot.id = :lotId
                  AND b.storageLocation.id = :locationId
                """, Long.class)
                .setParameter("lotId", expiredLot.getId())
                .setParameter("locationId", location.getId())
                .getSingleResult();

        // 유효한 LOT로 반품 재입고와 반품 격리 수량 변경을 처리한다.
        inventoryChangeService.returnRestock(
                organization.getId(),
                returnLot.getId(),
                location.getId(),
                3,
                201L,
                user.getId()
        );

        inventoryChangeService.returnQuarantine(
                organization.getId(),
                returnLot.getId(),
                location.getId(),
                2,
                202L,
                user.getId()
        );

        Long returnBalanceId = em.createQuery("""
                SELECT b.id
                FROM InventoryBalance b
                WHERE b.inventoryLot.id = :lotId
                  AND b.storageLocation.id = :locationId
                """, Long.class)
                .setParameter("lotId", returnLot.getId())
                .setParameter("locationId", location.getId())
                .getSingleResult();

        // 만료 재고를 격리하고 격리 수량 일부를 실제 폐기한다.
        inventoryChangeService.quarantineExpiredInventory(
                organization.getId(),
                expiredBalanceId,
                3,
                301L,
                user.getId()
        );

        em.flush();

        inventoryChangeService.disposeExpiredInventory(
                organization.getId(),
                expiredBalanceId,
                2,
                301L,
                user.getId()
        );

        em.flush();

        // 적치와 만료 재고 처리는 만료 LOT의 재고 행에 기록된다.
        assertThat(auditCount(expiredBalanceId, "INVENTORY_PUTAWAY"))
                .isEqualTo(1);
        assertThat(auditCount(expiredBalanceId, "INVENTORY_EXPIRED_QUARANTINED"))
                .isEqualTo(1);
        assertThat(auditCount(expiredBalanceId, "INVENTORY_EXPIRED_DISPOSED"))
                .isEqualTo(1);

        // 반품 재입고와 반품 격리는 유효 LOT의 재고 행에 기록된다.
        assertThat(auditCount(returnBalanceId, "INVENTORY_RETURN_RESTOCKED"))
                .isEqualTo(1);
        assertThat(auditCount(returnBalanceId, "INVENTORY_RETURN_QUARANTINED"))
                .isEqualTo(1);
        assertThatThrownBy(() -> inventoryChangeService.disposeExpiredInventory(
                organization.getId(),
                expiredBalanceId,
                2,
                302L,
                user.getId()
        ))
                .isInstanceOf(ApiException.class);

        em.flush();

        assertThat(auditCount(expiredBalanceId, "INVENTORY_EXPIRED_DISPOSED"))
                .isEqualTo(1);

    }
}