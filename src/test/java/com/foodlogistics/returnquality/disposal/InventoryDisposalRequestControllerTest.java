package com.foodlogistics.returnquality.disposal;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.User;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import com.foodlogistics.returnquality.returnorder.ReturnSubscriptionFixture;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// 운영 설정(open-in-view: false)처럼 트랜잭션이 끝난 뒤에 응답을 만들어도 되는지 확인한다.
@SpringBootTest(properties = "spring.datasource.generate-unique-name=true")
class InventoryDisposalRequestControllerTest {

    @Autowired
    private EntityManager em;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private InventoryDisposalRequestController controller;

    private JwtPrincipal principal;
    private Long balanceId;

    @BeforeEach
    void 만료_재고를_준비한다() {
        transactionTemplate.executeWithoutResult(status -> {
            String key = UUID.randomUUID().toString().substring(0, 8);
            var organization = persist(new Organization("폐기 응답 테스트 조직"));
            var user = persist(new User("disposal-" + key, "test-password", "폐기 담당자", organization));
            ReturnSubscriptionFixture.create(em, organization.getId(), user.getId());

            var product = persist(Product.builder()
                    .organization(organization)
                    .sku("DISPOSAL-" + key)
                    .name("만료 우유")
                    .storageType(StorageType.CHILLED)
                    .build());
            var lot = persist(new InventoryLot(product, "LOT-" + key,
                    LocalDate.now().minusYears(1), LocalDate.now().minusDays(1)));
            var warehouse = persist(Warehouse.builder()
                    .organization(organization)
                    .code("W-" + key)
                    .name("폐기 테스트 창고")
                    .build());
            var location = StorageLocation.builder()
                    .warehouse(warehouse)
                    .code("R-01-01")
                    .capacity(100)
                    .storageType(StorageType.CHILLED)
                    .build();
            location.increaseUsedCapacity(5);
            persist(location);
            var balance = InventoryBalance.builder().inventoryLot(lot).storageLocation(location).build();
            balance.increaseAvailable(5);
            persist(balance);

            principal = new JwtPrincipal(user.getId(), organization.getId(), user.getLoginId(), List.of());
            balanceId = balance.getId();
        });
    }

    private <T> T persist(T entity) {
        em.persist(entity);
        return entity;
    }

    private InventoryDisposalRequestRes create() {
        var request = new InventoryDisposalRequestCreateReq(balanceId, 5, "유통기한 만료");
        return controller.create(principal, UUID.randomUUID().toString(), request).getBody().data();
    }

    @Test
    void 요청과_목록_응답에_상품명과_창고명이_있다() {
        var created = create();
        var listed = controller.search(principal, null, PageRequest.of(0, 20)).getBody().data().content();

        assertThat(created.productName()).isEqualTo("만료 우유");
        assertThat(created.warehouseName()).isEqualTo("폐기 테스트 창고");
        assertThat(listed).containsExactly(created);
    }

    @Test
    void 승인하고_나누어_폐기한_결과를_응답한다() {
        Long id = create().id();

        var approved = controller.approve(principal, id).getBody().data();
        assertThat(approved.status()).isEqualTo(InventoryDisposalRequestStatus.APPROVED);
        assertThat(approved.decidedByName()).isEqualTo("폐기 담당자");
        assertThat(approved.productName()).isEqualTo("만료 우유");

        var partial = controller.process(principal, id, new InventoryDisposalRequestProcessReq(2)).getBody().data();
        assertThat(partial.status()).isEqualTo(InventoryDisposalRequestStatus.IN_PROGRESS);
        assertThat(partial.disposedQuantity()).isEqualTo(2);

        var completed = controller.process(principal, id, new InventoryDisposalRequestProcessReq(3)).getBody().data();
        assertThat(completed.status()).isEqualTo(InventoryDisposalRequestStatus.COMPLETED);
        assertThat(completed.completedAt()).isNotNull();
    }

    @Test
    void 반려한_결과를_응답한다() {
        Long id = create().id();

        var rejected = controller.reject(principal, id, new InventoryDisposalRequestRejectReq("실물 확인 필요"))
                .getBody().data();

        assertThat(rejected.status()).isEqualTo(InventoryDisposalRequestStatus.REJECTED);
        assertThat(rejected.rejectionReason()).isEqualTo("실물 확인 필요");
        assertThat(rejected.lotNumber()).startsWith("LOT-");
        assertThat(rejected.warehouseName()).isEqualTo("폐기 테스트 창고");
    }
}
