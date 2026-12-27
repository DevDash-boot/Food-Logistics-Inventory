package com.foodlogistics.outbound.allocation;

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
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import com.foodlogistics.outbound.picking.PickingRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 트랜잭션을 실제로 커밋·롤백해야 확인할 수 있는 테스트: 중간 오류 원복, 동시 요청.
// 클래스에 @Transactional을 붙이지 않는다. 대신 만든 데이터는 @AfterEach에서 직접 지운다.
//
// 한계: 재고 잠금과 롤백은 Fake가 흉내 낸 것이다. 출고 요청 행 잠금(H2)과 Service 로직은 확인하지만
//       실제 MySQL의 잠금 동작은 확인하지 못한다. B의 재고 API를 쓰는 실제 어댑터(작업 3/4)가 붙으면 Testcontainers(MySQL)로 다시 돌린다.
@SpringBootTest
@Import(AllocationTestConfig.class)
@DisableForeignKeys
class AllocationServiceConcurrencyTest {

    private static final LocalDateTime REQUESTED_AT = LocalDateTime.of(2030, 1, 10, 9, 0);
    private static final LocalDate BASE = REQUESTED_AT.toLocalDate();
    private static final int ROUNDS = 5;

    @Autowired
    ProductRepository productRepository;
    private Product product;

    @Autowired
    AllocationService allocationService;

    @Autowired
    AllocationRepository allocationRepository;

    @Autowired
    OutboundOrderRepository outboundOrderRepository;

    @Autowired
    OrganizationRepository organizationRepository;

    @Autowired
    CustomerRepository customerRepository;

    @Autowired
    FakeAllocationStockPort stock;

    @Autowired
    UserRepository userRepository;

    @Autowired
    AuditLogRepository auditLogRepository;

    // 테스트 정리용 피킹 작업 저장소
    @Autowired
    PickingRepository pickingRepository;

