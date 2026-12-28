package com.foodlogistics.returnquality.returnorder;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalanceRepository;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLotRepository;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransactionRepository;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransactionType;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocalRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import com.foodlogistics.inventory.domain.warehouse.WarehouseRepository;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "JWT_SECRET=0123456789012345678901234567890123456789012345678901234567890123",
        "spring.datasource.generate-unique-name=true"
})
class ReturnOrderConcurrencyTest {

    @Autowired
    private ReturnOrderService returnOrderService;
    @Autowired
    private OrganizationRepository organizationRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private CustomerRepository customerRepository;
    @Autowired
    private OutboundOrderRepository outboundOrderRepository;
    @Autowired
    private InventoryLotRepository inventoryLotRepository;
    @Autowired
    private WarehouseRepository warehouseRepository;
    @Autowired
    private StorageLocalRepository storageLocalRepository;
    @Autowired
    private InventoryBalanceRepository inventoryBalanceRepository;
    @Autowired
    private InventoryTransactionRepository inventoryTransactionRepository;
    @Autowired
    private jakarta.persistence.EntityManager entityManager;
    @Autowired
    private org.springframework.transaction.support.TransactionTemplate tx;

    @Test
    void 동시_재입고_요청은_반품수량을_초과하지_않는다() throws Exception {
        Organization organization = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "동시성 테스트 조직")
        );
        User user = userRepository.save(new User(
                null,
                "return-concurrency-" + UUID.randomUUID(),
                "encoded-password",
                "동시성 테스트 사용자",
                organization,
                UserStatus.ACTIVE
        ));
        // 동시 요청 전에 활성 구독 데이터를 커밋한다.
        tx.executeWithoutResult(status ->
                ReturnSubscriptionFixture.create(
                        entityManager,
                        organization.getId(),
                        user.getId()
                )
        );
        Product product = productRepository.save(Product.builder()
                .organization(organization)
                .sku("RC-" + UUID.randomUUID())
                .name("동시성 테스트 상품")
                .storageType(StorageType.CHILLED)
                .build());

        Customer customer = customerRepository.save(Customer.create(
                organization,
                UUID.randomUUID().toString(),
                "동시성 테스트 출고처",
                null
        ));
        OutboundOrder outbound = OutboundOrder.create(
                organization, customer, LocalDateTime.now()
        );
        outbound.addLine(product, 3);
        ReflectionTestUtils.setField(outbound, "status", OutboundStatus.SHIPPED);
        outbound = outboundOrderRepository.saveAndFlush(outbound);

        // 반품 접수 한도에 사용할 실제 출고 이력을 준비한다.
        ReturnShipmentFixture.saveShipment(
                entityManager, tx,
                organization.getId(), user.getId(),
                outbound.getId(), product.getId(), 3
        );

        ReturnOrder returnOrder = returnOrderService.register(
                organization.getId(),
                user.getId(),
                new ReturnOrderReq(
                        outbound.getId(),
                        "동시 재입고 테스트",
                        List.of(new ReturnOrderReq.ReturnLineReq(product.getId(), 3))
                )
        );
        returnOrderService.inspection(
                organization.getId(),
                user.getId(),
                returnOrder.getId(),
                new ReturnInspectionReq(InspectionResult.RESTOCKABLE, "재판매 가능")
        );

        // 원출고에 사용한 LOT를 조회한다.
        Long outboundId = outbound.getId();

        Long shippedLotId = tx.execute(status ->
                entityManager.createQuery("""
                SELECT t.inventoryBalance.inventoryLot.id
                FROM InventoryTransaction t
                WHERE t.referenceType = 'OUTBOUND_ORDER'
                  AND t.referenceId = :outboundId
                  AND t.type = :type
                  AND t.inventoryBalance.inventoryLot.product.id = :productId
                """, Long.class)
                        .setParameter("outboundId", outboundId)
                        .setParameter("type", InventoryTransactionType.SHIPMENT)
                        .setParameter("productId", product.getId())
                        .getSingleResult()
        );

        InventoryLot lot = inventoryLotRepository.findById(shippedLotId)
                .orElseThrow();
        Warehouse warehouse = warehouseRepository.save(Warehouse.builder()
                .organization(organization)
                .code("RC-WH-" + UUID.randomUUID())
                .name("동시성 테스트 창고")
                .build());
        StorageLocation location = storageLocalRepository.save(StorageLocation.builder()
                .warehouse(warehouse)
                .code("RC-LOC-" + UUID.randomUUID())
                .storageType(StorageType.CHILLED)
                .capacity(100)
                .usedCapacity(0)
                .build());

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        Callable<Boolean> request = () -> {
            ready.countDown();
            if (!start.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("동시 요청 시작 대기 시간 초과");
            }
            try {
                returnOrderService.restock(
                        organization.getId(),
                        user.getId(),
                        returnOrder.getId(),
                        UUID.randomUUID().toString(),
                        new ReturnRestockReq(lot.getId(), location.getId(), 2)
                );
                return true;
            } catch (ApiException exception) {
                if (exception.getErrorCode() != ErrorCode.VALIDATION_FAILED) {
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

            boolean firstSucceeded = first.get(20, TimeUnit.SECONDS);
            boolean secondSucceeded = second.get(20, TimeUnit.SECONDS);

            assertThat((firstSucceeded ? 1 : 0) + (secondSucceeded ? 1 : 0))
                    .isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }

        assertThat(inventoryBalanceRepository
                .findByInventoryLotIdAndStorageLocationId(lot.getId(), location.getId())
                .orElseThrow()
                .getAvailableQuantity()).isEqualTo(2);

        assertThat(inventoryTransactionRepository.sumReturnRestockedQuantity(
                returnOrder.getId(),
                InventoryTransactionType.RETURN
        )).isEqualTo(2);
    }

    // 같은 출고 건에 동시에 반품을 접수해도 원출고 수량을 초과할 수 없다.
    @Test
    void 동시_반품_접수는_원출고_수량을_초과하지_않는다() throws Exception {
        Organization organization = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "동시 접수 테스트 조직")
        );

        User user = userRepository.save(new User(
                null,
                "register-concurrency-" + UUID.randomUUID(),
                "encoded-password",
                "동시 접수 테스트 사용자",
                organization,
                UserStatus.ACTIVE
        ));

        // 동시 요청 전에 활성 구독 데이터를 커밋한다.
        tx.executeWithoutResult(status ->
                ReturnSubscriptionFixture.create(
                        entityManager,
                        organization.getId(),
                        user.getId()
                )
        );

        Product product = productRepository.save(Product.builder()
                .organization(organization)
                .sku("RC-" + UUID.randomUUID())
                .name("동시 접수 테스트 상품")
                .storageType(StorageType.CHILLED)
                .build());

        Customer customer = customerRepository.save(Customer.create(
                organization,
                UUID.randomUUID().toString(),
                "동시 접수 테스트 출고처",
                null
        ));

        OutboundOrder outbound = OutboundOrder.create(
                organization, customer, LocalDateTime.now()
        );
        outbound.addLine(product, 3);
        ReflectionTestUtils.setField(outbound, "status", OutboundStatus.SHIPPED);
        Long outboundId = outboundOrderRepository.saveAndFlush(outbound).getId();

        ReturnShipmentFixture.saveShipment(
                entityManager, tx,
                organization.getId(), user.getId(),
                outboundId, product.getId(), 3
        );

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        Callable<Boolean> request = () -> {
            ready.countDown();
            if (!start.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("동시 요청 시작 대기 시간 초과");
            }

            try {
                returnOrderService.register(
                        organization.getId(),
                        user.getId(),
                        new ReturnOrderReq(
                                outboundId,
                                "동시 반품 접수",
                                List.of(new ReturnOrderReq.ReturnLineReq(product.getId(), 2))
                        )
                );
                return true;
            } catch (ApiException exception) {
                if (exception.getErrorCode() != ErrorCode.VALIDATION_FAILED) {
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

            boolean firstSucceeded = first.get(20, TimeUnit.SECONDS);
            boolean secondSucceeded = second.get(20, TimeUnit.SECONDS);

            assertThat((firstSucceeded ? 1 : 0) + (secondSucceeded ? 1 : 0))
                    .isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }
}