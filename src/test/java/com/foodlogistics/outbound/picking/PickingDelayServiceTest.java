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

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 소요 시간 이상 감지 서비스 테스트
@SpringBootTest
@Import(AllocationTestConfig.class)
@Transactional
class PickingDelayServiceTest {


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

    @Autowired
    PickingService pickingService;
    @Autowired
    Clock outboundClock;

    private LocalDateTime now() {
        return LocalDateTime.now(outboundClock);
    }

    // ---------- stalledTasks ----------

    @Test
    void 기준_분을_넘긴_진행_중_작업만_경과_분과_함께_오래된_순으로_나온다() {
        Long older = task(organization, customer, worker, PickingStatus.IN_PROGRESS, now().minusMinutes(300), null).getId();
        Long old = task(organization, customer, worker, PickingStatus.IN_PROGRESS, now().minusMinutes(90), null).getId();
        task(organization, customer, worker, PickingStatus.IN_PROGRESS, now().minusMinutes(10), null);

        List<PickingRes.StalledTaskDto> res = pickingService.stalledTasks(organization.getId(), 60);

        assertThat(res).extracting(PickingRes.StalledTaskDto::taskId).containsExactly(older, old);
        assertThat(res.get(0).elapsedMinutes()).isBetween(299L, 301L);
        assertThat(res.get(1).elapsedMinutes()).isBetween(89L, 91L);
        assertThat(res.get(0).assigneeName()).isEqualTo("delay-worker");
        assertThat(res.get(0).assigneeId()).isEqualTo(worker.getId());
    }

    @Test
    void 기준_분이_작을수록_더_많이_나온다() {
        task(organization, customer, worker, PickingStatus.IN_PROGRESS, now().minusMinutes(30), null);

        assertThat(pickingService.stalledTasks(organization.getId(), 60)).isEmpty();
        assertThat(pickingService.stalledTasks(organization.getId(), 10)).hasSize(1);
    }

    @Test
    void 기준_분이_1보다_작으면_400이다() {
        expect400(() -> pickingService.stalledTasks(organization.getId(), 0));
        expect400(() -> pickingService.stalledTasks(organization.getId(), -5));
    }

    // ---------- slowTasks ----------

    @Test
    void 평균의_배수를_넘긴_작업만_긴_순으로_나온다() {
        // 평균의 2배를 넘는 작업 한 건
        for (int i = 0; i < 3; i++) {
            task(organization, customer, worker, PickingStatus.COMPLETED,
                    LocalDateTime.of(2026, 12, 10, 9, 0), LocalDateTime.of(2026, 12, 10, 9, 10));
        }
        Long slow = task(organization, customer, worker, PickingStatus.COMPLETED,
                LocalDateTime.of(2026, 12, 10, 10, 0), LocalDateTime.of(2026, 12, 10, 11, 0)).getId();

        List<PickingRes.SlowTaskDto> res = pickingService.slowTasks(
                organization.getId(), LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 10), 2.0);

        assertThat(res).hasSize(1);
        assertThat(res.get(0).taskId()).isEqualTo(slow);
        assertThat(res.get(0).durationSeconds()).isEqualTo(3600);
        assertThat(res.get(0).averageSeconds()).isEqualTo(1350);
        assertThat(res.get(0).assigneeName()).isEqualTo("delay-worker");
    }

    @Test
    void 배수를_낮추면_더_많이_나오고_긴_순으로_정렬된다() {
        // 배수별 지연 작업 수
        Long mid = task(organization, customer, worker, PickingStatus.COMPLETED,
                LocalDateTime.of(2026, 12, 10, 9, 0), LocalDateTime.of(2026, 12, 10, 9, 30)).getId();
        Long longest = task(organization, customer, worker, PickingStatus.COMPLETED,
                LocalDateTime.of(2026, 12, 10, 10, 0), LocalDateTime.of(2026, 12, 10, 11, 0)).getId();
        for (int i = 0; i < 2; i++) {
            task(organization, customer, worker, PickingStatus.COMPLETED,
                    LocalDateTime.of(2026, 12, 10, 12, 0), LocalDateTime.of(2026, 12, 10, 12, 5));
        }
        LocalDate day = LocalDate.of(2026, 12, 10);

        assertThat(pickingService.slowTasks(organization.getId(), day, day, 2.0))
                .extracting(PickingRes.SlowTaskDto::taskId).containsExactly(longest);
        assertThat(pickingService.slowTasks(organization.getId(), day, day, 1.1))
                .extracting(PickingRes.SlowTaskDto::taskId).containsExactly(longest, mid);
    }

    @Test
    void 작업이_없거나_한_건뿐이면_빈_목록이다() {
        LocalDate day = LocalDate.of(2026, 12, 10);
        assertThat(pickingService.slowTasks(organization.getId(), day, day, 2.0)).isEmpty();

        task(organization, customer, worker, PickingStatus.COMPLETED,
                LocalDateTime.of(2026, 12, 10, 9, 0), LocalDateTime.of(2026, 12, 10, 12, 0));
        assertThat(pickingService.slowTasks(organization.getId(), day, day, 2.0)).isEmpty();
    }

    @Test
    void 기간_밖의_작업은_평균에도_넣지_않는다() {
        // 기간 밖 작업의 평균 제외
        task(organization, customer, worker, PickingStatus.COMPLETED,
                LocalDateTime.of(2026, 12, 9, 0, 0), LocalDateTime.of(2026, 12, 9, 23, 0));
        for (int i = 0; i < 3; i++) {
            task(organization, customer, worker, PickingStatus.COMPLETED,
                    LocalDateTime.of(2026, 12, 10, 9, 0), LocalDateTime.of(2026, 12, 10, 9, 10));
        }
        Long slow = task(organization, customer, worker, PickingStatus.COMPLETED,
                LocalDateTime.of(2026, 12, 10, 10, 0), LocalDateTime.of(2026, 12, 10, 11, 0)).getId();

        assertThat(pickingService.slowTasks(organization.getId(), LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 10), 2.0))
                .extracting(PickingRes.SlowTaskDto::taskId).containsExactly(slow);
    }

    @Test
    void 기간_배수_조건이_잘못되면_400이다() {
        LocalDate day = LocalDate.of(2026, 12, 10);
        expect400(() -> pickingService.slowTasks(organization.getId(), null, day, 2.0));
        expect400(() -> pickingService.slowTasks(organization.getId(), day, null, 2.0));
        expect400(() -> pickingService.slowTasks(organization.getId(), day.plusDays(1), day, 2.0));
        expect400(() -> pickingService.slowTasks(organization.getId(), day, day.plusDays(92), 2.0));
        expect400(() -> pickingService.slowTasks(organization.getId(), day, day, 1.0));
        expect400(() -> pickingService.slowTasks(organization.getId(), day, day, 0.5));
    }

    private void expect400(Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED));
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
