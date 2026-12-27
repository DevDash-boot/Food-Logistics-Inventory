package com.foodlogistics.outbound.picking;

import com.foodlogistics.common.DisableForeignKeys;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.outbound.allocation.Allocation;
import com.foodlogistics.outbound.allocation.AllocationFixture;
import com.foodlogistics.outbound.allocation.AllocationRepository;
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

// 부족 사유 집계 쿼리(findShortReasonRows)를 확인한다. (#9)
@SpringBootTest
@Import(AllocationTestConfig.class)
@Transactional
@DisableForeignKeys
class PickingShortReasonQueryTest {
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
    }

    @Test
    void 사유별로_라인_수와_부족_수량을_건수_많은_순으로_센다() {
        // 할당 10 중 7 피킹(부족 3), 4 피킹(부족 6), 0 피킹(부족 10) / 사유: 재고 없음 2건, 파손 1건
        task(organization, PickingStatus.COMPLETED, DAY, line(10, 7, "재고 없음"), line(10, 4, "재고 없음"), line(10, 0, "파손"));

        List<PickingRepository.ShortReasonRow> rows = rows(organization, null, null);

        assertThat(rows).extracting(PickingRepository.ShortReasonRow::reason).containsExactly("재고 없음", "파손");
        assertThat(rows.get(0).lineCount()).isEqualTo(2);
        assertThat(rows.get(0).shortQuantity()).isEqualTo(9);
        assertThat(rows.get(1).lineCount()).isEqualTo(1);
        assertThat(rows.get(1).shortQuantity()).isEqualTo(10);
    }

    @Test
    void 건수가_같으면_사유순이다() {
        task(organization, PickingStatus.COMPLETED, DAY, line(10, 9, "파손"), line(10, 9, "가나다"));

        assertThat(rows(organization, null, null)).extracting(PickingRepository.ShortReasonRow::reason)
                .containsExactly("가나다", "파손");
    }

    @Test
    void 정상_피킹_라인은_세지_않는다() {
        task(organization, PickingStatus.COMPLETED, DAY, line(10, 10, null), line(10, 9, "파손"));

        assertThat(rows(organization, null, null)).hasSize(1);
    }

    @Test
    void 완료되지_않은_작업은_세지_않는다() {
        task(organization, PickingStatus.IN_PROGRESS, null, line(10, 9, "파손"));

        assertThat(rows(organization, null, null)).isEmpty();
    }

    @Test
    void 완료_시각_기간으로_거른다() {
        task(organization, PickingStatus.COMPLETED, LocalDateTime.of(2026, 12, 9, 23, 59), line(10, 9, "어제"));
        task(organization, PickingStatus.COMPLETED, LocalDateTime.of(2026, 12, 10, 0, 0), line(10, 9, "오늘 시작"));
        task(organization, PickingStatus.COMPLETED, LocalDateTime.of(2026, 12, 10, 23, 59), line(10, 9, "오늘 끝"));
        task(organization, PickingStatus.COMPLETED, LocalDateTime.of(2026, 12, 11, 0, 0), line(10, 9, "내일"));

        List<PickingRepository.ShortReasonRow> rows = rows(organization,
                LocalDateTime.of(2026, 12, 10, 0, 0), LocalDateTime.of(2026, 12, 11, 0, 0));

        assertThat(rows).extracting(PickingRepository.ShortReasonRow::reason).containsExactlyInAnyOrder("오늘 시작", "오늘 끝");
    }

    @Test
    void 다른_조직의_작업은_세지_않는다() {
        Organization other = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "다른 조직"));
        Customer otherCustomer = customerRepository.save(Customer.create(other, "C001", "다른 출고처", null));
        task(other, otherCustomer, PickingStatus.COMPLETED, DAY, line(10, 9, "다른 조직 사유"));
        task(organization, PickingStatus.COMPLETED, DAY, line(10, 9, "우리 사유"));

        assertThat(rows(organization, null, null)).extracting(PickingRepository.ShortReasonRow::reason)
                .containsExactly("우리 사유");
    }

    // ---------- 준비 ----------

    private record LineSpec(int allocated, int picked, String reason) {}

    private LineSpec line(int allocated, int picked, String reason) {
        return new LineSpec(allocated, picked, reason);
    }

    private void task(Organization org, PickingStatus status, LocalDateTime completedAt, LineSpec... lines) {
        task(org, customer, status, completedAt, lines);
    }

    private void task(Organization org, Customer orderCustomer, PickingStatus status, LocalDateTime completedAt, LineSpec... lines) {
        OutboundOrder order = OutboundOrder.create(org, orderCustomer, LocalDateTime.now().plusDays(7));
        order.addLine(product, 100);
        outboundOrderRepository.save(order);
        PickingTask task = PickingTask.create(order);
        for (LineSpec spec : lines) {
            Allocation allocation = allocationRepository.save(
                    AllocationFixture.create(em, order, order.getLines().get(0), spec.allocated()));
            task.addLine(allocation);
        }
        ReflectionTestUtils.setField(task, "status", status);
        ReflectionTestUtils.setField(task, "completedAt", completedAt);
        pickingRepository.save(task);
        for (int i = 0; i < lines.length; i++) {
            task.getLines().get(i).pick(lines[i].picked(), lines[i].reason());
        }
        pickingRepository.flush();
    }

    private List<PickingRepository.ShortReasonRow> rows(Organization org, LocalDateTime from, LocalDateTime toExclusive) {
        return pickingRepository.findShortReasonRows(org.getId(), from, toExclusive);
    }
}
