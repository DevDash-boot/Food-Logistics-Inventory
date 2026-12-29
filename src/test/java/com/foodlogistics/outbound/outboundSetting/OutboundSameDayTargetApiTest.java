package com.foodlogistics.outbound.outboundSetting;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderReq;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRes;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderService;
import com.foodlogistics.outbound.outboundOrder.OutboundPriority;
import com.foodlogistics.outbound.picking.PickingRepository;
import com.foodlogistics.outbound.picking.PickingTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

// 당일 마감 시각에 따른 당일 대상 판정과 피킹 순서
@SpringBootTest
@Transactional
class OutboundSameDayTargetApiTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    private static final LocalDateTime TODAY = LocalDateTime.of(2030, 1, 2, 18, 0);
    private static final LocalDateTime REQUESTED_AT = LocalDateTime.of(2030, 1, 10, 9, 0);

    @MockitoBean(name = "businessClock")
    private Clock clock;

    @Autowired OutboundOrderService outboundOrderService;
    @Autowired OutboundSettingService outboundSettingService;
    @Autowired OutboundOrderRepository outboundOrderRepository;
    @Autowired PickingRepository pickingRepository;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired CustomerRepository customerRepository;
    @Autowired ProductRepository productRepository;
    @Autowired UserRepository userRepository;

    private Organization organization;
    private Customer customer;
    private Product product;
    private Long userId;

    @BeforeEach
    void setUp() {
        at("09:00:00");
        organization = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "당일 판정 조직"));
        customer = customerRepository.save(Customer.create(organization, "C001", "출고처", null));
        product = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-SAMEDAY").name("상품").storageType(StorageType.CHILLED).build());
        ReflectionTestUtils.setField(product, "status", InventoryStatus.ACTIVE);
        userId = userRepository.save(User.builder()
                .loginId("same-day-" + organization.getId())
                .encodedPassword("test-hash")
                .name("당일 판정")
                .organization(organization)
                .build()).getId();
    }

    @Test
    void 마감_직전의_오늘_출고는_당일_대상이다() {
        at("13:59:59");

        assertThat(register(TODAY).sameDayTarget()).isTrue();
    }

    @Test
    void 마감_전에_등록해도_다른_날_출고는_당일_대상이_아니다() {
        at("09:00:00");

        assertThat(register(REQUESTED_AT).sameDayTarget()).isFalse();
    }

    @Test
    void 마감_시각을_늦추면_그때까지_오늘_출고를_받는다() {
        outboundSettingService.changeCutoff(organization.getId(), userId, LocalTime.of(16, 0));
        at("15:59:59");

        assertThat(register(TODAY).sameDayTarget()).isTrue();
    }

    @Test
    void 마감_정각부터는_오늘_출고를_거절하고_내일_출고를_받는다() {
        at("14:00:00");

        assertThatThrownBy(() -> register(TODAY)).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED));
        assertThat(register(TODAY.plusDays(1)).sameDayTarget()).isFalse();
    }

    @Test
    void 마감_시각을_바꿔도_기존_요청의_표시는_유지되고_복사는_다시_판정한다() {
        at("13:00:00");
        Long orderId = register(TODAY).id();

        outboundSettingService.changeCutoff(organization.getId(), userId, LocalTime.of(12, 0));

        assertThat(outboundOrderService.detail(organization.getId(), orderId).sameDayTarget()).isTrue();
        assertThat(outboundOrderService.copy(organization.getId(), userId, orderId, null).sameDayTarget()).isFalse();
    }

    @Test
    void 피킹_목록_순서는_당일_대상_표시에_영향받지_않는다() {
        Long first = task(OutboundPriority.NORMAL, false, REQUESTED_AT);
        Long sameTimeSameDay = task(OutboundPriority.NORMAL, true, REQUESTED_AT);
        Long laterSameDay = task(OutboundPriority.HIGH, true, REQUESTED_AT.plusDays(3));

        assertThat(pickingRepository.search(organization.getId(), null, null, null, PageRequest.of(0, 10)))
                .extracting(PickingTask::getId)
                .containsExactly(first, sameTimeSameDay, laterSameDay);
    }

    @Test
    void 번호순을_고르면_출고일과_우선순위에_상관없이_작업_번호순이다() {
        Long first = task(OutboundPriority.LOW, false, REQUESTED_AT.plusDays(3));
        Long second = task(OutboundPriority.HIGH, false, REQUESTED_AT);

        assertThat(pickingRepository.search(organization.getId(), null, null, null, true, PageRequest.of(0, 10)))
                .extracting(PickingTask::getId)
                .containsExactly(first, second);
    }

    private void at(String time) {
        given(clock.getZone()).willReturn(ZONE);
        given(clock.instant()).willReturn(
                LocalDateTime.parse("2030-01-02T" + time).atZone(ZONE).toInstant());
    }

    private OutboundOrderRes.OrderDto register(LocalDateTime requestedAt) {
        return outboundOrderService.create(organization.getId(), userId, new OutboundOrderReq.CreateDto(
                requestedAt, customer.getId(), List.of(new OutboundOrderReq.LineDto(product.getId(), 1)), null));
    }

    private Long task(OutboundPriority priority, boolean sameDayTarget, LocalDateTime requestedDate) {
        OutboundOrder order = OutboundOrder.create(organization, customer, requestedDate);
        order.changePriority(priority);
        order.markSameDayTarget(sameDayTarget);
        order.addLine(product, 1);
        return pickingRepository.save(PickingTask.create(outboundOrderRepository.save(order))).getId();
    }
}
