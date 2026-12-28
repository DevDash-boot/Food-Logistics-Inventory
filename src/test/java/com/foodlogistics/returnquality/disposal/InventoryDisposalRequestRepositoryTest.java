package com.foodlogistics.returnquality.disposal;

import com.foodlogistics.account.organization.Organization;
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
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.AssertionsForClassTypes.assertThatThrownBy;

@SpringBootTest
@Transactional
class InventoryDisposalRequestRepositoryTest {

    @Autowired
    private EntityManager em;

    @Autowired
    private InventoryDisposalRequestRepository repository;

    private <T> T persist(T entity) {
        em.persist(entity);
        return entity;
    }

    private InventoryBalance stock(
            Organization organization,
            String key,
            LocalDate expirationDate,
            int quantity
    ) {
        var product = persist(Product.builder()
                .organization(organization)
                .sku("SKU" + key)
                .name("상품" + key)
                .storageType(StorageType.AMBIENT)
                .build());

        var lot = persist(new InventoryLot(
                product,
                "LOT" + key,
                expirationDate.minusYears(1),
                expirationDate
        ));

        var warehouse = persist(Warehouse.builder()
                .organization(organization)
                .code("W" + key)
                .name("창고" + key)
                .build());

        var location = persist(StorageLocation.builder()
                .warehouse(warehouse)
                .code("L" + key)
                .capacity(100)
                .storageType(StorageType.AMBIENT)
                .build());

        var balance = InventoryBalance.builder()
                .inventoryLot(lot)
                .storageLocation(location)
                .build();

        if (quantity > 0) {
            balance.increaseAvailable(quantity);
        }

        return persist(balance);
    }

    @Test
    void 만료되고_가용수량이_있으며_진행중인_폐기요청이_없는_재고만_조회한다() {
        LocalDate today = LocalDate.now();

        var organization = persist(new Organization("폐기 조회 테스트"));

        var expired = stock(
                organization, "A", today.minusDays(1), 5
        );

        var valid = stock(
                organization, "B", today.plusDays(1), 5
        );

        var empty = stock(
                organization, "C", today.minusDays(1), 0
        );

        var pending = stock(
                organization, "D", today.minusDays(1), 3
        );

        var request = InventoryDisposalRequest.create(
                pending,
                InventoryDisposalRequestSource.SCHEDULED,
                "TEST-PENDING-D",
                3,
                "폐기 요청 진행 중 테스트",
                null,
                LocalDateTime.now()
        );

        persist(request);

        em.flush();
        em.clear();

        var candidates = repository.findExpiredCandidates(
                today,
                0L,
                List.of(
                        InventoryDisposalRequestStatus.PENDING_APPROVAL,
                        InventoryDisposalRequestStatus.APPROVED,
                        InventoryDisposalRequestStatus.IN_PROGRESS
                ),
                PageRequest.of(0, 100)
        );

        var ids = candidates.stream()
                .map(InventoryDisposalRequestRepository
                        .ExpiredBalanceCandidate::getBalanceId)
                .toList();

        assertThat(ids)
                .contains(expired.getId())
                .doesNotContain(
                        valid.getId(),
                        empty.getId(),
                        pending.getId()
                );

        var candidate = candidates.stream()
                .filter(row -> row.getBalanceId().equals(expired.getId()))
                .findFirst()
                .orElseThrow();

        assertThat(candidate.getOrganizationId())
                .isEqualTo(organization.getId());

        assertThat(candidate.getQuantity()).isEqualTo(5);
        assertThat(candidate.getBalanceVersion()).isNotNull();
    }

    // 서로 다른 조직은 같은 요청 키를 사용할 수 있다.
    @Test
    void 다른_조직은_같은_폐기_요청키를_사용할_수_있다() {
        var orgA = persist(new Organization("폐기 조직 A"));
        var orgB = persist(new Organization("폐기 조직 B"));

        var balanceA = stock(orgA, "ORG-A", LocalDate.now().minusDays(1), 5);
        var balanceB = stock(orgB, "ORG-B", LocalDate.now().minusDays(1), 5);

        String key = "SAME-REQUEST-KEY";

        persist(InventoryDisposalRequest.create(
                balanceA,
                InventoryDisposalRequestSource.SCHEDULED,
                key, 5, "조직 A 폐기", null, LocalDateTime.now()
        ));

        persist(InventoryDisposalRequest.create(
                balanceB,
                InventoryDisposalRequestSource.SCHEDULED,
                key, 5, "조직 B 폐기", null, LocalDateTime.now()
        ));

        em.flush();
        em.clear();

        assertThat(repository.existsByOrganization_IdAndRequestKey(
                orgA.getId(), key
        )).isTrue();

        assertThat(repository.existsByOrganization_IdAndRequestKey(
                orgB.getId(), key
        )).isTrue();
    }

    // 같은 조직에서는 서로 다른 재고라도 요청 키를 재사용할 수 없다.
    @Test
    void 같은_조직의_중복_폐기_요청키는_저장할_수_없다() {
        var org = persist(new Organization("중복 폐기 테스트 조직"));

        var first = stock(org, "DUP-A", LocalDate.now().minusDays(1), 5);
        var second = stock(org, "DUP-B", LocalDate.now().minusDays(1), 5);

        String key = "DUPLICATE-KEY";

        persist(InventoryDisposalRequest.create(
                first,
                InventoryDisposalRequestSource.SCHEDULED,
                key, 5, "첫 번째 폐기", null, LocalDateTime.now()
        ));

        em.flush();

        assertThatThrownBy(() -> {
            persist(InventoryDisposalRequest.create(
                    second,
                    InventoryDisposalRequestSource.SCHEDULED,
                    key, 5, "중복 폐기", null, LocalDateTime.now()
            ));
            em.flush();
        }).isInstanceOf(jakarta.persistence.PersistenceException.class);
    }
}