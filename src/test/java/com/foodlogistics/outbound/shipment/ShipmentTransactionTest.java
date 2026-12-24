package com.foodlogistics.outbound.shipment;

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
import com.foodlogistics.outbound.allocation.AllocationStatus;
import com.foodlogistics.outbound.allocation.AllocationTestConfig;
import com.foodlogistics.outbound.allocation.FakeAllocationStockPort;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import com.foodlogistics.outbound.picking.PickingRepository;
import com.foodlogistics.outbound.picking.PickingReq;
import com.foodlogistics.outbound.picking.PickingRes;
import com.foodlogistics.outbound.picking.PickingService;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionRepository;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionReq;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionResult;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;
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

// 출고 확정의 롤백과 동시 확정을 확인한다. (#10)
// 실제 커밋·롤백이 필요해 테스트 트랜잭션을 쓰지 않고, 끝나면 직접 정리한다.
@SpringBootTest
@Import({AllocationTestConfig.class, ShipmentTestConfig.class})
@DisableForeignKeys
class ShipmentTransactionTest {

    private static final LocalDateTime REQUESTED_AT = LocalDateTime.of(2030, 1, 10, 9, 0);

    @Autowired
    ProductRepository productRepository;
    private Product product;

    @Autowired
    ShipmentService shipmentService;
    @Autowired
    ShippingInspectionService inspectionService;
    @Autowired
    ShippingInspectionRepository inspectionRepository;
    @Autowired
    PickingService pickingService;
    @Autowired
    PickingRepository pickingRepository;
    @Autowired
    AllocationService allocationService;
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
    FakeAllocationStockPort allocationStock;
    @Autowired
    FakeShipmentStockPort shipmentStock;

    private Organization organization;
    private Customer customer;
    private Long userId;
    private Long orderId;

    @BeforeEach
    void setUp() {
        allocationStock.reset();
        shipmentStock.reset();
        organization = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "출고 확정 트랜잭션 " + UUID.randomUUID()));
        product = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build());
        customer = customerRepository.save(Customer.create(organization, "C001", "트랜잭션 출고처", null));
        userId = userRepository.save(User.builder()
                .loginId("shipment-tx-" + organization.getId())
                .encodedPassword("test-hash")
                .name("출고 확정 테스트")
                .organization(organization)
                .build()).getId();
        OutboundOrder order = OutboundOrder.create(organization, customer, REQUESTED_AT);
        order.addLine(product, 10);
        orderId = outboundOrderRepository.save(order).getId();
        allocationStock.addLot(1, 1, product.getId(), REQUESTED_AT.toLocalDate().plusDays(30), 6);
        allocationStock.addLot(2, 2, product.getId(), REQUESTED_AT.toLocalDate().plusDays(60), 4);
        shipmentStock.lot(1, LocalDate.of(2031, 1, 1), 1);
        shipmentStock.lot(2, LocalDate.of(2031, 1, 1), 1);

        allocationService.allocate(organization.getId(), userId, orderId);
        Long taskId = pickingRepository.findByOutboundOrderId(orderId).orElseThrow().getId();
        List<PickingReq.LineDto> lines = pickingService.start(organization.getId(), userId, taskId).lines()
                .stream()
                .map((PickingRes.PickingLineDto line) ->
                        new PickingReq.LineDto(line.id(), line.allocatedQuantity(), null))
                .toList();
        pickingService.complete(organization.getId(), userId, taskId, new PickingReq.CompleteDto(lines));
        inspectionService.inspect(organization.getId(), userId, orderId,
                new ShippingInspectionReq.CreateDto(ShippingInspectionResult.PASSED, null, null));
    }

    @AfterEach
    void cleanUp() {
        // 외래 키 순서: 검수 → 피킹 → 할당 → 출고 요청 → 감사 로그 → 사용자·출고처 → 조직
        inspectionRepository.findTopByOutboundOrderIdOrderByIdDesc(orderId)
                .ifPresent(inspectionRepository::delete);
        pickingRepository.findByOutboundOrderId(orderId).ifPresent(pickingRepository::delete);
        allocationRepository.deleteAll(
                allocationRepository.findByOutboundOrderIdAndOutboundOrderOrganizationId(orderId, organization.getId()));
        outboundOrderRepository.deleteById(orderId);
        auditLogRepository.deleteAll(
                auditLogRepository.searchByOrganization(organization.getId(), Pageable.unpaged()).getContent());
        userRepository.deleteById(userId);
        customerRepository.deleteById(customer.getId());
        productRepository.deleteById(product.getId());
        organizationRepository.deleteById(organization.getId());
        allocationStock.reset();
        shipmentStock.reset();
    }

    @Test
    void 차감_중_오류가_나면_요청과_할당_상태가_모두_롤백된다() {
        shipmentStock.failOnShipCall(2);

        assertThatThrownBy(() -> shipmentService.confirm(organization.getId(), userId, orderId))
                .isInstanceOf(IllegalStateException.class);

        OutboundOrder order = outboundOrderRepository.findById(orderId).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OutboundStatus.INSPECTING);
        assertThat(order.getShippedAt()).isNull();
        assertThat(allocationRepository.findByOutboundOrderIdAndAllocationStatus(orderId, AllocationStatus.PICKED))
                .hasSize(2);
        assertThat(auditLogRepository.searchByOrganization(organization.getId(), Pageable.unpaged()).getContent())
                .noneMatch(log -> log.getAction().equals("OUTBOUND_SHIPPED"));
    }

    @Test
    void 같은_요청을_동시에_확정하면_한_번만_성공한다() throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        Callable<ShipmentRes.ConfirmDto> confirm = () -> {
            ready.countDown();
            go.await();
            return shipmentService.confirm(organization.getId(), userId, orderId);
        };

        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Object> results = new ArrayList<>();
        try {
            List<Future<ShipmentRes.ConfirmDto>> futures = List.of(pool.submit(confirm), pool.submit(confirm));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            for (Future<ShipmentRes.ConfirmDto> future : futures) {
                try {
                    results.add(future.get(15, TimeUnit.SECONDS));
                } catch (ExecutionException e) {
                    results.add(e.getCause());
                }
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(results).filteredOn(r -> r instanceof ShipmentRes.ConfirmDto).hasSize(1);
        assertThat(results).filteredOn(r -> r instanceof ApiException).hasSize(1)
                .allSatisfy(r -> assertThat(((ApiException) r).getErrorCode()).isEqualTo(ErrorCode.INVALID_STATE));
        assertThat(shipmentStock.shipCalls()).hasSize(2);
    }
}
