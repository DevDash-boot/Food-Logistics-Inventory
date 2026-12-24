package com.foodlogistics.outbound.picking;

import com.foodlogistics.common.DisableForeignKeys;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.outbound.allocation.Allocation;
import com.foodlogistics.outbound.allocation.AllocationFixture;
import com.foodlogistics.outbound.allocation.AllocationRepository;
import com.foodlogistics.outbound.allocation.AllocationTestConfig;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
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

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 생산성 일자별 추이 서비스(dailyProductivity)를 확인한다. (#9)
@SpringBootTest
@Import(AllocationTestConfig.class)
@Transactional
@DisableForeignKeys
class PickingDailyProductivityServiceTest {
    @jakarta.persistence.PersistenceContext
    jakarta.persistence.EntityManager em;


    private static final LocalDateTime DAY = LocalDateTime.of(2026, 12, 10, 10, 0);

    @Autowired
    OrganizationRepository organizationRepository;
    @Autowired
    CustomerRepository customerRepository;
    @Autowired
    ProductRepository productRepository;
    @Autowired
    OutboundOrderRepository outboundOrderRepository;
    @Autowired
    AllocationRepository allocationRepository;
    @Autowired
    PickingRepository pickingRepository;

    private Organization organization;
    private Product product;
    private Customer customer;

    @BeforeEach
    void setUp() {
        organization = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "부족 사유 조직"));
        product = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build());
        customer = customerRepository.save(Customer.create(organization, "C001", "테스트 출고처", null));
        worker = user("daily-worker");
        colleague = user("daily-colleague");
    }

    @Autowired
    PickingService pickingService;
    @Autowired
    UserRepository userRepository;

    private User worker;
    private User colleague;

    @Test
    void 날짜별로_건수_평균_시간_부족_비율을_센다() {
        // 12/10: 600초 작업(라인 2개 중 1개 부족) + 1200초 작업(라인 1개, 정상) → 2건, 평균 900초, 부족 1/3
        task(worker, LocalDateTime.of(2026, 12, 10, 9, 0), LocalDateTime.of(2026, 12, 10, 9, 10), line(10, 9, "파손"), line(10, 10, null));
        task(worker, LocalDateTime.of(2026, 12, 10, 13, 0), LocalDateTime.of(2026, 12, 10, 13, 20), line(10, 10, null));

        List<PickingRes.DailyProductivityDto> res = pickingService.dailyProductivity(
                organization.getId(), LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 10), null);

        assertThat(res).hasSize(1);
        assertThat(res.get(0).date()).isEqualTo(LocalDate.of(2026, 12, 10));
        assertThat(res.get(0).completedCount()).isEqualTo(2);
        assertThat(res.get(0).averageSeconds()).isEqualTo(900);
        assertThat(res.get(0).shortRate()).isEqualTo(1.0 / 3);
    }

    @Test
    void 작업이_없는_날은_0으로_채우고_날짜_오름차순이다() {
        task(worker, LocalDateTime.of(2026, 12, 11, 9, 0), LocalDateTime.of(2026, 12, 11, 9, 5), line(10, 10, null));

        List<PickingRes.DailyProductivityDto> res = pickingService.dailyProductivity(
                organization.getId(), LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 12), null);

        assertThat(res).extracting(PickingRes.DailyProductivityDto::date)
                .containsExactly(LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 11), LocalDate.of(2026, 12, 12));
        assertThat(res).extracting(PickingRes.DailyProductivityDto::completedCount).containsExactly(0L, 1L, 0L);
        assertThat(res.get(0).averageSeconds()).isZero();
        assertThat(res.get(0).shortRate()).isZero();
    }

    @Test
    void 기간_밖의_완료는_세지_않고_경계일은_포함한다() {
        task(worker, LocalDateTime.of(2026, 12, 9, 23, 0), LocalDateTime.of(2026, 12, 9, 23, 59), line(10, 10, null));
        task(worker, LocalDateTime.of(2026, 12, 10, 0, 0), LocalDateTime.of(2026, 12, 10, 0, 10), line(10, 10, null));
        task(worker, LocalDateTime.of(2026, 12, 11, 23, 0), LocalDateTime.of(2026, 12, 11, 23, 59), line(10, 10, null));
        task(worker, LocalDateTime.of(2026, 12, 12, 0, 0), LocalDateTime.of(2026, 12, 12, 0, 10), line(10, 10, null));

        List<PickingRes.DailyProductivityDto> res = pickingService.dailyProductivity(
                organization.getId(), LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 11), null);

        assertThat(res).extracting(PickingRes.DailyProductivityDto::completedCount).containsExactly(1L, 1L);
    }

    @Test
    void 작업자를_지정하면_그_작업자만_센다() {
        task(worker, LocalDateTime.of(2026, 12, 10, 9, 0), LocalDateTime.of(2026, 12, 10, 9, 10), line(10, 10, null));
        task(colleague, LocalDateTime.of(2026, 12, 10, 10, 0), LocalDateTime.of(2026, 12, 10, 10, 10), line(10, 10, null));

        LocalDate day = LocalDate.of(2026, 12, 10);
        assertThat(pickingService.dailyProductivity(organization.getId(), day, day, null).get(0).completedCount()).isEqualTo(2);
        assertThat(pickingService.dailyProductivity(organization.getId(), day, day, worker.getId()).get(0).completedCount()).isEqualTo(1);
        assertThat(pickingService.dailyProductivity(organization.getId(), day, day, 999_999L).get(0).completedCount()).isZero();
    }

    @Test
    void 기간_조건이_없거나_잘못되면_400이다() {
        LocalDate day = LocalDate.of(2026, 12, 10);
        expect400(() -> pickingService.dailyProductivity(organization.getId(), null, day, null));
        expect400(() -> pickingService.dailyProductivity(organization.getId(), day, null, null));
        expect400(() -> pickingService.dailyProductivity(organization.getId(), day.plusDays(1), day, null));
    }

    @Test
    void 기간은_92일까지만_허용한다() {
        LocalDate from = LocalDate.of(2026, 1, 1);
        assertThat(pickingService.dailyProductivity(organization.getId(), from, from.plusDays(91), null)).hasSize(92);
        expect400(() -> pickingService.dailyProductivity(organization.getId(), from, from.plusDays(92), null));
    }

    private void expect400(Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED));
    }

    private User user(String loginId) {
        return userRepository.save(User.builder().loginId(loginId + "-" + organization.getId())
                .encodedPassword("test-hash").name(loginId).organization(organization).build());
    }

    // ---------- 준비 ----------

    private record LineSpec(int allocated, int picked, String reason) {}

    private LineSpec line(int allocated, int picked, String reason) {
        return new LineSpec(allocated, picked, reason);
    }

    private void task(User assignee, LocalDateTime startedAt, LocalDateTime completedAt, LineSpec... lines) {
        OutboundOrder order = OutboundOrder.create(organization, customer, LocalDateTime.now().plusDays(7));
        order.addLine(product, 100);
        outboundOrderRepository.save(order);
        PickingTask task = PickingTask.create(order);
        for (LineSpec spec : lines) {
            Allocation allocation = allocationRepository.save(
                    AllocationFixture.create(em, order, order.getLines().get(0), spec.allocated()));
            task.addLine(allocation);
        }
        ReflectionTestUtils.setField(task, "status", PickingStatus.COMPLETED);
        ReflectionTestUtils.setField(task, "assignee", assignee);
        ReflectionTestUtils.setField(task, "startedAt", startedAt);
        ReflectionTestUtils.setField(task, "completedAt", completedAt);
        pickingRepository.save(task);
        for (int i = 0; i < lines.length; i++) {
            task.getLines().get(i).pick(lines[i].picked(), lines[i].reason());
        }
        pickingRepository.flush();
    }
}
