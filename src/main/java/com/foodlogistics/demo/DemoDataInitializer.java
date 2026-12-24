package com.foodlogistics.demo;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.user.RoleCode;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.account.user.UserReq;
import com.foodlogistics.account.user.UserRes;
import com.foodlogistics.account.user.UserService;
import com.foodlogistics.inbound.inbound_order.InboundOrderReq;
import com.foodlogistics.inbound.inbound_order.InboundOrderRes;
import com.foodlogistics.inbound.inbound_order.InboundOrderService;
import com.foodlogistics.inbound.putaway.PutawayReq;
import com.foodlogistics.inbound.putaway.PutawayRes;
import com.foodlogistics.inbound.putaway.PutawayService;
import com.foodlogistics.inventory.domain.product.ProductService;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.product.dto.ProductRequest;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocationService;
import com.foodlogistics.inventory.domain.storageLocation.dto.StorageLocationRequest;
import com.foodlogistics.inventory.domain.supplier.SupplierService;
import com.foodlogistics.inventory.domain.supplier.dto.SupplierRequest;
import com.foodlogistics.inventory.domain.warehouse.WarehouseService;
import com.foodlogistics.inventory.domain.warehouse.dto.WarehouseRequest;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.outbound.allocation.AllocationService;
import com.foodlogistics.outbound.customer.CustomerReq;
import com.foodlogistics.outbound.customer.CustomerService;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderReq;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderService;
import com.foodlogistics.outbound.outboundOrder.OutboundPriority;
import com.foodlogistics.subscription.billing.BillingKey;
import com.foodlogistics.subscription.billing.BillingKeyRepository;
import com.foodlogistics.subscription.billing.Subscription;
import com.foodlogistics.subscription.billing.SubscriptionRepository;
import com.foodlogistics.subscription.plan.SubscriptionPlan;
import com.foodlogistics.subscription.plan.SubscriptionPlanRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/// 시연용 데이터
@Slf4j
@Component
@Profile("local")
@ConditionalOnProperty(name = "app.demo-data.enabled", havingValue = "true")
@RequiredArgsConstructor
public class DemoDataInitializer {

    static final String ADMIN_ID = "demo-admin";
    static final String STAFF_ID = "demo-staff";

    private final TransactionTemplate transactionTemplate;
    private final UserService userService;
    private final UserRepository userRepository;
    private final OrganizationRepository organizationRepository;
    private final SubscriptionPlanRepository subscriptionPlanRepository;
    private final BillingKeyRepository billingKeyRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final WarehouseService warehouseService;
    private final StorageLocationService storageLocationService;
    private final ProductService productService;
    private final SupplierService supplierService;
    private final InboundOrderService inboundOrderService;
    private final PutawayService putawayService;
    private final CustomerService customerService;
    private final OutboundOrderService outboundOrderService;
    private final AllocationService allocationService;
    private final Clock clock;

    @Value("${app.demo-data.password}")
    private String password;

    // 역할과 요금제 초기화 이후 실행
    @EventListener(ApplicationReadyEvent.class)
    public void run() {
        if (userRepository.findByLoginId(ADMIN_ID).isPresent()) {
            log.info("시연 데이터가 이미 있어 건너뜀");
            return;
        }
        // 중간 실패 시 전체 취소
        transactionTemplate.executeWithoutResult(status -> create());
        log.info("시연 데이터 생성 완료, 계정 {} {}", ADMIN_ID, STAFF_ID);
    }

    private void create() {
        UserRes.SignupDto admin = userService.signup(
                new UserReq.SignupDto(ADMIN_ID, password, "시연 관리자", "시연 물류센터"));
        Long orgId = admin.organizationId();
        Long userId = admin.id();
        userService.createUser(orgId,
                new UserReq.CreateUserDto(STAFF_ID, password, "시연 출고담당", Set.of(RoleCode.OUTBOUND_STAFF)));

        subscribe(orgId);

        Long warehouseId = warehouseService.addWarehouse(orgId,
                new WarehouseRequest.AddWarehouse("DEMO-WH", "시연 창고")).getId();
        Long supplierId = supplierService.addSupplier(orgId,
                new SupplierRequest.AddSupplier("DEMO-SUP", "시연 공급사")).getId();

        Long milk = product(orgId, "DEMO-MILK", "우유 1L", StorageType.CHILLED);
        Long rice = product(orgId, "DEMO-RICE", "쌀 10kg", StorageType.AMBIENT);
        Long dumpling = product(orgId, "DEMO-DUMPLING", "냉동 만두 1kg", StorageType.FROZEN);

        JwtPrincipal principal = new JwtPrincipal(userId, orgId, ADMIN_ID, List.of());
        // 같은 상품의 LOT 2개로 FEFO 분할 시연
        stock(principal, supplierId, milk, 30, 20, "4",
                location(orgId, warehouseId, "B-01-01", StorageType.CHILLED));
        stock(principal, supplierId, milk, 100, 40, "4",
                location(orgId, warehouseId, "B-01-02", StorageType.CHILLED));
        stock(principal, supplierId, rice, 200, 180, null,
                location(orgId, warehouseId, "A-01-01", StorageType.AMBIENT));
        stock(principal, supplierId, dumpling, 80, 120, "-20",
                location(orgId, warehouseId, "C-01-01", StorageType.FROZEN));

        Long mart = customer(orgId, "DEMO-MART", "행복마트", "서울시 성동구");
        Long school = customer(orgId, "DEMO-SCHOOL", "한빛초등학교 급식실", "서울시 광진구");

        // 피킹 대기 작업 3건
        allocate(orgId, userId, order(orgId, userId, mart, OutboundPriority.HIGH,
                line(milk, 40), line(rice, 5)));
        allocate(orgId, userId, order(orgId, userId, school, OutboundPriority.NORMAL,
                line(rice, 10), line(dumpling, 8)));
        allocate(orgId, userId, order(orgId, userId, mart, OutboundPriority.LOW,
                line(dumpling, 12)));
        // 할당 시연용 요청
        order(orgId, userId, school, OutboundPriority.NORMAL, line(milk, 15), line(rice, 4));
        // 재고 부족 시연용 요청
        order(orgId, userId, mart, OutboundPriority.NORMAL, line(dumpling, 500));
    }

