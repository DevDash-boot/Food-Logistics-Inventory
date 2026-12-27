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
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderReq;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderService;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 할당이 남아 있는 출고 요청의 수정·취소 차단 (이슈 #6 할 일 9)
// 부분 할당 요청은 상태가 WAITING_STOCK이어도 ALLOCATED 할당이 남아 있으면 수정·취소를 막는다.
@SpringBootTest
@Import(AllocationTestConfig.class)
@Transactional
@DisableForeignKeys
class OutboundOrderAllocationGuardTest {

    private static final LocalDateTime REQUESTED_AT = LocalDateTime.of(2030, 1, 10, 9, 0);
    private static final LocalDate BASE = REQUESTED_AT.toLocalDate();

    @Autowired
    ProductRepository productRepository;
    private Product product;

    @Autowired
    OutboundOrderService outboundOrderService;

    @Autowired
    AllocationService allocationService;

    @Autowired
    OutboundOrderRepository outboundOrderRepository;

    @Autowired
    OrganizationRepository organizationRepository;

    @Autowired
    CustomerRepository customerRepository;

    @Autowired
    UserRepository userRepository;

    @Autowired
    FakeAllocationStockPort stock;

    private Organization org;
    // 수정·취소는 감사 로그를 남기므로 조직에 속한 실제 사용자가 필요하다.
    private Long userId;
    private OutboundOrder partiallyAllocated;
    private Long lineId;

    @BeforeEach
    void setUp() {
        stock.reset();
        org = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "수정 차단 테스트 조직"));
        product = productRepository.save(Product.builder()
                .organization(org).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build());
        userId = userRepository.save(User.builder()
                .loginId("guard-tester-" + org.getId())
                .encodedPassword("test-hash")
                .name("수정 차단 테스트")
                .organization(org)
                .build()).getId();
        Customer customer = customerRepository.save(Customer.create(org, "C001", "테스트 출고처", null));
        stock.addLot(1, 1, product.getId(), BASE.plusDays(30), 50);

        // 재고 50개에 70개를 요청해 부분 할당(WAITING_STOCK) 상태로 만든다.
        OutboundOrder order = OutboundOrder.create(org, customer, REQUESTED_AT);
        order.addLine(product, 70);
        partiallyAllocated = outboundOrderRepository.save(order);
        lineId = partiallyAllocated.getLines().get(0).getId();
        allocationService.allocate(org.getId(), userId, partiallyAllocated.getId());
        assertThat(partiallyAllocated.getStatus()).isEqualTo(OutboundStatus.WAITING_STOCK);
    }

    private void assertInvalidState(Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_STATE);
    }

    @Test
    void 부분_할당이_남아_있으면_수량_수정은_INVALID_STATE() {
        assertInvalidState(() -> outboundOrderService.changeQuantity(org.getId(), userId, partiallyAllocated.getId(), lineId,
                new OutboundOrderReq.ChangeQuantityDto(30)));

        assertThat(stock.balance(1).getAllocated()).isEqualTo(50);
    }

    @Test
    void 부분_할당이_남아_있으면_취소는_INVALID_STATE이고_할당_재고가_유지된다() {
        assertInvalidState(() -> outboundOrderService.cancel(org.getId(), userId, partiallyAllocated.getId()));

        assertThat(partiallyAllocated.getStatus()).isEqualTo(OutboundStatus.WAITING_STOCK);
        assertThat(stock.balance(1).getAllocated()).isEqualTo(50);
    }

    @Test
    void 할당을_해제하면_다시_수량을_수정하고_취소할_수_있다() {
        allocationService.release(org.getId(), userId, partiallyAllocated.getId());

        outboundOrderService.changeQuantity(org.getId(), userId, partiallyAllocated.getId(), lineId,
                new OutboundOrderReq.ChangeQuantityDto(30));
        outboundOrderService.cancel(org.getId(), userId, partiallyAllocated.getId());

        assertThat(partiallyAllocated.getStatus()).isEqualTo(OutboundStatus.CANCELLED);
    }
}
