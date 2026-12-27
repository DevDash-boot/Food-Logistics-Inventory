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

// 부족 사유 통계 서비스(shortReasons)를 확인한다. 쿼리 자체는 PickingShortReasonQueryTest가 확인한다. (#9)
@SpringBootTest
@Import(AllocationTestConfig.class)
@Transactional
@DisableForeignKeys
class PickingShortReasonServiceTest {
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

    @Autowired
    PickingService pickingService;

    @Test
    void 사유별_통계를_응답_형태로_돌려준다() {
        task(organization, PickingStatus.COMPLETED, DAY, line(10, 7, "재고 없음"), line(10, 4, "재고 없음"), line(10, 0, "파손"));

        List<PickingRes.ShortReasonDto> res = pickingService.shortReasons(organization.getId(), null, null);

        assertThat(res).extracting(PickingRes.ShortReasonDto::reason).containsExactly("재고 없음", "파손");
        assertThat(res.get(0).lineCount()).isEqualTo(2);
        assertThat(res.get(0).shortQuantity()).isEqualTo(9);
        assertThat(res.get(1).shortQuantity()).isEqualTo(10);
    }

    @Test
    void 날짜_조건은_하루_단위로_포함한다() {
        task(organization, PickingStatus.COMPLETED, LocalDateTime.of(2026, 12, 9, 23, 59), line(10, 9, "어제"));
        task(organization, PickingStatus.COMPLETED, LocalDateTime.of(2026, 12, 10, 0, 0), line(10, 9, "시작일"));
        task(organization, PickingStatus.COMPLETED, LocalDateTime.of(2026, 12, 11, 23, 59), line(10, 9, "종료일"));
        task(organization, PickingStatus.COMPLETED, LocalDateTime.of(2026, 12, 12, 0, 0), line(10, 9, "다음날"));

        List<PickingRes.ShortReasonDto> res = pickingService.shortReasons(organization.getId(),
                LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 11));

        assertThat(res).extracting(PickingRes.ShortReasonDto::reason).containsExactlyInAnyOrder("시작일", "종료일");
    }

    @Test
    void 시작일이_종료일보다_늦으면_400이다() {
        assertThatThrownBy(() -> pickingService.shortReasons(organization.getId(),
                LocalDate.of(2026, 12, 11), LocalDate.of(2026, 12, 10)))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED));
    }

    @Test
    void 해당하는_것이_없으면_빈_목록이다() {
        assertThat(pickingService.shortReasons(organization.getId(), null, null)).isEmpty();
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
}
