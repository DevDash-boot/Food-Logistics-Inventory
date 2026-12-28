package com.foodlogistics.outbound.outboundOrder;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.audit.AuditLogRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 출고 요청을 한 번에 바꾸다 실패하면 앞의 변경도 남지 않는지 확인한다. (#8)
// 실제 롤백이 필요해 테스트 트랜잭션을 쓰지 않고, 끝나면 직접 정리한다.
@SpringBootTest
@Import(ShippableStockTestConfig.class)
class OutboundOrderUpdateRollbackTest {

    private static final LocalDateTime REQUESTED_AT = LocalDate.now(ZoneId.of("Asia/Seoul")).plusDays(7).atTime(9, 0);

    @Autowired
    OutboundOrderService outboundOrderService;
    @Autowired
    OutboundOrderRepository outboundOrderRepository;
    @Autowired
    ProductRepository productRepository;
    @Autowired
    CustomerRepository customerRepository;
    @Autowired
    UserRepository userRepository;
    @Autowired
    OrganizationRepository organizationRepository;
    @Autowired
    AuditLogRepository auditLogRepository;

    private Organization organization;
    private Product product;
    private Customer customer;
    private Long userId;
    private OutboundOrderRes.OrderDto created;

    @BeforeEach
    void setUp() {
        organization = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "출고 변경 롤백 " + UUID.randomUUID()));
        product = productRepository.save(Product.builder().status(InventoryStatus.ACTIVE)
                .organization(organization).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build());
        customer = customerRepository.save(Customer.create(organization, "C001", "롤백 출고처", null));
        userId = userRepository.save(User.builder()
                .loginId("order-update-" + organization.getId())
                .encodedPassword("test-hash")
                .name("출고 변경 테스트")
                .organization(organization)
                .build()).getId();
        created = outboundOrderService.create(organization.getId(), userId, new OutboundOrderReq.CreateDto(
                REQUESTED_AT, customer.getId(), List.of(new OutboundOrderReq.LineDto(product.getId(), 20)), null));
    }

    @AfterEach
    void cleanUp() {
        outboundOrderRepository.deleteById(created.id());
        auditLogRepository.deleteAll(
                auditLogRepository.searchByOrganization(organization.getId(), Pageable.unpaged()).getContent());
        userRepository.deleteById(userId);
        customerRepository.deleteById(customer.getId());
        productRepository.deleteById(product.getId());
        organizationRepository.deleteById(organization.getId());
    }

    @Test
    void 뒤의_라인이_잘못되면_요청일과_앞의_수량도_바뀌지_않는다() {
        Long lineId = created.lines().getFirst().id();

        assertThatThrownBy(() -> outboundOrderService.update(organization.getId(), userId, created.id(),
                new OutboundOrderReq.UpdateDto(REQUESTED_AT.plusDays(3), null, OutboundPriority.HIGH, List.of(
                        new OutboundOrderReq.UpdateLineDto(lineId, 30),
                        new OutboundOrderReq.UpdateLineDto(Long.MAX_VALUE, 5)))))
                .isInstanceOf(ApiException.class);

        OutboundOrderRes.OrderDto saved = outboundOrderService.detail(organization.getId(), created.id());
        assertThat(saved.requestedDate()).isEqualTo(REQUESTED_AT);
        assertThat(saved.priority()).isEqualTo(OutboundPriority.NORMAL);
        assertThat(saved.lines().getFirst().requestedQuantity()).isEqualTo(20);
        assertThat(auditLogRepository.searchByOrganization(organization.getId(), Pageable.unpaged()).getContent())
                .extracting(log -> log.getAction()).containsExactly("OUTBOUND_REQUESTED");
    }
}
