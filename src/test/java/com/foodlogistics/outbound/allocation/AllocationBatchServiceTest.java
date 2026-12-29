package com.foodlogistics.outbound.allocation;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.audit.AuditLogRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundPriority;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import com.foodlogistics.outbound.picking.PickingRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 일괄 할당(#6 6-3)의 처리 순서, 결과 분류, 부분 실패 계속을 확인한다.
// 요청마다 따로 커밋되는 것을 확인해야 해서 클래스에 @Transactional을 붙이지 않고 @AfterEach에서 직접 지운다.
@SpringBootTest
@Import(AllocationTestConfig.class)
class AllocationBatchServiceTest {

    private static final LocalDateTime REQUESTED_AT = LocalDateTime.of(2030, 1, 10, 9, 0);
    private static final LocalDate BASE = REQUESTED_AT.toLocalDate();

    @Autowired
    ProductRepository productRepository;
    @Autowired
    AllocationBatchService batchService;
    @MockitoSpyBean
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
    @Autowired
    PickingRepository pickingRepository;

    private Organization org;
    private Organization otherOrg;
    private Product product;
    private Customer customer;
    private Long userId;
    private final List<Long> orderIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        stock.reset();
        org = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "일괄 할당 " + UUID.randomUUID()));
        otherOrg = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "다른 조직 " + UUID.randomUUID()));
        product = productRepository.save(Product.builder()
                .organization(org).sku("SKU-BATCH").name("일괄 상품").storageType(StorageType.CHILLED).build());
        customer = customerRepository.save(Customer.create(org, "C001", "일괄 출고처", null));
        userId = userRepository.save(User.builder()
                .loginId("batch-tester-" + org.getId())
                .encodedPassword("test-hash")
                .name("일괄 테스트")
                .organization(org)
                .build()).getId();
    }

    @AfterEach
    void cleanUp() {
        Mockito.reset(allocationService);
        cleanUpForeign();
        for (Long orderId : orderIds) {
            pickingRepository.findByOutboundOrderId(orderId).ifPresent(pickingRepository::delete);
            allocationRepository.deleteAll(
                    allocationRepository.findByOutboundOrderIdAndOutboundOrderOrganizationId(orderId, org.getId()));
            outboundOrderRepository.deleteById(orderId);
        }
        orderIds.clear();
        auditLogRepository.deleteAll(auditLogRepository.searchByOrganization(org.getId(), Pageable.unpaged()).getContent());
        userRepository.deleteById(userId);
        customerRepository.deleteById(customer.getId());
        stock.removeRowsOf(org.getId());
        productRepository.deleteById(product.getId());
        organizationRepository.deleteById(org.getId());
        organizationRepository.deleteById(otherOrg.getId());
        stock.reset();
    }

    private Long newOrder(int quantity, OutboundPriority priority, int daysLater) {
        OutboundOrder order = OutboundOrder.create(org, customer, REQUESTED_AT.plusDays(daysLater));
        order.addLine(product, quantity);
        order.changePriority(priority);
        Long id = outboundOrderRepository.save(order).getId();
        orderIds.add(id);
        return id;
    }

    private AllocationRes.BatchDto run(Long... ids) {
        return batchService.allocateBatch(org.getId(), userId, new AllocationReq.BatchDto(List.of(ids)));
    }

    private int allocatedQuantity(Long orderId) {
        return allocationRepository.findByOutboundOrderIdAndOutboundOrderOrganizationId(orderId, org.getId())
                .stream().mapToInt(Allocation::getQuantity).sum();
    }

    private void lot(int quantity) {
        stock.addLot(1, 1, product.getId(), BASE.plusDays(30), quantity);
    }

    @Test
    void 재고가_충분하면_모두_ALLOCATED이고_건수가_맞다() {
        lot(100);
        Long first = newOrder(10, OutboundPriority.NORMAL, 1);
        Long second = newOrder(20, OutboundPriority.NORMAL, 2);

        AllocationRes.BatchDto res = run(first, second);

        assertThat(res.requested()).isEqualTo(2);
        assertThat(res.allocated()).isEqualTo(2);
        assertThat(res.waiting() + res.skipped() + res.failed()).isZero();
        assertThat(res.items()).extracting(AllocationRes.BatchItemDto::outcome)
                .containsOnly(AllocationRes.BatchOutcome.ALLOCATED);
        assertThat(allocatedQuantity(first)).isEqualTo(10);
        assertThat(allocatedQuantity(second)).isEqualTo(20);
    }

    @Test
    void 요청한_순서와_상관없이_출고일_긴급_순으로_처리한다() {
        lot(100);
        Long low = newOrder(10, OutboundPriority.LOW, 1);
        Long normalLate = newOrder(10, OutboundPriority.NORMAL, 5);
        Long high = newOrder(10, OutboundPriority.HIGH, 9);
        Long normalSoon = newOrder(10, OutboundPriority.NORMAL, 2);
        Long highSoon = newOrder(10, OutboundPriority.HIGH, 2);

        AllocationRes.BatchDto res = run(low, normalLate, high, normalSoon, highSoon);

        assertThat(res.items()).extracting(AllocationRes.BatchItemDto::outboundOrderId)
                .containsExactly(low, highSoon, normalSoon, normalLate, high);
    }

    @Test
    void 재고가_모자라면_앞_요청이_먼저_가져가고_뒤_요청은_WAITING_STOCK이다() {
        lot(10);
        Long early = newOrder(8, OutboundPriority.LOW, 1);
        Long urgentLater = newOrder(8, OutboundPriority.HIGH, 9);

        AllocationRes.BatchDto res = run(urgentLater, early);

        assertThat(res.items()).extracting(AllocationRes.BatchItemDto::outboundOrderId)
                .containsExactly(early, urgentLater);
        assertThat(res.items()).extracting(AllocationRes.BatchItemDto::outcome)
                .containsExactly(AllocationRes.BatchOutcome.ALLOCATED, AllocationRes.BatchOutcome.WAITING_STOCK);
        assertThat(res.items()).extracting(AllocationRes.BatchItemDto::allocatedQuantity).containsExactly(8, 2);
        assertThat(res.allocated()).isEqualTo(1);
        assertThat(res.waiting()).isEqualTo(1);
        assertThat(stock.balance(1).getAvailable()).isZero();
        assertThat(stock.balance(1).getAllocated()).isEqualTo(10);
    }

    @Test
    void 없는_요청과_다른_조직의_요청은_같은_문구로_건너뛴다() {
        lot(100);
        Long mine = newOrder(10, OutboundPriority.NORMAL, 1);
        Long foreign = foreignOrder();

        AllocationRes.BatchDto res = run(mine, 999_999L, foreign);

        assertThat(res.requested()).isEqualTo(3);
        assertThat(res.allocated()).isEqualTo(1);
        assertThat(res.skipped()).isEqualTo(2);
        List<AllocationRes.BatchItemDto> skipped = res.items().stream()
                .filter(item -> item.outcome() == AllocationRes.BatchOutcome.SKIPPED).toList();
        assertThat(skipped).extracting(AllocationRes.BatchItemDto::outboundOrderId).containsExactly(999_999L, foreign);
        assertThat(skipped).extracting(AllocationRes.BatchItemDto::message).containsOnly("할당할 수 있는 출고 요청이 아닙니다.");
        assertThat(allocatedQuantity(foreign)).isZero();
    }

    @Test
    void 이미_할당된_요청은_다시_할당하지_않고_건너뛴다() {
        lot(100);
        Long done = newOrder(10, OutboundPriority.NORMAL, 1);
        run(done);

        AllocationRes.BatchDto res = run(done);

        assertThat(res.skipped()).isEqualTo(1);
        assertThat(res.items().getFirst().outcome()).isEqualTo(AllocationRes.BatchOutcome.SKIPPED);
        assertThat(allocatedQuantity(done)).isEqualTo(10);
        assertThat(stock.balance(1).getAllocated()).isEqualTo(10);
    }

    @Test
    void 같은_id를_여러_번_보내도_한_번만_처리한다() {
        lot(100);
        Long id = newOrder(10, OutboundPriority.NORMAL, 1);

        AllocationRes.BatchDto res = run(id, id, id);

        assertThat(res.requested()).isEqualTo(1);
        assertThat(res.items()).hasSize(1);
        assertThat(allocatedQuantity(id)).isEqualTo(10);
    }

    @Test
    void 한_요청이_실패해도_앞_요청의_할당은_남고_뒤_요청은_계속_처리한다() {
        lot(100);
        Long first = newOrder(10, OutboundPriority.HIGH, 1);
        Long broken = newOrder(10, OutboundPriority.NORMAL, 2);
        Long last = newOrder(10, OutboundPriority.LOW, 3);
        Mockito.doThrow(new ApiException(ErrorCode.INVALID_STATE, "할당할 수 없는 상태의 출고 요청입니다."))
                .when(allocationService).allocate(org.getId(), userId, broken);

        AllocationRes.BatchDto res = run(first, broken, last);

        assertThat(res.items()).extracting(AllocationRes.BatchItemDto::outcome)
                .containsExactly(AllocationRes.BatchOutcome.ALLOCATED, AllocationRes.BatchOutcome.FAILED,
                        AllocationRes.BatchOutcome.ALLOCATED);
        assertThat(res.items().get(1).message()).isEqualTo("할당할 수 없는 상태의 출고 요청입니다.");
        assertThat(res.allocated()).isEqualTo(2);
        assertThat(res.failed()).isEqualTo(1);
        assertThat(allocatedQuantity(first)).isEqualTo(10);
        assertThat(allocatedQuantity(broken)).isZero();
        assertThat(allocatedQuantity(last)).isEqualTo(10);
        assertThat(stock.balance(1).getAllocated()).isEqualTo(20);
        assertThat(outboundOrderRepository.findById(first).orElseThrow().getStatus()).isEqualTo(OutboundStatus.ALLOCATED);
    }

    @Test
    void 잠금_충돌은_그_요청만_FAILED로_두고_계속한다() {
        lot(100);
        Long first = newOrder(10, OutboundPriority.HIGH, 1);
        Long conflicted = newOrder(10, OutboundPriority.NORMAL, 2);
        Long last = newOrder(10, OutboundPriority.LOW, 3);
        Mockito.doThrow(new CannotAcquireLockException("lock timeout"))
                .when(allocationService).allocate(org.getId(), userId, conflicted);

        AllocationRes.BatchDto res = run(first, conflicted, last);

        assertThat(res.items()).extracting(AllocationRes.BatchItemDto::outcome)
                .containsExactly(AllocationRes.BatchOutcome.ALLOCATED, AllocationRes.BatchOutcome.FAILED,
                        AllocationRes.BatchOutcome.ALLOCATED);
        assertThat(res.items().get(1).message()).contains("다시 시도");
    }

    @Test
    void 예상하지_못한_예외는_숨기지_않고_밖으로_던진다() {
        lot(100);
        Long id = newOrder(10, OutboundPriority.NORMAL, 1);
        Mockito.doThrow(new IllegalStateException("예상 밖 오류"))
                .when(allocationService).allocate(org.getId(), userId, id);

        assertThatThrownBy(() -> run(id))
                .isInstanceOf(IllegalStateException.class);
    }

    private Long foreignOrder() {
        Customer foreignCustomer = customerRepository.save(Customer.create(otherOrg, "C-F", "다른 출고처", null));
        Product foreignProduct = productRepository.save(Product.builder()
                .organization(otherOrg).sku("SKU-F").name("다른 상품").storageType(StorageType.CHILLED).build());
        OutboundOrder order = OutboundOrder.create(otherOrg, foreignCustomer, REQUESTED_AT);
        order.addLine(foreignProduct, 5);
        Long id = outboundOrderRepository.save(order).getId();
        foreignCleanup.add(new Long[]{id, foreignCustomer.getId(), foreignProduct.getId()});
        return id;
    }

    private final List<Long[]> foreignCleanup = new ArrayList<>();

    // 다른 조직을 지우기 전에 부르는 뒷정리
    private void cleanUpForeign() {
        for (Long[] ids : foreignCleanup) {
            outboundOrderRepository.deleteById(ids[0]);
            customerRepository.deleteById(ids[1]);
            productRepository.deleteById(ids[2]);
        }
        foreignCleanup.clear();
    }
}
