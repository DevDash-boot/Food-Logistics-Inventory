package com.foodlogistics.outbound.lotRecall;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLotRepository;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

// 같은 LOT의 리콜을 동시에 등록해도 리콜은 하나만 생긴다.
@SpringBootTest
class LotRecallConcurrencyTest {

    @Autowired LotRecallService lotRecallService;
    @Autowired LotRecallRepository lotRecallRepository;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired UserRepository userRepository;
    @Autowired ProductRepository productRepository;
    @Autowired InventoryLotRepository inventoryLotRepository;
    @Autowired TransactionTemplate tx;

    @Test
    void 첫_등록이_커밋되기_전의_두번째_등록은_기다렸다가_거절된다() throws Exception {
        String suffix = UUID.randomUUID().toString();
        Organization organization = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "리콜 동시성 " + suffix));
        Long orgId = organization.getId();
        Long userId = userRepository.save(User.builder().loginId(suffix).encodedPassword("test-hash")
                .name("리콜").organization(organization).build()).getId();
        Product product = productRepository.save(Product.builder().organization(organization)
                .sku("SKU-RC").name("상품").storageType(StorageType.CHILLED).build());
        Long lotId = inventoryLotRepository.save(new InventoryLot(product, "LOT-RC",
                LocalDate.now(), LocalDate.now().plusDays(30))).getId();
        LotRecallReq.CreateDto request = new LotRecallReq.CreateDto(lotId, "세균 검출");
        CountDownLatch registered = new CountDownLatch(1);

        CompletableFuture<Void> first = CompletableFuture.runAsync(() -> tx.executeWithoutResult(status -> {
            lotRecallService.register(orgId, userId, request);
            registered.countDown();
            sleep();
        }));
        assertThat(registered.await(5, TimeUnit.SECONDS)).isTrue();
        Throwable failure = null;
        try {
            lotRecallService.register(orgId, userId, request);
        } catch (ApiException e) {
            failure = e;
        }
        first.get(5, TimeUnit.SECONDS);

        assertThat(failure).isNotNull();
        assertThat(lotRecallRepository.findActive(orgId)).hasSize(1);
    }

    private static void sleep() {
        try {
            Thread.sleep(300);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
