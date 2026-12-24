package com.foodlogistics.outbound.picking;

import com.foodlogistics.common.DisableForeignKeys;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.audit.AuditLogRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.outbound.allocation.AllocationRepository;
import com.foodlogistics.outbound.allocation.AllocationService;
import com.foodlogistics.outbound.allocation.AllocationTestConfig;
import com.foodlogistics.outbound.allocation.FakeAllocationStockPort;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

// 같은 피킹 작업을 동시에 시작해도 한 번만 성공하는지 확인한다. (#9)
// 실제 커밋이 필요해 테스트 트랜잭션을 쓰지 않고, 끝나면 직접 정리한다.
@SpringBootTest
@Import(AllocationTestConfig.class)
@DisableForeignKeys
class PickingServiceConcurrencyTest {

    private static final LocalDateTime REQUESTED_AT = LocalDateTime.of(2030, 1, 10, 9, 0);

    @Autowired
    ProductRepository productRepository;
    private Product product;

    @Autowired
    PickingService pickingService;
    @Autowired
    AllocationService allocationService;
    @Autowired
    PickingRepository pickingRepository;
    @Autowired
    AllocationRepository allocationRepository;
    @Autowired
    OutboundOrderRepository outboundOrderRepository;
    @Autowired
    CustomerRepository customerRepository;
    @Autowired
    OrganizationRepository organizationRepository;
    @Autowired
    UserRepository userRepository;
    @Autowired
    AuditLogRepository auditLogRepository;
    @Autowired
    FakeAllocationStockPort stock;

    private Organization organization;
    private Customer customer;
    private Long userId;
    private Long orderId;

    @BeforeEach
    void setUp() {
        stock.reset();
        organization = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "피킹 동시성 " + UUID.randomUUID()));
        product = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build());
        customer = customerRepository.save(Customer.create(organization, "C001", "동시성 출고처", null));
        userId = userRepository.save(User.builder()
                .loginId("picking-concurrency-" + organization.getId())
                .encodedPassword("test-hash")
                .name("피킹 테스트")
                .organization(organization)
                .build()).getId();
        OutboundOrder order = OutboundOrder.create(organization, customer, REQUESTED_AT);
        order.addLine(product, 10);
        orderId = outboundOrderRepository.save(order).getId();
        stock.addLot(1, 1, product.getId(), REQUESTED_AT.toLocalDate().plusDays(30), 10);
        allocationService.allocate(organization.getId(), userId, orderId);
    }

    @AfterEach
    void cleanUp() {
        // 외래 키 순서: 피킹 → 할당 → 출고 요청 → 감사 로그 → 사용자·출고처 → 조직
        pickingRepository.findByOutboundOrderId(orderId).ifPresent(pickingRepository::delete);
        allocationRepository.deleteAll(
                allocationRepository.findByOutboundOrderIdAndOutboundOrderOrganizationId(orderId, organization.getId()));
        outboundOrderRepository.deleteById(orderId);
        auditLogRepository.deleteAll(
                auditLogRepository.searchByOrganization(organization.getId(), Pageable.unpaged()).getContent());
        userRepository.deleteById(userId);
        customerRepository.deleteById(customer.getId());
        productRepository.deleteById(product.getId());
        organizationRepository.deleteById(organization.getId());
        stock.reset();
    }

    @Test
    void 같은_작업을_동시에_시작하면_한_번만_성공한다() throws Exception {
        Long taskId = pickingRepository.findByOutboundOrderId(orderId).orElseThrow().getId();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        Callable<PickingRes.PickingTaskDto> start = () -> {
            ready.countDown();
            go.await();
            return pickingService.start(organization.getId(), userId, taskId);
        };

        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Object> results = new ArrayList<>();
        try {
            List<Future<PickingRes.PickingTaskDto>> futures = List.of(pool.submit(start), pool.submit(start));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            for (Future<PickingRes.PickingTaskDto> future : futures) {
                try {
                    results.add(future.get(15, TimeUnit.SECONDS));
                } catch (ExecutionException e) {
                    results.add(e.getCause());
                }
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(results).filteredOn(r -> r instanceof PickingRes.PickingTaskDto).hasSize(1);
        assertThat(results).filteredOn(r -> r instanceof ApiException).hasSize(1)
                .allSatisfy(r -> assertThat(((ApiException) r).getErrorCode()).isEqualTo(ErrorCode.INVALID_STATE));
    }
}
