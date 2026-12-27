package com.foodlogistics.outbound.picking;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.outbound.allocation.AllocationTestConfig;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// 소요 시간 이상 감지 쿼리 테스트
@SpringBootTest
@Import(AllocationTestConfig.class)
@Transactional
class PickingDelayQueryTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 18, 12, 0);

    @Autowired
    OrganizationRepository organizationRepository;
    @Autowired
    CustomerRepository customerRepository;
    @Autowired
    ProductRepository productRepository;
    @Autowired
    OutboundOrderRepository outboundOrderRepository;
    @Autowired
    PickingRepository pickingRepository;
    @Autowired
    UserRepository userRepository;

    private Organization organization;
    private Product product;
    private Customer customer;
    private User worker;

    @BeforeEach
    void setUp() {
        organization = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "소요 시간 조직"));
        product = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build());
        customer = customerRepository.save(Customer.create(organization, "C001", "테스트 출고처", null));
        worker = user(organization, "delay-worker");
    }

    // ---------- findStalled ----------

    @Test
    void 기준_시각_이전에_시작한_진행_중_작업만_오래된_순으로_나온다() {
        Long old = task(organization, customer, worker, PickingStatus.IN_PROGRESS, NOW.minusHours(5), null).getId();
        Long older = task(organization, customer, worker, PickingStatus.IN_PROGRESS, NOW.minusHours(9), null).getId();
        task(organization, customer, worker, PickingStatus.IN_PROGRESS, NOW.minusMinutes(10), null);

        List<PickingTask> stalled = pickingRepository.findStalled(organization.getId(), NOW.minusHours(1));

        assertThat(stalled).extracting(PickingTask::getId).containsExactly(older, old);
        assertThat(stalled.get(0).getAssignee().getName()).isEqualTo("delay-worker");
    }

    @Test
    void 진행_중이_아닌_작업은_나오지_않는다() {
        task(organization, customer, worker, PickingStatus.COMPLETED, NOW.minusHours(9), NOW.minusHours(8));
        task(organization, customer, null, PickingStatus.PENDING, null, null);

        assertThat(pickingRepository.findStalled(organization.getId(), NOW)).isEmpty();
    }

    @Test
    void 다른_조직의_작업은_나오지_않는다() {
        Organization other = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "다른 조직"));
        Customer otherCustomer = customerRepository.save(Customer.create(other, "C001", "다른 출고처", null));
        task(other, otherCustomer, user(other, "other-worker"), PickingStatus.IN_PROGRESS, NOW.minusHours(9), null);

        assertThat(pickingRepository.findStalled(organization.getId(), NOW)).isEmpty();
    }

    // ---------- findDurationRows ----------

    @Test
    void 완료_시각_기간의_완료_작업만_시각과_함께_나온다() {
        Long inRange = task(organization, customer, worker, PickingStatus.COMPLETED,
                LocalDateTime.of(2026, 12, 10, 9, 0), LocalDateTime.of(2026, 12, 10, 9, 30)).getId();
        task(organization, customer, worker, PickingStatus.COMPLETED,
                LocalDateTime.of(2026, 12, 9, 9, 0), LocalDateTime.of(2026, 12, 9, 9, 30));
        task(organization, customer, worker, PickingStatus.COMPLETED,
                LocalDateTime.of(2026, 12, 11, 0, 0), LocalDateTime.of(2026, 12, 11, 0, 30));
        task(organization, customer, worker, PickingStatus.IN_PROGRESS, LocalDateTime.of(2026, 12, 10, 9, 0), null);

        List<PickingRepository.DurationRow> rows = pickingRepository.findDurationRows(organization.getId(),
                LocalDateTime.of(2026, 12, 10, 0, 0), LocalDateTime.of(2026, 12, 11, 0, 0));

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).taskId()).isEqualTo(inRange);
        assertThat(rows.get(0).assigneeId()).isEqualTo(worker.getId());
        assertThat(rows.get(0).assigneeName()).isEqualTo("delay-worker");
        assertThat(rows.get(0).outboundOrderId()).isNotNull();
        assertThat(rows.get(0).startedAt()).isEqualTo(LocalDateTime.of(2026, 12, 10, 9, 0));
        assertThat(rows.get(0).completedAt()).isEqualTo(LocalDateTime.of(2026, 12, 10, 9, 30));
    }

    @Test
    void 다른_조직의_완료_작업은_나오지_않는다() {
        Organization other = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "다른 조직"));
        Customer otherCustomer = customerRepository.save(Customer.create(other, "C001", "다른 출고처", null));
        task(other, otherCustomer, user(other, "other-worker"), PickingStatus.COMPLETED,
                LocalDateTime.of(2026, 12, 10, 9, 0), LocalDateTime.of(2026, 12, 10, 9, 30));

        assertThat(pickingRepository.findDurationRows(organization.getId(),
                LocalDateTime.of(2026, 12, 1, 0, 0), LocalDateTime.of(2026, 12, 31, 0, 0))).isEmpty();
    }

    // ---------- 준비 ----------

    private PickingTask task(Organization org, Customer orderCustomer, User assignee, PickingStatus status,
                             LocalDateTime startedAt, LocalDateTime completedAt) {
        OutboundOrder order = OutboundOrder.create(org, orderCustomer, LocalDateTime.now().plusDays(7));
        order.addLine(product, 10);
        outboundOrderRepository.save(order);
        PickingTask task = PickingTask.create(order);
        ReflectionTestUtils.setField(task, "status", status);
        ReflectionTestUtils.setField(task, "assignee", assignee);
        ReflectionTestUtils.setField(task, "startedAt", startedAt);
        ReflectionTestUtils.setField(task, "completedAt", completedAt);
        return pickingRepository.save(task);
    }

    private User user(Organization org, String name) {
        return userRepository.save(User.builder().loginId(name + "-" + org.getId())
                .encodedPassword("test-hash").name(name).organization(org).build());
    }
}