    // 결제 연동 없는 로컬 구독
    private void subscribe(Long orgId) {
        Organization organization = organizationRepository.findById(orgId).orElseThrow();
        SubscriptionPlan plan = subscriptionPlanRepository.findAll().get(0);
        BillingKey billingKey = billingKeyRepository.save(
                BillingKey.create(organization, "demo-billing-key-" + orgId, "시연용 결제수단"));
        Subscription subscription = Subscription.create(organization, plan, billingKey);
        subscription.activate(LocalDateTime.now(clock));
        subscriptionRepository.save(subscription);
    }

    private Long product(Long orgId, String sku, String name, StorageType type) {
        Long id = productService.addProduct(orgId,
                new ProductRequest.AddProduct(sku, name, type, null, null, null, null)).getId();
        // 신규 상품의 기본 상태는 비활성
        productService.updateProduct(id, orgId,
                new ProductRequest.UpdateProduct(null, InventoryStatus.ACTIVE, null, null, null, null));
        return id;
    }

    private Long location(Long orgId, Long warehouseId, String code, StorageType type) {
        return storageLocationService.addStorageLocation(orgId, warehouseId,
                new StorageLocationRequest.AddStorageLocation(code, type, 1000)).getId();
    }

    // 입고 검수로 LOT 생성 후 적치
    private void stock(JwtPrincipal principal, Long supplierId, Long productId, int quantity,
                       int daysToExpire, String temperature, Long locationId) {
        InboundOrderRes.InboundRes inbound = inboundOrderService.createOrder(principal,
                new InboundOrderReq.OrderReq(supplierId, LocalDate.now(clock),
                        List.of(new InboundOrderReq.LineReq(quantity, productId))));
        LocalDateTime manufactured = LocalDateTime.now(clock).minusDays(1);
        inboundOrderService.inspection(principal, new InboundOrderReq.OrderInspectionReq(
                inbound.lines().stream()
                        .map(l -> new InboundOrderReq.InspectionReq(l.inboundLineId(), List.of(
                                new InboundOrderReq.LotInspectionReq(quantity, manufactured,
                                        manufactured.plusDays(daysToExpire + 1), null,
                                        temperature == null ? null : new BigDecimal(temperature), quantity, 0))))
                        .toList()), inbound.inboundOrderId());
        inboundOrderService.confirm(principal, inbound.inboundOrderId());
        // 입고 확정이 만든 적치 작업의 완료
        for (PutawayRes.PutawayListRes task : putawayService.putawayList(principal, inbound.inboundOrderId(),
                null, null, PageRequest.of(0, 10)).content()) {
            putawayService.startPutaway(task.taskId(), principal);
            putawayService.completePutaway(task.taskId(), principal, new PutawayReq.CompletePutawayReq(
                    locationId, task.plannedQuantity(), task.plannedQuantity()));
        }
    }

    private Long customer(Long orgId, String code, String name, String address) {
        return customerService.create(orgId, new CustomerReq.CreateDto(code, name, address)).id();
    }

    private OutboundOrderReq.LineDto line(Long productId, int quantity) {
        return new OutboundOrderReq.LineDto(productId, quantity);
    }

    private Long order(Long orgId, Long userId, Long customerId, OutboundPriority priority,
                       OutboundOrderReq.LineDto... lines) {
        return outboundOrderService.create(orgId, userId, new OutboundOrderReq.CreateDto(
                LocalDateTime.now(clock).plusDays(3), customerId, List.of(lines), priority)).id();
    }

    private void allocate(Long orgId, Long userId, Long orderId) {
        allocationService.allocate(orgId, userId, orderId);
    }
}