    private Organization org;
    private Customer customer;
    // 할당·해제는 감사 로그를 남기므로 조직에 속한 실제 사용자가 필요하다.
    private Long userId;
    private final List<Long> orderIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        stock.reset();
        org = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "동시성 테스트 " + UUID.randomUUID()));
        product = productRepository.save(Product.builder()
                .organization(org).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build());
        customer = customerRepository.save(Customer.create(org, "C001", "동시성 출고처", null));
        userId = userRepository.save(User.builder()
                .loginId("concurrency-tester-" + org.getId())
                .encodedPassword("test-hash")
                .name("할당 테스트")
                .organization(org)
                .build()).getId();
    }

    @AfterEach
    void cleanUp() {
        for (Long orderId : orderIds) {
            // 피킹 라인이 할당을 참조하므로 피킹 작업을 먼저 삭제
            pickingRepository.findByOutboundOrderId(orderId).ifPresent(pickingRepository::delete);
            allocationRepository.deleteAll(
                    allocationRepository.findByOutboundOrderIdAndOutboundOrderOrganizationId(orderId, org.getId()));
            outboundOrderRepository.deleteById(orderId);
        }
        orderIds.clear();
        // 감사 로그가 사용자와 조직을 참조하므로 먼저 삭제
        auditLogRepository.deleteAll(auditLogRepository.searchByOrganization(org.getId(), Pageable.unpaged()).getContent());
        userRepository.deleteById(userId);
        customerRepository.deleteById(customer.getId());
        productRepository.deleteById(product.getId());
        organizationRepository.deleteById(org.getId());
        stock.reset();
    }

    private Long newOrder(int quantity) {
        OutboundOrder order = OutboundOrder.create(org, customer, REQUESTED_AT);
        order.addLine(product, quantity);
        Long id = outboundOrderRepository.save(order).getId();
        orderIds.add(id);
        return id;
    }

    private List<Allocation> allocationsOf(Long orderId) {
        return allocationRepository.findByOutboundOrderIdAndOutboundOrderOrganizationId(orderId, org.getId());
    }

    // ---------- 동시성 ----------

    @Test
    void 같은_재고에_동시_출고_2건을_보내도_중복_초과_할당이_없다() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            stock.reset();
            stock.addLot(1, 1, product.getId(), BASE.plusDays(30), 10);
            Long first = newOrder(7);
            Long second = newOrder(7);

            ExecutorService pool = Executors.newFixedThreadPool(2);
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Callable<AllocationRes.ResultDto> firstTask = () -> {
                ready.countDown();
                start.await();
                return allocationService.allocate(org.getId(), userId, first);
            };
            Callable<AllocationRes.ResultDto> secondTask = () -> {
                ready.countDown();
                start.await();
                return allocationService.allocate(org.getId(), userId, second);
            };
            Future<AllocationRes.ResultDto> firstFuture = pool.submit(firstTask);
            Future<AllocationRes.ResultDto> secondFuture = pool.submit(secondTask);
            ready.await();
            start.countDown();
            AllocationRes.ResultDto firstRes = firstFuture.get(30, TimeUnit.SECONDS);
            AllocationRes.ResultDto secondRes = secondFuture.get(30, TimeUnit.SECONDS);
            pool.shutdown();

            // 한쪽은 7개 전부, 다른 쪽은 남은 3개만 받는다. 누가 먼저인지는 정하지 않는다.
            List<Integer> allocated = new ArrayList<>();
            allocated.add(allocationsOf(first).stream().mapToInt(Allocation::getQuantity).sum());
            allocated.add(allocationsOf(second).stream().mapToInt(Allocation::getQuantity).sum());
            assertThat(allocated).as("round %d", round).containsExactlyInAnyOrder(7, 3);
            assertThat(List.of(firstRes.status(), secondRes.status()))
                    .containsExactlyInAnyOrder(OutboundStatus.ALLOCATED, OutboundStatus.WAITING_STOCK);

            // 재고: 초과 할당 없이 10개가 전부 할당으로 옮겨졌다.
            assertThat(stock.balance(1).getAllocated()).isEqualTo(10);
            assertThat(stock.balance(1).getAvailable()).isZero();
        }
    }

    // ---------- 중간 오류 원복 ----------

    @Test
    void 할당_중간에_오류가_나면_재고_수량과_Allocation이_모두_원복된다() {
        stock.addLot(1, 1, product.getId(), BASE.plusDays(30), 50);
        stock.addLot(2, 2, product.getId(), BASE.plusDays(60), 20);
        Long orderId = newOrder(70);
        stock.failOnAllocateCall(2);   // 첫 LOT 반영은 성공하고 둘째 LOT 반영에서 실패

        assertThatThrownBy(() -> allocationService.allocate(org.getId(), userId, orderId))
                .isInstanceOf(IllegalStateException.class);

        assertThat(stock.balance(1).getAvailable()).isEqualTo(50);
        assertThat(stock.balance(1).getAllocated()).isZero();
        assertThat(stock.balance(2).getAvailable()).isEqualTo(20);
        assertThat(stock.balance(2).getAllocated()).isZero();
        assertThat(allocationsOf(orderId)).isEmpty();
        assertThat(outboundOrderRepository.findById(orderId).orElseThrow().getStatus())
                .isEqualTo(OutboundStatus.REQUESTED);
    }

    @Test
    void 오류로_롤백된_뒤에도_같은_요청을_다시_할당할_수_있다() {
        stock.addLot(1, 1, product.getId(), BASE.plusDays(30), 50);
        stock.addLot(2, 2, product.getId(), BASE.plusDays(60), 20);
        Long orderId = newOrder(70);
        stock.failOnAllocateCall(2);
        assertThatThrownBy(() -> allocationService.allocate(org.getId(), userId, orderId));
        stock.failOnAllocateCall(-1);

        AllocationRes.ResultDto res = allocationService.allocate(org.getId(), userId, orderId);

        assertThat(res.status()).isEqualTo(OutboundStatus.ALLOCATED);
        assertThat(stock.balance(1).getAllocated()).isEqualTo(50);
        assertThat(stock.balance(2).getAllocated()).isEqualTo(20);
        assertThat(allocationsOf(orderId)).hasSize(2);
    }
}
