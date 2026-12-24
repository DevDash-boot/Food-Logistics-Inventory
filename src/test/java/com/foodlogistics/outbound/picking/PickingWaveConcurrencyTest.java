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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 같은 작업을 동시에 묶을 때와 묶음 완료가 중간에 실패할 때를 확인한다. (#9)
// 실제 커밋이 필요해 테스트 트랜잭션을 쓰지 않고, 끝나면 직접 정리한다.
@SpringBootTest
@Import(AllocationTestConfig.class)
@DisableForeignKeys
class PickingWaveConcurrencyTest {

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
    @Autowired
    PickingWaveService pickingWaveService;
    @Autowired
    PickingWaveRepository pickingWaveRepository;

    private Organization organization;
    private Customer customer;
    private Long userId;
    private Long orderId;
    private Long secondOrderId;

    @BeforeEach
    void setUp() {
        stock.reset();
        organization = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "묶음 동시성 " + UUID.randomUUID()));
        product = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build());
        customer = customerRepository.save(Customer.create(organization, "C001", "동시성 출고처", null));
        userId = userRepository.save(User.builder()
                .loginId("wave-concurrency-" + organization.getId())
                .encodedPassword("test-hash")
                .name("피킹 테스트")
                .organization(organization)
                .build()).getId();
        OutboundOrder order = OutboundOrder.create(organization, customer, REQUESTED_AT);
        order.addLine(product, 10);
        orderId = outboundOrderRepository.save(order).getId();
        OutboundOrder second = OutboundOrder.create(organization, customer, REQUESTED_AT);
        second.addLine(product, 5);
        secondOrderId = outboundOrderRepository.save(second).getId();
        stock.addLot(1, 1, product.getId(), REQUESTED_AT.toLocalDate().plusDays(30), 100);
        allocationService.allocate(organization.getId(), userId, orderId);
        allocationService.allocate(organization.getId(), userId, secondOrderId);
    }

    @AfterEach
    void cleanUp() {
        // 외래 키 순서: 피킹 → 할당 → 출고 요청 → 감사 로그 → 사용자·출고처 → 조직
        Long waveId = null;
        for (Long id : List.of(orderId, secondOrderId)) {
            PickingTask task = pickingRepository.findByOutboundOrderId(id).orElseThrow();
            if (task.getWave() != null) {
                waveId = task.getWave().getId();
            }
            pickingRepository.delete(task);
        }
        if (waveId != null) {
            pickingWaveRepository.deleteById(waveId);
        }
        for (Long id : List.of(orderId, secondOrderId)) {
            allocationRepository.deleteAll(
                    allocationRepository.findByOutboundOrderIdAndOutboundOrderOrganizationId(id, organization.getId()));
            outboundOrderRepository.deleteById(id);
        }
        auditLogRepository.deleteAll(
                auditLogRepository.searchByOrganization(organization.getId(), Pageable.unpaged()).getContent());
        userRepository.deleteById(userId);
        customerRepository.deleteById(customer.getId());
        productRepository.deleteById(product.getId());
        organizationRepository.deleteById(organization.getId());
        stock.reset();
    }

    @Test
    void 같은_작업을_동시에_묶으면_한_번만_성공한다() throws Exception {
        List<Long> taskIds = List.of(taskId(orderId), taskId(secondOrderId));
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        Callable<PickingWaveRes.WaveDto> create = () -> {
            ready.countDown();
            go.await();
            return pickingWaveService.create(organization.getId(), userId, new PickingWaveReq.CreateDto(taskIds));
        };

        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Object> results = new ArrayList<>();
        try {
            List<Future<PickingWaveRes.WaveDto>> futures = List.of(pool.submit(create), pool.submit(create));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            for (Future<PickingWaveRes.WaveDto> future : futures) {
                try {
                    results.add(future.get(15, TimeUnit.SECONDS));
                } catch (ExecutionException e) {
                    results.add(e.getCause());
                }
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(results).filteredOn(r -> r instanceof PickingWaveRes.WaveDto).hasSize(1);
        assertThat(results).filteredOn(r -> r instanceof ApiException).hasSize(1)
                .allSatisfy(r -> assertThat(((ApiException) r).getErrorCode()).isEqualTo(ErrorCode.INVALID_STATE));
    }

    @Test
    void 묶음_완료가_중간에_실패하면_전부_되돌린다() {
        Long first = taskId(orderId);
        PickingWaveRes.WaveDto wave = pickingWaveService.create(organization.getId(), userId,
                new PickingWaveReq.CreateDto(List.of(first, taskId(secondOrderId))));
        PickingWaveRes.WaveDto started = pickingWaveService.start(organization.getId(), userId, wave.id());
        // 첫 작업의 라인만 입력해 두 번째 작업에서 실패시킨다
        List<PickingReq.LineDto> lines = started.walkLines().stream()
                .flatMap(walk -> walk.items().stream())
                .filter(item -> item.taskId().equals(first))
                .map(item -> new PickingReq.LineDto(item.pickingLineId(), item.allocatedQuantity(), null))
                .toList();

        assertThatThrownBy(() -> pickingWaveService.complete(organization.getId(), userId, wave.id(),
                new PickingWaveReq.CompleteDto(lines)))
                .isInstanceOf(ApiException.class);

        assertThat(pickingWaveService.search(organization.getId(), wave.id()).tasks())
                .allSatisfy(task -> assertThat(task.pickingStatus()).isEqualTo(PickingStatus.IN_PROGRESS));
    }

    private Long taskId(Long id) {
        return pickingRepository.findByOutboundOrderId(id).orElseThrow().getId();
    }
}
