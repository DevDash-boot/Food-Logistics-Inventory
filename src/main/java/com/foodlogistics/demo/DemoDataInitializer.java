package com.foodlogistics.demo;

import com.foodlogistics.inventory.domain.warehouse.WarehouseRepository;
import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.user.RoleCode;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.account.user.UserReq;
import com.foodlogistics.account.user.UserRes;
import com.foodlogistics.account.user.UserService;
import com.foodlogistics.board.boardComment.BoardCommentReq;
import com.foodlogistics.board.boardComment.BoardCommentService;
import com.foodlogistics.board.boardPost.BoardPostCategory;
import com.foodlogistics.board.boardPost.BoardPostReq;
import com.foodlogistics.board.boardPost.BoardPostService;
import com.foodlogistics.board.boardPost.BoardPostStatus;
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
import com.foodlogistics.inventory.domain.category.ProductCategoryGroup;
import com.foodlogistics.inventory.domain.category.ProductCategoryService;
import com.foodlogistics.inventory.domain.category.dto.ProductCategoryRequest;
import com.foodlogistics.outbound.outboundOrder.OutboundCancelReason;
import com.foodlogistics.outbound.outboundSetting.OutboundSettingService;
import com.foodlogistics.outbound.allocation.AllocationService;
import com.foodlogistics.outbound.customer.CustomerReq;
import com.foodlogistics.outbound.customer.CustomerService;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderReq;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderService;
import com.foodlogistics.outbound.outboundOrder.OutboundPriority;
import com.foodlogistics.outbound.picking.PickingReq;
import com.foodlogistics.outbound.picking.PickingRes;
import com.foodlogistics.outbound.picking.PickingService;
import com.foodlogistics.outbound.shipment.ShipmentService;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionReq;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionResult;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionService;
import com.foodlogistics.returnquality.disposal.ReturnDisposalReq;
import com.foodlogistics.returnquality.returnorder.InspectionResult;
import com.foodlogistics.returnquality.returnorder.ReturnInspectionReq;
import com.foodlogistics.returnquality.returnorder.ReturnOrderReq;
import com.foodlogistics.returnquality.returnorder.ReturnOrderService;
import com.foodlogistics.returnquality.returnorder.ReturnQuarantineReq;
import com.foodlogistics.returnquality.returnorder.ReturnRestockReq;
import com.foodlogistics.subscription.billing.BillingKey;
import com.foodlogistics.subscription.billing.BillingKeyRepository;
import com.foodlogistics.subscription.billing.Payment;
import com.foodlogistics.subscription.billing.PaymentRepository;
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
import java.time.LocalTime;
import java.util.stream.IntStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
    static final String UNPAID_ID = "demo-billing";
    private static final String UNPAID_WAREHOUSE = "NEW-WH";

    // 기본 시나리오를 포함한 목표 건수
    private static final int PRODUCT_COUNT = 300;
    private static final int DAILY_INBOUND_COUNT = 30;
    private static final int REQUESTED_INBOUND_COUNT = 18;
    private static final int INSPECTED_INBOUND_COUNT = 8;
    private static final int PUTAWAY_INBOUND_COUNT = 14;
    private static final int WEEKDAY_ORDER_COUNT = 60;
    private static final int WEEKEND_ORDER_COUNT = 50;
    private static final int TODAY_SHIPPED_COUNT = 55;
    private static final int SHIPPED_COUNT = 795;
    // 출고 완료 이후의 단계별 끝 순번
    // 검수 구간의 마지막 1건은 불합격 보류로 피킹 단계에 남는다
    private static final int INSPECTING_END = SHIPPED_COUNT + 14;
    private static final int PICKING_END = INSPECTING_END + 12;
    private static final int ALLOCATED_END = PICKING_END + 27;
    private static final int REQUESTED_END = ALLOCATED_END + 22;
    private static final int BULK_ORDER_COUNT = REQUESTED_END + 7;
    private static final int WAVE_ORDER_COUNT = 6;
    private static final int RETURN_COUNT = 36;
    private static final int TODAY_ORDER_COUNT = 20;
    private static final int TODAY_ALLOCATED_COUNT = 14;
    private static final int NOTICE_COUNT = 10;
    private static final int HANDOVER_COUNT = 50;

    // 지난 실적의 기간, 재고가 먼저 쌓이고 출고가 뒤따르는 순서
    private static final int INBOUND_DAYS = 28;
    private static final int OUTBOUND_DAYS = 14;
    private static final int LOT_QUANTITY = 18;

    // 그래프의 날짜별 변화를 만드는 값. 입고 LOT 수량 14일 평균은 LOT_QUANTITY
    private static final int[] DAILY_LOT_QUANTITIES = {18, 16, 20, 16, 20, 16, 18, 13, 20, 19, 18, 20, 20, 18};
    private static final int[] DAILY_PICKING_MINUTES = {0, 4, -3, 6, 1, -4, 3};
    // 출고처별 주문 비중
    private static final int[] CUSTOMER_WEIGHTS = {9, 3, 7, 2, 6, 1, 5, 8, 2, 4, 1, 3, 2, 6, 1, 4, 2, 3, 1, 5};
    private static final List<String> SHORT_REASONS = List.of(
            "파손", "수량 부족", "파손", "위치에 없음", "파손", "수량 부족", "파손", "위치에 없음", "파손", "수량 부족");
    private static final List<String> FAIL_REASONS = List.of("라벨 훼손", "포장 오염", "라벨 훼손", "수량 다시 확인", "라벨 훼손");

    // 대량 데이터용 상품
    private record DemoProduct(Long id, String name, StorageType type, Long locationId) {
    }

    // 부서별 담당자 2명
    private record DemoTeam(List<Long> inbound, List<Long> inventory, List<Long> outbound, List<Long> quality) {
        List<Long> of(BoardPostCategory category) {
            return switch (category) {
                case INBOUND -> inbound;
                case INVENTORY -> inventory;
                case OUTBOUND -> outbound;
                case QUALITY -> quality;
            };
        }
    }

    private record Customer(Long id, String name) {
    }

    // 반품 대상이 되는 출고 완료 건
    private record Shipped(Long orderId, Long lotId, DemoProduct product, String customerName,
                           LocalDateTime shippedAt) {
    }

    private final TransactionTemplate transactionTemplate;
    private final UserService userService;
    private final UserRepository userRepository;
    private final OrganizationRepository organizationRepository;
    private final SubscriptionPlanRepository subscriptionPlanRepository;
    private final BillingKeyRepository billingKeyRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final PaymentRepository paymentRepository;
    private final WarehouseService warehouseService;
    private final WarehouseRepository warehouseRepository;
    private final StorageLocationService storageLocationService;
    private final ProductService productService;
    private final SupplierService supplierService;
    private final InboundOrderService inboundOrderService;
    private final PutawayService putawayService;
    private final CustomerService customerService;
    private final OutboundOrderService outboundOrderService;
    private final AllocationService allocationService;
    private final PickingService pickingService;
    private final ShippingInspectionService shippingInspectionService;
    private final ShipmentService shipmentService;
    private final ReturnOrderService returnOrderService;
    private final BoardPostService boardPostService;
    private final BoardCommentService boardCommentService;
    private final Clock clock;
    private final ProductCategoryService productCategoryService;
    private final OutboundSettingService outboundSettingService;
    private final DemoFeatureData featureData;
    private final DemoHistory history;

    @Value("${app.demo-data.password}")
    private String password;

    // 역할과 요금제 초기화 이후 실행
    @EventListener(ApplicationReadyEvent.class)
    public void run() {
        createDemoData();
        createUnpaidAccount();
    }

    private void createDemoData() {
        if (userRepository.findByLoginId(ADMIN_ID).isPresent()) {
            log.info("시연 데이터가 이미 있어 건너뜀");
            return;
        }
        // 중간 실패 시 전체 취소
        transactionTemplate.executeWithoutResult(status -> create());
        log.info("시연 데이터 생성 완료, 계정 {} {}", ADMIN_ID, STAFF_ID);
    }

    // 결제 시연용 미구독 조직
    private void createUnpaidAccount() {
        User existing = userRepository.findByLoginId(UNPAID_ID).orElse(null);
        if (existing != null && !needsUnpaidData(existing.getOrganization().getId())) {
            return;
        }
        // 중간 실패 시 전체 취소
        transactionTemplate.executeWithoutResult(status -> {
            if (existing == null) {
                UserRes.SignupDto admin = userService.signup(
                        new UserReq.SignupDto(UNPAID_ID, password, "신하늘", "FLoW 신규 식품물류센터"));
                unpaidData(admin.organizationId(), admin.id());
            } else {
                unpaidData(existing.getOrganization().getId(), existing.getId());
            }
        });
        log.info("미구독 시연 계정 생성 완료 {}", UNPAID_ID);
    }

    // 구독한 적이 없고 시연 창고도 없는 조직
    private boolean needsUnpaidData(Long orgId) {
        return subscriptionRepository.findFirstByOrganization_IdOrderByIdDesc(orgId).isEmpty()
                && !warehouseRepository.existsByOrganizationIdAndCode(orgId, UNPAID_WAREHOUSE);
    }

    // 조회용 소량 데이터
    private void unpaidData(Long orgId, Long userId) {
        // 업무 생성에만 쓰고 지우는 임시 구독
        Subscription temporary = activate(orgId);
        Map<ProductCategoryGroup, Long> categoryIds = categories(orgId);
        Long warehouseId = warehouseService.addWarehouse(orgId,
                new WarehouseRequest.AddWarehouse(UNPAID_WAREHOUSE, "신규 제1창고")).getId();
        Long supplierId = supplierService.addSupplier(orgId,
                new SupplierRequest.AddSupplier("NEW-SUP", "새벽식품")).getId();
        Long yogurt = product(orgId, categoryIds, "NEW-YOGURT", "플레인 요거트", StorageType.CHILLED,
                ProductCategoryGroup.DAIRY);
        Long noodle = product(orgId, categoryIds, "NEW-NOODLE", "건면 1kg", StorageType.AMBIENT,
                ProductCategoryGroup.PROCESSED_FOOD);
        Long shrimp = product(orgId, categoryIds, "NEW-SHRIMP", "냉동 새우 500g", StorageType.FROZEN,
                ProductCategoryGroup.PROCESSED_FOOD);

        JwtPrincipal principal = new JwtPrincipal(userId, orgId, UNPAID_ID, List.of());
        stock(principal, supplierId, yogurt, 60, 25, "4",
                location(orgId, warehouseId, "R-01-01", StorageType.CHILLED));
        stock(principal, supplierId, noodle, 150, 200, null,
                location(orgId, warehouseId, "A-01-01", StorageType.AMBIENT));
        stock(principal, supplierId, shrimp, 40, 90, "-20",
                location(orgId, warehouseId, "F-01-01", StorageType.FROZEN));

        Long store = customer(orgId, userId, "NEW-STORE", "골목상회", "서울시 마포구");
        order(orgId, userId, store, OutboundPriority.NORMAL, line(yogurt, 10), line(noodle, 20));
        allocate(orgId, userId, order(orgId, userId, store, OutboundPriority.HIGH, line(shrimp, 8)));

        subscriptionRepository.delete(temporary);
        billingKeyRepository.delete(temporary.getBillingKey());
        history.apply();
    }

    private void create() {
        UserRes.SignupDto admin = userService.signup(
                new UserReq.SignupDto(ADMIN_ID, password, "강현우", "FLoW 식품물류센터"));
        Long orgId = admin.organizationId();
        Long userId = admin.id();
        DemoTeam team = team(new JwtPrincipal(userId, orgId, ADMIN_ID, List.of()));
        Long staffId = team.outbound().get(0);

        subscribe(orgId, userId);
        // 만드는 동안 늦은 시각에도 당일 출고 허용
        outboundSettingService.changeCutoff(orgId, userId, LocalTime.of(23, 59, 59));
        Map<ProductCategoryGroup, Long> categoryIds = categories(orgId);

        Long warehouseId = warehouseService.addWarehouse(orgId,
                new WarehouseRequest.AddWarehouse("DEMO-WH", "FLoW 제1창고")).getId();
        Long supplierId = supplierService.addSupplier(orgId,
                new SupplierRequest.AddSupplier("DEMO-SUP", "대한식품유통")).getId();

        Long milk = product(orgId, categoryIds, "DEMO-MILK", "우유 1L", StorageType.CHILLED, ProductCategoryGroup.DAIRY);
        Long rice = product(orgId, categoryIds, "DEMO-RICE", "쌀 10kg", StorageType.AMBIENT, ProductCategoryGroup.AGRICULTURE);
        Long dumpling = product(orgId, categoryIds, "DEMO-DUMPLING", "냉동 만두 1kg", StorageType.FROZEN,
                ProductCategoryGroup.PROCESSED_FOOD);

        JwtPrincipal principal = new JwtPrincipal(userId, orgId, ADMIN_ID, List.of());
        // 같은 상품의 LOT 2개로 FEFO 분할 시연
        stock(principal, supplierId, milk, 30, 20, "4",
                location(orgId, warehouseId, "R-01-01", StorageType.CHILLED));
        stock(principal, supplierId, milk, 100, 40, "4",
                location(orgId, warehouseId, "R-01-02", StorageType.CHILLED));
        stock(principal, supplierId, rice, 200, 180, null,
                location(orgId, warehouseId, "A-01-01", StorageType.AMBIENT));
        stock(principal, supplierId, dumpling, 80, 120, "-20",
                location(orgId, warehouseId, "F-01-01", StorageType.FROZEN));

        Long mart = customer(orgId, userId, "DEMO-MART", "행복마트", "서울시 성동구");
        Long school = customer(orgId, userId, "DEMO-SCHOOL", "한빛초등학교 급식실", "서울시 광진구");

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
        order(orgId, userId, mart, OutboundPriority.NORMAL, line(dumpling, 300));

        List<DemoProduct> products = bulkProducts(orgId, categoryIds, warehouseId, milk, rice, dumpling);
        List<Long> suppliers = suppliers(orgId, supplierId);
        bulkStocks(principal, suppliers, products);
        List<Customer> customers = bulkCustomers(orgId, userId, mart, school);
        List<Long> waveOrderIds = new ArrayList<>();
        List<Shipped> shipped = bulkOrders(orgId, userId, team, products, customers, waveOrderIds);
        // 최신 반품을 처리 전으로 두기 위한 선행 생성
        expiringCases(principal, supplierId, location(orgId, warehouseId, "R-09-02", StorageType.CHILLED),
                products, mart, staffId);
        bulkReturns(orgId, userId, shipped);
        todayOrders(orgId, userId, products, customers);
        openInbounds(principal, suppliers, products);
        // 인수인계 번호를 1번부터 매기는 순서
        handovers(orgId, userId, team, products, shipped);
        notices(principal);
        cancelledOrders(orgId, userId, products, customers);
        featureData.inboundCases(principal, supplierId, milk);
        featureData.pickingWaves(orgId, userId, staffId, waveOrderIds);
        featureData.lotRecalls(orgId, userId, shipped.stream().map(Shipped::lotId).distinct().toList());
        featureData.movements(orgId, userId, Map.of(
                StorageType.AMBIENT, location(orgId, warehouseId, "A-08-01", StorageType.AMBIENT),
                StorageType.CHILLED, location(orgId, warehouseId, "R-08-01", StorageType.CHILLED),
                StorageType.FROZEN, location(orgId, warehouseId, "F-08-01", StorageType.FROZEN)));
        // 할당이 끝난 뒤 적치해 만료 처리할 재고
        Long expiredLocationId = location(orgId, warehouseId, "R-09-01", StorageType.CHILLED);
        for (int i = 0; i < 11; i++) {
            stock(principal, supplierId, milk, 20, 30 + i, "4", expiredLocationId, daysAgo(INBOUND_DAYS - 1));
        }
        featureData.disposalRequests(orgId, userId, expiredLocationId);
        featureData.stocktakes(orgId, userId, warehouseId);
        partialAllocation(principal, supplierId, categoryIds, warehouseId, mart);
        // 최신 등록순 목록 맨 위에 보이는 시연용 요청
        order(orgId, userId, mart, OutboundPriority.NORMAL, 1, line(milk, 15));
        openCases(principal, supplierId, products);
        outboundSettingService.changeCutoff(orgId, userId, LocalTime.of(15, 0));
        history.apply();
    }

    // 하루 넘게 기다리는 부분 할당, 48시간이 지나면 자동 해제
    private void partialAllocation(JwtPrincipal principal, Long supplierId, Map<ProductCategoryGroup, Long> categoryIds,
                                   Long warehouseId, Long customerId) {
        Long orgId = principal.organizationId();
        Long userId = principal.userId();
        // 다른 시연 재고를 잡지 않는 전용 상품
        Long shrimp = product(orgId, categoryIds, "DEMO-SHRIMP", "냉동 새우 500g", StorageType.FROZEN,
                ProductCategoryGroup.SEAFOOD);
        stock(principal, supplierId, shrimp, 20, 90, "-20",
                location(orgId, warehouseId, "F-09-01", StorageType.FROZEN));
        history.at(LocalDateTime.now(clock).minusHours(30), () -> {
            Long orderId = order(orgId, userId, customerId, OutboundPriority.NORMAL, line(shrimp, 50));
            allocate(orgId, userId, orderId);
            return orderId;
        });
    }

    // 부서별 담당자, 관리자까지 9명
    private DemoTeam team(JwtPrincipal admin) {
        return new DemoTeam(
                List.of(staff(admin, "demo-inbound", "박준호", RoleCode.INBOUND_STAFF),
                        staff(admin, "demo-inbound2", "최유진", RoleCode.INBOUND_STAFF)),
                List.of(staff(admin, "demo-inventory", "정민수", RoleCode.INVENTORY_STAFF),
                        staff(admin, "demo-inventory2", "한지원", RoleCode.INVENTORY_STAFF)),
                List.of(staff(admin, STAFF_ID, "이서연", RoleCode.OUTBOUND_STAFF),
                        staff(admin, "demo-outbound2", "윤지호", RoleCode.OUTBOUND_STAFF)),
                List.of(staff(admin, "demo-quality", "오세영", RoleCode.QUALITY_STAFF),
                        staff(admin, "demo-quality2", "임수빈", RoleCode.QUALITY_STAFF)));
    }

    private Long staff(JwtPrincipal admin, String loginId, String name, RoleCode role) {
        return userService.createUser(admin,
                new UserReq.CreateUserDto(loginId, password, name, Set.of(role))).id();
    }

    private LocalDateTime daysAgo(int days) {
        return LocalDateTime.now(clock).minusDays(days);
    }

    // 미래 시각 방지
    private LocalDateTime untilNow(LocalDateTime time) {
        LocalDateTime now = LocalDateTime.now(clock);
        return time.isAfter(now) ? now : time;
    }

    private Map<ProductCategoryGroup, Long> categories(Long orgId) {
        Map<ProductCategoryGroup, String> names = Map.of(
                ProductCategoryGroup.DAIRY, "우유·요거트", ProductCategoryGroup.AGRICULTURE, "곡류",
                ProductCategoryGroup.LIVESTOCK, "육류·계란", ProductCategoryGroup.SEAFOOD, "냉동 생선",
                ProductCategoryGroup.PROCESSED_FOOD, "간편식");
        Map<ProductCategoryGroup, Long> ids = new HashMap<>();
        names.forEach((group, name) -> ids.put(group, productCategoryService
                .addCategory(orgId, new ProductCategoryRequest.AddCategory(group, name)).getId()));
        return ids;
    }

    private List<Long> suppliers(Long orgId, Long firstId) {
        List<Long> suppliers = new ArrayList<>(List.of(firstId));
        List<String> names = List.of("한강유업", "들녘농산", "동해수산", "우리식품",
                "새벽청과", "한빛식품", "남도수산", "대관령목장", "맑은두부");
        for (int i = 0; i < names.size(); i++) {
            suppliers.add(supplierService.addSupplier(orgId,
                    new SupplierRequest.AddSupplier("DEMO-SUP" + (i + 2), names.get(i))).getId());
        }
        return suppliers;
    }

    private void cancelledOrders(Long orgId, Long userId, List<DemoProduct> products, List<Customer> customers) {
        OutboundCancelReason[] reasons = OutboundCancelReason.values();
        for (int i = 0; i < reasons.length; i++) {
            Long orderId = order(orgId, userId, customers.get(i).id(), OutboundPriority.NORMAL,
                    line(products.get(i).id(), 10));
            outboundOrderService.cancel(orgId, userId, orderId,
                    new OutboundOrderReq.CancelDto(reasons[i], "담당자 확인 후 취소"));
        }
    }

    // 오늘 출고 예정, 앞쪽은 피킹 대기
    private void todayOrders(Long orgId, Long userId, List<DemoProduct> products, List<Customer> customers) {
        LocalDateTime tonight = LocalDate.now(clock).atTime(23, 59);
        for (int i = 0; i < TODAY_ORDER_COUNT; i++) {
            Long orderId = outboundOrderService.create(orgId, userId, new OutboundOrderReq.CreateDto(
                    tonight, customers.get(i % customers.size()).id(),
                    List.of(line(products.get((BULK_ORDER_COUNT + i) % products.size()).id(), 4 + i % 3)),
                    i % 10 == 0 ? OutboundPriority.HIGH : OutboundPriority.NORMAL)).id();
            if (i < TODAY_ALLOCATED_COUNT) {
                allocate(orgId, userId, orderId);
            }
        }
    }

    // 진행 중 입고, 검수 전과 검수 완료와 적치 대기
    private void openInbounds(JwtPrincipal principal, List<Long> supplierIds, List<DemoProduct> products) {
        for (int i = 0; i < REQUESTED_INBOUND_COUNT + INSPECTED_INBOUND_COUNT + PUTAWAY_INBOUND_COUNT; i++) {
            DemoProduct product = products.get(i % products.size());
            Long supplierId = supplierIds.get(i % supplierIds.size());
            if (i < REQUESTED_INBOUND_COUNT) {
                inbound(principal, supplierId, product.id(), LOT_QUANTITY, LocalDate.now(clock).plusDays(i / 6));
                continue;
            }
            InboundOrderRes.InboundRes inspected = inspect(principal, supplierId, product.id(), LOT_QUANTITY,
                    LocalDate.now(clock).plusDays(60), temperature(product.type()), LocalDateTime.now(clock));
            if (i >= REQUESTED_INBOUND_COUNT + INSPECTED_INBOUND_COUNT) {
                inboundOrderService.confirm(principal, inspected.inboundOrderId());
            }
        }
    }

    // 임박·만료·격리 필터에 보이는 할당과 격리 재고
    private void expiringCases(JwtPrincipal principal, Long supplierId, Long locationId,
                               List<DemoProduct> products, Long customerId, Long staffId) {
        Long orgId = principal.organizationId();
        Long userId = principal.userId();
        // 앞선 할당이 끝난 뒤 넣어 FEFO 시연에 영향이 없는 상품
        List<DemoProduct> chilled = products.stream()
                .filter(product -> product.type() == StorageType.CHILLED && !product.name().equals("우유 1L"))
                .limit(6)
                .toList();
        for (int i = 0; i < 4; i++) {
            stock(principal, supplierId, chilled.get(i).id(), 12, 2 + i, "4", locationId,
                    LocalDateTime.now(clock).minusMinutes(60));
        }
        returnToQuarantine(orgId, userId, staffId, customerId, chilled.get(0).id(), locationId);
        // 임박 LOT가 후보가 되는 내일 납기
        for (int i = 0; i < 4; i++) {
            allocate(orgId, userId, order(orgId, userId, customerId, OutboundPriority.NORMAL, 1,
                    line(chilled.get(i).id(), 4 + i)));
        }

        // 할당 뒤 만료된 LOT
        for (DemoProduct product : chilled.subList(4, 6)) {
            stock(principal, supplierId, product.id(), 12, 2, "4", locationId, daysAgo(3));
            allocate(orgId, userId, order(orgId, userId, customerId, OutboundPriority.NORMAL, 1,
                    line(product.id(), 5)));
            featureData.expireLot(product.id(), locationId);
        }
    }

    // 출고 뒤 반품되어 같은 LOT에 격리된 수량
    private void returnToQuarantine(Long orgId, Long userId, Long staffId, Long customerId,
                                    Long productId, Long locationId) {
        LocalDateTime now = LocalDateTime.now(clock);
        Long orderId = history.at(now.minusMinutes(50), () -> order(orgId, userId, customerId,
                OutboundPriority.NORMAL, 1, line(productId, 4)));
        history.at(now.minusMinutes(45), () -> {
            allocate(orgId, userId, orderId);
            return orderId;
        });
        PickingRes.PickingTaskDto task = pickingService
                .search(orgId, null, orderId, null, PageRequest.of(0, 1)).content().get(0);
        LocalDateTime startedAt = now.minusMinutes(40);
        LocalDateTime pickedAt = now.minusMinutes(30);
        LocalDateTime shippedAt = now.minusMinutes(10);
        history.at(startedAt, () -> pickingService.start(orgId, staffId, task.id()));
        history.at(pickedAt, () -> pickingService.complete(orgId, staffId, task.id(),
                new PickingReq.CompleteDto(task.lines().stream()
                        .map(l -> new PickingReq.LineDto(l.id(), l.allocatedQuantity(), null))
                        .toList())));
        history.at(now.minusMinutes(20), () -> shippingInspectionService.inspect(orgId, userId, orderId,
                new ShippingInspectionReq.CreateDto(ShippingInspectionResult.PASSED, null, null)));
        history.at(shippedAt, () -> shipmentService.confirm(orgId, userId, orderId));
        history.change("picking_task_tb", "started_at", task.id(), startedAt);
        history.change("picking_task_tb", "completed_at", task.id(), pickedAt);
        history.change("outbound_order_tb", "shipped_at", orderId, shippedAt);

        Long lotId = task.lines().get(0).inventoryLotId();
        history.at(now.minusMinutes(5), () -> {
            Long returnId = returnOrderService.register(orgId, userId, new ReturnOrderReq(orderId, "온도 이탈 의심",
                    List.of(new ReturnOrderReq.ReturnLineReq(productId, 2)))).getId();
            returnOrderService.inspection(orgId, userId, returnId,
                    new ReturnInspectionReq(InspectionResult.QUARANTINE, "검수 완료"));
            returnOrderService.quarantine(orgId, userId, returnId, "demo-return-" + returnId,
                    new ReturnQuarantineReq(lotId, locationId, 2, "품질 확인 필요"));
            return returnId;
        });
    }

    // 화면의 상태 필터가 비지 않도록 남기는 진행 중인 건
    private void openCases(JwtPrincipal principal, Long supplierId, List<DemoProduct> products) {
        // 검수 중 입고
        for (int i = 0; i < 4; i++) {
            InboundOrderRes.InboundRes inbound = inbound(principal, supplierId, products.get(i).id(),
                    LOT_QUANTITY, LocalDate.now(clock));
            inboundOrderService.startInspection(principal, inbound.inboundOrderId());
        }
        // 적치 진행 중 3건과 보류 3건
        for (int i = 0; i < 6; i++) {
            DemoProduct product = products.get(i);
            InboundOrderRes.InboundRes inbound = receive(principal, supplierId, product.id(), LOT_QUANTITY,
                    LocalDate.now(clock).plusDays(60), temperature(product.type()), LocalDateTime.now(clock));
            for (PutawayRes.PutawayListRes task : putawayService.putawayList(principal, inbound.inboundOrderId(),
                    null, null, PageRequest.of(0, 10)).content()) {
                putawayService.startPutaway(task.taskId(), principal);
                if (i >= 3) {
                    putawayService.holdPutaway(task.taskId(), principal,
                            new PutawayReq.HoldPutawayReq("적치 위치 확인 필요"));
                }
            }
        }
    }

    // 상단 고정 2건
    private void notices(JwtPrincipal principal) {
        List<List<String>> posts = List.of(
                List.of("피킹 카트 반납 위치", "사용한 피킹 카트는 출고장 왼쪽 거치대에 반납해 주세요."),
                List.of("반품 상품 격리 구역 안내", "반품 상품은 검수가 끝날 때까지 품질 격리 구역에만 보관합니다."),
                List.of("냉장 온도 기록 방법", "냉장 창고 온도는 오전 9시와 오후 4시에 기록합니다. 5도를 넘으면 품질 담당에게 알려 주세요."),
                List.of("입고장 동선 변경", "2번 도크 앞 통로는 지게차 전용입니다. 걸어서 이동할 때는 벽 쪽 통로를 이용해 주세요."),
                List.of("재고 실사 일정 안내", "매주 금요일 오후에 구역별로 실사합니다. 실사 중인 위치의 재고는 옮기지 마세요."),
                List.of("지게차 안전 교육 일정", "지게차 운전자는 이번 달 안전 교육을 모두 받아야 합니다. 신청은 관리자에게 해 주세요."),
                List.of("연말 근무 일정", "연말에는 부서마다 한 명 이상 근무합니다. 휴무 희망일을 관리자에게 알려 주세요."),
                List.of("냉동 창고 정기 점검 안내", "점검하는 두 시간 동안 냉동 창고 문을 열지 않습니다. 필요한 상품은 미리 꺼내 주세요."),
                List.of("유통기한 임박 상품 우선 출고", "유통기한이 7일 안으로 남은 상품은 먼저 출고합니다. 임박 재고 목록을 매일 확인해 주세요."),
                List.of("출고 마감 시각 준수 요청", "당일 출고는 오후 3시까지 등록한 요청만 받습니다. 늦은 요청은 다음 날 출고로 안내해 주세요."));
        for (int i = 0; i < NOTICE_COUNT; i++) {
            BoardPostReq.CreateNoticeDto notice = new BoardPostReq.CreateNoticeDto(
                    posts.get(i).get(0), posts.get(i).get(1), i >= NOTICE_COUNT - 2, null, null, null);
            history.at(daysAgo((NOTICE_COUNT - 1 - i) * 3), () -> boardPostService.createNotice(principal, notice));
        }
    }

    // 제목, 내용, 답변. %s는 상품이나 출고처 이름
    private static final Map<BoardPostCategory, List<List<String>>> HANDOVERS = Map.of(
            BoardPostCategory.INBOUND, List.of(
                    List.of("%s 입고 수량 확인 요청", "납품서와 하차 수량이 다릅니다. 검수 전에 다시 세어 주세요.", "다시 세어 보니 납품서와 맞습니다."),
                    List.of("%s 상자 파손 확인", "겉 상자가 눌린 것이 있습니다. 안쪽 포장까지 확인해 주세요.", "안쪽 포장은 이상 없습니다."),
                    List.of("%s 납품 차량 도착 지연", "한 시간쯤 늦는다고 연락이 왔습니다. 1번 도크를 비워 두세요.", "1번 도크를 비워 두었습니다."),
                    List.of("%s 유통기한 표시 확인", "상자와 낱개의 유통기한 표시가 다릅니다. 공급사에 확인해 주세요.", "공급사에 확인했고 낱개 표시가 맞습니다.")),
            BoardPostCategory.INVENTORY, List.of(
                    List.of("%s 보관 위치 정리", "같은 상품이 두 곳에 나뉘어 있습니다. 한 곳으로 모아 주세요.", "한 곳으로 옮겼습니다."),
                    List.of("%s 실사 수량 차이", "전산보다 1개 적습니다. 주변 위치를 한 번 더 확인해 주세요.", "옆 칸에서 찾아 제자리에 두었습니다."),
                    List.of("%s 유통기한 임박 재고 확인", "일주일 안에 만료되는 LOT가 있습니다. 먼저 나갈 수 있게 앞쪽으로 옮겨 주세요.", "앞쪽으로 옮겼습니다."),
                    List.of("%s 선반 이름표 교체", "이름표가 떨어져 있습니다. 새로 붙여 주세요.", "새 이름표를 붙였습니다.")),
            BoardPostCategory.OUTBOUND, List.of(
                    List.of("%s 출고 차량 시간 변경", "배송 차량이 오후 2시로 바뀌었습니다. 상차 순서를 조정해 주세요.", "상차 순서를 바꿨습니다."),
                    List.of("%s 납품 장소 변경", "이번 주는 후문 하차장으로 납품합니다. 기사님께 전달해 주세요.", "기사님께 전달했습니다."),
                    List.of("%s 포장 방법 요청", "냉장과 상온 상품을 다른 상자에 담아 달라고 합니다.", "나눠서 포장했습니다."),
                    List.of("%s 거래명세서 추가 요청", "명세서를 한 부 더 넣어 달라고 합니다.", "두 부 넣었습니다.")),
            BoardPostCategory.QUALITY, List.of(
                    List.of("%s 포장 상태 점검", "포장이 들뜬 상품이 있습니다. 같은 LOT를 점검해 주세요.", "같은 LOT를 확인했고 다른 상품은 이상 없습니다."),
                    List.of("%s 보관 온도 확인", "오전에 보관 온도가 기준보다 높았습니다. 상품 온도를 재 주세요.", "상품 온도는 기준 안에 있습니다."),
                    List.of("%s 반품 재검수 요청", "반품 사유와 실제 상태가 다릅니다. 다시 검수해 주세요.", "다시 검수해 처리했습니다."),
                    List.of("%s 표시 사항 확인", "원산지 표시가 흐립니다. 출고해도 되는지 확인해 주세요.", "표시 라벨을 다시 붙였습니다.")));

    // 분류별 담당자가 쓰고 동료가 답변, 오래된 글은 대부분 완료
    private void handovers(Long orgId, Long userId, DemoTeam team, List<DemoProduct> products, List<Shipped> shipped) {
        BoardPostCategory[] categories = BoardPostCategory.values();
        for (int i = 0; i < HANDOVER_COUNT; i++) {
            BoardPostCategory category = categories[i % categories.length];
            int round = i / categories.length;
            List<String> texts = HANDOVERS.get(category).get(round % 4);
            Shipped target = shipped.get(i * shipped.size() / HANDOVER_COUNT);
            boolean outbound = category == BoardPostCategory.OUTBOUND;
            String subject = outbound ? target.customerName() : products.get(i * 7 % products.size()).name();
            List<Long> members = team.of(category);
            Long writerId = i % 10 == 3 ? userId : members.get(round % 2);
            Long replierId = members.get((round + 1) % 2);
            boolean done = i < 40 ? i % 10 != 9 : i % 5 == 0;
            boolean commented = done || i % 4 == 0;
            BoardPostReq.CreateHandoverDto handover = new BoardPostReq.CreateHandoverDto(category,
                    texts.get(0).formatted(subject), texts.get(1), outbound ? target.orderId() : null);
            history.at(daysAgo((HANDOVER_COUNT - 1 - i) * OUTBOUND_DAYS / HANDOVER_COUNT), () -> {
                Long postId = boardPostService.createHandover(orgId, writerId, handover).getId();
                if (commented) {
                    boardCommentService.createComment(orgId, postId, replierId,
                            new BoardCommentReq.CreateCommentDto(done ? texts.get(2) : "확인하고 있습니다."));
                }
                if (done) {
                    boardPostService.changeStatus(new JwtPrincipal(replierId, orgId, ADMIN_ID, List.of()), postId,
                            new BoardPostReq.StatusDto(BoardPostStatus.DONE));
                }
                return postId;
            });
        }
    }

    private String temperature(StorageType type) {
        return switch (type) {
            case CHILLED -> "4";
            case FROZEN -> "-20";
            default -> null;
        };
    }

    // 온도대별 품목과 규격 5종으로 만드는 상품
    private record Item(String name, ProductCategoryGroup group) {
    }

    private static final List<String> SIZES = List.of("소형", "중형", "대형", "묶음", "업소용");
    private static final Map<StorageType, List<Item>> ITEMS = Map.of(
            StorageType.CHILLED, List.of(
                    new Item("저지방 우유", ProductCategoryGroup.DAIRY), new Item("딸기 요거트", ProductCategoryGroup.DAIRY),
                    new Item("슬라이스 치즈", ProductCategoryGroup.DAIRY), new Item("모차렐라 치즈", ProductCategoryGroup.DAIRY),
                    new Item("버터", ProductCategoryGroup.DAIRY), new Item("생크림", ProductCategoryGroup.DAIRY),
                    new Item("연두부", ProductCategoryGroup.PROCESSED_FOOD), new Item("메추리알", ProductCategoryGroup.LIVESTOCK),
                    new Item("닭가슴살", ProductCategoryGroup.LIVESTOCK), new Item("한우 불고기", ProductCategoryGroup.LIVESTOCK),
                    new Item("돼지 앞다리살", ProductCategoryGroup.LIVESTOCK), new Item("소시지", ProductCategoryGroup.LIVESTOCK),
                    new Item("어묵", ProductCategoryGroup.SEAFOOD), new Item("맛살", ProductCategoryGroup.SEAFOOD),
                    new Item("손질 오징어", ProductCategoryGroup.SEAFOOD), new Item("포기김치", ProductCategoryGroup.PROCESSED_FOOD),
                    new Item("단무지", ProductCategoryGroup.PROCESSED_FOOD), new Item("생면", ProductCategoryGroup.PROCESSED_FOOD),
                    new Item("샐러드 채소", ProductCategoryGroup.AGRICULTURE), new Item("콩나물", ProductCategoryGroup.AGRICULTURE)),
            StorageType.AMBIENT, List.of(
                    new Item("현미", ProductCategoryGroup.AGRICULTURE), new Item("찹쌀", ProductCategoryGroup.AGRICULTURE),
                    new Item("감자", ProductCategoryGroup.AGRICULTURE), new Item("양파", ProductCategoryGroup.AGRICULTURE),
                    new Item("볶음 멸치", ProductCategoryGroup.SEAFOOD), new Item("건미역", ProductCategoryGroup.SEAFOOD),
                    new Item("구운 김", ProductCategoryGroup.SEAFOOD), new Item("멸균 우유", ProductCategoryGroup.DAIRY),
                    new Item("분유", ProductCategoryGroup.DAIRY), new Item("밀가루", ProductCategoryGroup.PROCESSED_FOOD),
                    new Item("설탕", ProductCategoryGroup.PROCESSED_FOOD), new Item("소금", ProductCategoryGroup.PROCESSED_FOOD),
                    new Item("간장", ProductCategoryGroup.PROCESSED_FOOD), new Item("고추장", ProductCategoryGroup.PROCESSED_FOOD),
                    new Item("된장", ProductCategoryGroup.PROCESSED_FOOD), new Item("참치 통조림", ProductCategoryGroup.SEAFOOD),
                    new Item("당면", ProductCategoryGroup.PROCESSED_FOOD), new Item("즉석밥", ProductCategoryGroup.PROCESSED_FOOD),
                    new Item("카레 가루", ProductCategoryGroup.PROCESSED_FOOD), new Item("생수", ProductCategoryGroup.PROCESSED_FOOD)),
            StorageType.FROZEN, List.of(
                    new Item("냉동 돈가스", ProductCategoryGroup.LIVESTOCK), new Item("냉동 닭다리", ProductCategoryGroup.LIVESTOCK),
                    new Item("냉동 차돌박이", ProductCategoryGroup.LIVESTOCK), new Item("냉동 떡갈비", ProductCategoryGroup.LIVESTOCK),
                    new Item("냉동 갈치", ProductCategoryGroup.SEAFOOD), new Item("냉동 오징어", ProductCategoryGroup.SEAFOOD),
                    new Item("냉동 바지락", ProductCategoryGroup.SEAFOOD), new Item("냉동 동태", ProductCategoryGroup.SEAFOOD),
                    new Item("냉동 피자", ProductCategoryGroup.PROCESSED_FOOD), new Item("냉동 볶음밥", ProductCategoryGroup.PROCESSED_FOOD),
                    new Item("냉동 핫도그", ProductCategoryGroup.PROCESSED_FOOD), new Item("냉동 감자튀김", ProductCategoryGroup.PROCESSED_FOOD),
                    new Item("냉동 우동", ProductCategoryGroup.PROCESSED_FOOD), new Item("냉동 찐빵", ProductCategoryGroup.PROCESSED_FOOD),
                    new Item("냉동 치즈볼", ProductCategoryGroup.DAIRY), new Item("아이스크림", ProductCategoryGroup.DAIRY),
                    new Item("냉동 옥수수", ProductCategoryGroup.AGRICULTURE), new Item("냉동 블루베리", ProductCategoryGroup.AGRICULTURE),
                    new Item("냉동 망고", ProductCategoryGroup.AGRICULTURE), new Item("냉동 완두콩", ProductCategoryGroup.AGRICULTURE)));

    // 대표 상품 10종과 품목·규격을 조합한 나머지 상품
    private List<DemoProduct> bulkProducts(Long orgId, Map<ProductCategoryGroup, Long> categoryIds, Long warehouseId, Long milk, Long rice, Long dumpling) {
        Map<StorageType, List<Long>> locations = Map.of(
                StorageType.AMBIENT, ambientLocations(orgId, warehouseId),
                StorageType.CHILLED, bulkLocations(orgId, warehouseId, "R", StorageType.CHILLED, 900),
                StorageType.FROZEN, bulkLocations(orgId, warehouseId, "F", StorageType.FROZEN, 900));
        List<DemoProduct> products = new ArrayList<>(List.of(
                new DemoProduct(milk, "우유 1L", StorageType.CHILLED, locations.get(StorageType.CHILLED).get(0)),
                new DemoProduct(rice, "쌀 10kg", StorageType.AMBIENT, locations.get(StorageType.AMBIENT).get(0)),
                new DemoProduct(dumpling, "냉동 만두 1kg", StorageType.FROZEN, locations.get(StorageType.FROZEN).get(0))));
        newProduct(orgId, categoryIds, locations, products, "DEMO-YOGURT", "플레인 요거트", StorageType.CHILLED, ProductCategoryGroup.DAIRY);
        newProduct(orgId, categoryIds, locations, products, "DEMO-TOFU", "두부 300g", StorageType.CHILLED, ProductCategoryGroup.PROCESSED_FOOD);
        newProduct(orgId, categoryIds, locations, products, "DEMO-EGG", "달걀 30구", StorageType.CHILLED, ProductCategoryGroup.LIVESTOCK);
        newProduct(orgId, categoryIds, locations, products, "DEMO-RAMEN", "라면 5입", StorageType.AMBIENT, ProductCategoryGroup.PROCESSED_FOOD);
        newProduct(orgId, categoryIds, locations, products, "DEMO-OIL", "식용유 1.8L", StorageType.AMBIENT, ProductCategoryGroup.PROCESSED_FOOD);
        newProduct(orgId, categoryIds, locations, products, "DEMO-FISH", "냉동 고등어 1kg", StorageType.FROZEN, ProductCategoryGroup.SEAFOOD);
        newProduct(orgId, categoryIds, locations, products, "DEMO-PORK", "냉동 삼겹살 1kg", StorageType.FROZEN, ProductCategoryGroup.LIVESTOCK);
        List<StorageType> types = List.of(StorageType.CHILLED, StorageType.AMBIENT, StorageType.FROZEN);
        for (int i = 0; products.size() < PRODUCT_COUNT; i++) {
            StorageType type = types.get(i % types.size());
            List<Item> items = ITEMS.get(type);
            int order = i / types.size();
            Item item = items.get(order % items.size());
            newProduct(orgId, categoryIds, locations, products, "DEMO-%04d".formatted(i + 1),
                    item.name() + " " + SIZES.get(order / items.size()), type, item.group());
        }
        return products;
    }

    private void newProduct(Long orgId, Map<ProductCategoryGroup, Long> categoryIds, Map<StorageType, List<Long>> locations,
                            List<DemoProduct> products, String sku, String name, StorageType type,
                            ProductCategoryGroup group) {
        List<Long> places = locations.get(type);
        products.add(new DemoProduct(product(orgId, categoryIds, sku, name, type, group), name, type,
                places.get(products.size() / 3 % places.size())));
    }

    // 상온 랙 A·B·C에 8칸씩, 상품이 세 랙에 고루 놓이게 번갈아 담음
    private List<Long> ambientLocations(Long orgId, Long warehouseId) {
        List<List<Long>> racks = List.of("A", "B", "C").stream()
                .map(zone -> bulkLocations(orgId, warehouseId, zone, StorageType.AMBIENT, 900))
                .toList();
        return IntStream.range(0, 8).boxed()
                .flatMap(i -> racks.stream().map(rack -> rack.get(i)))
                .toList();
    }

    // 구역마다 8칸
    private List<Long> bulkLocations(Long orgId, Long warehouseId, String zone, StorageType type, int capacity) {
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            ids.add(storageLocationService.addStorageLocation(orgId, warehouseId,
                    new StorageLocationRequest.AddStorageLocation(
                            "%s-%02d-%02d".formatted(zone, 2 + i / 4, 1 + i % 4), type, capacity)).getId());
        }
        return ids;
    }

    // 먼저 들어온 LOT일수록 유통기한이 빠른 입고, 냉장 상품은 짧은 유통기한
    private void bulkStocks(JwtPrincipal principal, List<Long> supplierIds, List<DemoProduct> products) {
        for (int i = 0; i < DAILY_INBOUND_COUNT * INBOUND_DAYS; i++) {
            DemoProduct product = products.get(i % products.size());
            int daysToExpire = product.type() == StorageType.CHILLED ? 8 + i / 35 : 20 + i / 5;
            // FEFO 시연 수량을 지키는 우유 LOT
            int quantity = i % products.size() == 0 ? LOT_QUANTITY
                    : DAILY_LOT_QUANTITIES[i / DAILY_INBOUND_COUNT % DAILY_LOT_QUANTITIES.length];
            stock(principal, supplierIds.get(i % supplierIds.size()), product.id(), quantity, daysToExpire,
                    temperature(product.type()), product.locationId(),
                    daysAgo(INBOUND_DAYS - 1 - i / DAILY_INBOUND_COUNT));
        }
    }

    private List<Customer> bulkCustomers(Long orgId, Long userId, Long mart, Long school) {
        List<Customer> customers = new ArrayList<>(List.of(
                new Customer(mart, "행복마트"), new Customer(school, "한빛초등학교 급식실")));
        List<String> names = List.of("새벽마트", "푸른유치원", "든든식당", "우리편의점",
                "햇살병원 급식실", "중앙시장 상회", "바다분식", "늘봄카페",
                "가온도시락", "은행나무 어린이집", "한결마트", "솔빛고등학교 급식실", "하루반찬",
                "참좋은식당", "강변요양원", "온누리마트", "별빛베이커리", "청솔한식");
        for (int i = 0; i < names.size(); i++) {
            customers.add(new Customer(customer(orgId, userId, "DEMO-C" + (i + 1), names.get(i), "서울시"), names.get(i)));
        }
        return customers;
    }

    // 하루 출고 건수, 주말은 적은 물량
    private List<LocalDateTime> shipTimes() {
        List<LocalDateTime> times = new ArrayList<>();
        LocalDate today = LocalDate.now(clock);
        for (int day = OUTBOUND_DAYS - 1; day >= 0; day--) {
            LocalDate date = today.minusDays(day);
            int count = date.getDayOfWeek().getValue() >= 6 ? WEEKEND_ORDER_COUNT : WEEKDAY_ORDER_COUNT;
            for (int i = 0; i < count && day > 0; i++) {
                times.add(date.atTime(9, 0).plusMinutes(8L * i));
            }
        }
        // 오늘은 지금까지 5분 간격
        LocalDateTime now = LocalDateTime.now(clock);
        for (int i = TODAY_SHIPPED_COUNT; i > 0; i--) {
            LocalDateTime time = now.minusMinutes(5L * i);
            times.add(time.isBefore(today.atStartOfDay()) ? today.atStartOfDay() : time);
        }
        // 주말에 만들면 첫날 물량이 줄어 건수가 같다
        return times.subList(times.size() - SHIPPED_COUNT, times.size());
    }

    // 출고 완료, 검수 중, 피킹 중, 피킹 대기, 할당 전, 재고 부족 순서
    private List<Shipped> bulkOrders(Long orgId, Long userId, DemoTeam team,
                                     List<DemoProduct> products, List<Customer> customers, List<Long> waveOrderIds) {
        List<Shipped> shipped = new ArrayList<>();
        OutboundPriority[] priorities = OutboundPriority.values();
        List<LocalDateTime> shipTimes = shipTimes();
        List<Customer> weighted = new ArrayList<>();
        for (int c = 0; c < customers.size(); c++) {
            for (int w = 0; w < CUSTOMER_WEIGHTS[c % CUSTOMER_WEIGHTS.length]; w++) {
                weighted.add(customers.get(c));
            }
        }
        for (int i = 0; i < BULK_ORDER_COUNT; i++) {
            DemoProduct product = products.get(i % products.size());
            // 재고 부족 건은 가용 재고보다 조금 많은 수량
            // 처리 중인 요청은 남은 재고로 할당되는 작은 수량
            int quantity = i >= REQUESTED_END ? 100 + i % 4 * 20
                    : i >= SHIPPED_COUNT ? 4 + i % 3 : 4 + i % 5 * 2;
            Customer customer = i < SHIPPED_COUNT ? weighted.get(i * 37 % weighted.size())
                    : customers.get(i % customers.size());
            Long customerId = customer.id();
            // 지난 실적은 작업자마다 다른 건수
            int staffIndex = i < SHIPPED_COUNT ? ((i + i / 80) % 5 < 3 ? 0 : 1) : i % 2;
            Long staffId = team.outbound().get(staffIndex);
            // 처리 중인 요청의 긴급은 단계마다 한 건 정도
            OutboundPriority priority = i < SHIPPED_COUNT ? priorities[i % priorities.length]
                    : (i - SHIPPED_COUNT) % 20 == 15 ? OutboundPriority.HIGH
                    : i % 3 == 0 ? OutboundPriority.LOW : OutboundPriority.NORMAL;
            int daysLater = 1 + i % 7;
            // 출고 완료 건만 지난 시각
            LocalDateTime shippedAt = i < SHIPPED_COUNT ? shipTimes.get(i) : null;
            Long orderId = history.at(before(shippedAt, 20 * 60), () -> order(orgId, userId, customerId,
                    priority, daysLater, line(product.id(), quantity)));
            // 납기가 지난 요청 3건
            if (i >= ALLOCATED_END + 3 && i < ALLOCATED_END + 6) {
                history.change("outbound_order_tb", "requested_date", orderId,
                        LocalDate.now(clock).minusDays(1).atTime(18, 0));
            }
            if (i >= ALLOCATED_END) {
                continue;
            }
            history.at(before(shippedAt, 180), () -> {
                allocate(orgId, userId, orderId);
                return orderId;
            });
            if (i >= PICKING_END) {
                if (waveOrderIds.size() < WAVE_ORDER_COUNT) {
                    waveOrderIds.add(orderId);
                }
                continue;
            }
            PickingRes.PickingTaskDto task = pickingService
                    .search(orgId, null, orderId, null, PageRequest.of(0, 1)).content().get(0);
            // 날짜마다 다른 소요 시간과 가끔 있는 지연 작업
            int minutes = shippedAt == null ? 0 : i % 97 == 5 ? 40
                    : 9 + i % 10 + staffIndex * 4 + DAILY_PICKING_MINUTES[(int) (shippedAt.toLocalDate().toEpochDay() % 7)];
            LocalDateTime startedAt = before(shippedAt, 40 + minutes);
            LocalDateTime pickedAt = before(shippedAt, 40);
            history.at(startedAt, () -> pickingService.start(orgId, staffId, task.id()));
            if (i >= INSPECTING_END) {
                // 방치된 피킹 2건
                if (i < INSPECTING_END + 2) {
                    history.change("picking_task_tb", "started_at", task.id(),
                            LocalDateTime.now(clock).minusMinutes(90));
                }
                continue;
            }
            // 80건 중 1건은 2개 부족
            String shortReason = i % 80 == 0 ? SHORT_REASONS.get(i / 80 % SHORT_REASONS.size()) : null;
            Long firstLineId = task.lines().get(0).id();
            PickingReq.CompleteDto picked = new PickingReq.CompleteDto(task.lines().stream()
                    .map(l -> shortReason != null && l.id().equals(firstLineId) && l.allocatedQuantity() > 2
                            ? new PickingReq.LineDto(l.id(), l.allocatedQuantity() - 2, shortReason)
                            : new PickingReq.LineDto(l.id(), l.allocatedQuantity(), null))
                    .toList());
            history.at(pickedAt, () -> pickingService.complete(orgId, staffId, task.id(), picked));
            if (i == INSPECTING_END - 1) {
                shippingInspectionService.inspect(orgId, userId, orderId,
                        new ShippingInspectionReq.CreateDto(ShippingInspectionResult.FAILED, "포장 오염", true));
                continue;
            }
            // 90건 중 1건은 불합격 후 다시 피킹
            if (i < SHIPPED_COUNT && i % 90 == 11) {
                String failReason = FAIL_REASONS.get(i / 90 % FAIL_REASONS.size());
                history.at(before(shippedAt, 35), () -> shippingInspectionService.inspect(orgId, userId, orderId,
                        new ShippingInspectionReq.CreateDto(ShippingInspectionResult.FAILED, failReason, null)));
                history.at(before(shippedAt, 32), () -> pickingService.start(orgId, staffId, task.id()));
                history.at(before(shippedAt, 28), () -> pickingService.complete(orgId, staffId, task.id(), picked));
            }
            if (i >= SHIPPED_COUNT) {
                history.change("picking_task_tb", "started_at", task.id(),
                        LocalDateTime.now(clock).minusMinutes(10 + i % 10));
                continue;
            }
            history.at(before(shippedAt, 20), () -> shippingInspectionService.inspect(orgId, userId, orderId,
                    new ShippingInspectionReq.CreateDto(ShippingInspectionResult.PASSED, null, null)));
            history.at(shippedAt, () -> shipmentService.confirm(orgId, userId, orderId));
            history.change("picking_task_tb", "started_at", task.id(), startedAt);
            history.change("picking_task_tb", "completed_at", task.id(), pickedAt);
            history.change("outbound_order_tb", "requested_date", orderId, shippedAt.toLocalDate().atTime(18, 0));
            history.change("outbound_order_tb", "shipped_at", orderId, shippedAt);
            shipped.add(new Shipped(orderId, task.lines().get(0).inventoryLotId(), product, customer.name(), shippedAt));
        }
        return shipped;
    }

    private LocalDateTime before(LocalDateTime time, int minutes) {
        return time == null ? null : time.minusMinutes(minutes);
    }

    // 검수 전 8, 검수 중 6, 재입고 12, 폐기 5, 격리 5. 최근 출고일수록 처리 전이고 뒤 번호
    private void bulkReturns(Long orgId, Long userId, List<Shipped> shipped) {
        List<String> reasons = List.of("포장 파손", "오배송", "수량 초과 납품", "온도 이탈 의심", "주문 취소");
        // 반품 거부, 다른 반품이 쓰지 않는 출고 건을 먼저 등록해 목록 뒤쪽에 배치
        for (int offset : new int[]{563, 533, 503}) {
            Shipped target = shipped.get(shipped.size() - offset);
            history.at(untilNow(target.shippedAt().plusHours(26)), () -> {
                Long returnId = returnOrderService.register(orgId, userId,
                        new ReturnOrderReq(target.orderId(), "단순 변심",
                                List.of(new ReturnOrderReq.ReturnLineReq(target.product().id(), 1)))).getId();
                returnOrderService.inspection(orgId, userId, returnId,
                        new ReturnInspectionReq(InspectionResult.REJECT, "반품 사유 미해당"));
                return returnId;
            });
        }
        // 오래된 것부터 등록해야 처리 전 반품이 목록 첫 쪽에 온다
        for (int i = RETURN_COUNT - 1; i >= 0; i--) {
            Shipped target = shipped.get(shipped.size() - 1 - i * shipped.size() / RETURN_COUNT);
            int index = i;
            history.at(untilNow(target.shippedAt().plusHours(26)), () -> {
                returnOrder(orgId, userId, target, index, reasons.get(index % reasons.size()));
                return index;
            });
        }
    }

    private void returnOrder(Long orgId, Long userId, Shipped target, int index, String reason) {
        int quantity = 2;
        Long returnId = returnOrderService.register(orgId, userId, new ReturnOrderReq(target.orderId(), reason,
                List.of(new ReturnOrderReq.ReturnLineReq(target.product().id(), quantity)))).getId();
        if (index < 8) {
            return;
        }
        InspectionResult result = index >= 31 ? InspectionResult.QUARANTINE
                : index >= 26 ? InspectionResult.DISPOSE : InspectionResult.RESTOCKABLE;
        returnOrderService.inspection(orgId, userId, returnId, new ReturnInspectionReq(result, "검수 완료"));
        String key = "demo-return-" + returnId;
        if (index >= 31) {
            returnOrderService.quarantine(orgId, userId, returnId, key, new ReturnQuarantineReq(
                    target.lotId(), target.product().locationId(), quantity, "품질 확인 필요"));
        } else if (index >= 26) {
            returnOrderService.dispose(orgId, userId, returnId, key,
                    new ReturnDisposalReq(quantity, "재판매 불가"));
        } else if (index >= 14) {
            returnOrderService.restock(orgId, userId, returnId, key, new ReturnRestockReq(
                    target.lotId(), target.product().locationId(), quantity));
        }
    }

    // 결제 연동 없는 로컬 구독
    private void subscribe(Long orgId, Long userId) {
        Subscription subscription = activate(orgId);
        payments(subscription, userId, subscription.getPlan().getMonthlyPrice(), LocalDateTime.now(clock));
    }

    private Subscription activate(Long orgId) {
        Organization organization = organizationRepository.findById(orgId).orElseThrow();
        SubscriptionPlan plan = subscriptionPlanRepository.findAll().get(0);
        BillingKey billingKey = billingKeyRepository.save(
                BillingKey.create(organization, "demo-billing-key-" + orgId, "법인카드"));
        Subscription subscription = Subscription.create(organization, plan, billingKey);
        subscription.activate(LocalDateTime.now(clock));
        return subscriptionRepository.save(subscription);
    }

    // 완료 3건, 실패 1건, 환불 1건
    private void payments(Subscription subscription, Long userId, BigDecimal amount, LocalDateTime now) {
        User user = userRepository.findById(userId).orElseThrow();
        for (int month = 0; month < 5; month++) {
            Payment payment = Payment.create(subscription, user,
                    "demo-payment-" + userId + "-" + month, amount);
            LocalDateTime paidAt = now.minusMonths(month);
            if (month == 3) {
                payment.markFailed("카드 한도 초과");
            } else {
                payment.markPaid(amount, paidAt);
            }
            if (month == 4) {
                payment.markRefunded(paidAt.plusDays(1));
            }
            paymentRepository.save(payment);
        }
    }

    private Long product(Long orgId, Map<ProductCategoryGroup, Long> categoryIds,
                         String sku, String name, StorageType type, ProductCategoryGroup group) {
        Long id = productService.addProduct(orgId, new ProductRequest.AddProduct(
                sku, name, type, group, categoryIds.get(group), null, null)).getId();
        // 신규 상품의 기본 상태는 비활성
        productService.updateProduct(id, orgId,
                new ProductRequest.UpdateProduct(null, InventoryStatus.ACTIVE, null, null, null, null));
        return id;
    }

    private Long location(Long orgId, Long warehouseId, String code, StorageType type) {
        return storageLocationService.addStorageLocation(orgId, warehouseId,
                new StorageLocationRequest.AddStorageLocation(code, type, 1000)).getId();
    }

    // 출고보다 먼저 들어와 있던 기본 재고
    private void stock(JwtPrincipal principal, Long supplierId, Long productId, int quantity,
                       int daysToExpire, String temperature, Long locationId) {
        stock(principal, supplierId, productId, quantity, daysToExpire, temperature, locationId,
                daysAgo(INBOUND_DAYS - 1));
    }

    // 입고 검수로 LOT 생성 후 적치
    private void stock(JwtPrincipal principal, Long supplierId, Long productId, int quantity,
                       int daysToExpire, String temperature, Long locationId, LocalDateTime receivedAt) {
        history.at(receivedAt, () -> {
            InboundOrderRes.InboundRes inbound = receive(principal, supplierId, productId, quantity,
                    LocalDate.now(clock).plusDays(daysToExpire), temperature, receivedAt);
            // 입고 확정이 만든 적치 작업의 완료
            for (PutawayRes.PutawayListRes task : putawayService.putawayList(principal, inbound.inboundOrderId(),
                    null, null, PageRequest.of(0, 10)).content()) {
                putawayService.startPutaway(task.taskId(), principal);
                putawayService.completePutaway(task.taskId(), principal, new PutawayReq.CompletePutawayReq(
                        locationId, task.plannedQuantity(), task.plannedQuantity()));
            }
            return inbound;
        });
    }

    private InboundOrderRes.InboundRes inbound(JwtPrincipal principal, Long supplierId, Long productId,
                                               int quantity, LocalDate expectedDate) {
        return inboundOrderService.createOrder(principal,
                new InboundOrderReq.OrderReq(supplierId, expectedDate,
                        List.of(new InboundOrderReq.LineReq(quantity, productId))));
    }

    // 요청부터 검수·확정까지, 적치 대기 상태
    private InboundOrderRes.InboundRes receive(JwtPrincipal principal, Long supplierId, Long productId, int quantity,
                                               LocalDate expirationDate, String temperature, LocalDateTime receivedAt) {
        InboundOrderRes.InboundRes inbound = inspect(principal, supplierId, productId, quantity, expirationDate,
                temperature, receivedAt);
        inboundOrderService.confirm(principal, inbound.inboundOrderId());
        return inbound;
    }

    // 전량 합격, 입고 확정 전 상태
    private InboundOrderRes.InboundRes inspect(JwtPrincipal principal, Long supplierId, Long productId, int quantity,
                                               LocalDate expirationDate, String temperature, LocalDateTime receivedAt) {
        InboundOrderRes.InboundRes inbound =
                inbound(principal, supplierId, productId, quantity, receivedAt.toLocalDate());
        LocalDateTime manufactured = receivedAt.minusDays(1);
        inboundOrderService.startInspection(principal, inbound.inboundOrderId());
        inboundOrderService.inspection(principal, new InboundOrderReq.OrderInspectionReq(
                inbound.lines().stream()
                        .map(l -> new InboundOrderReq.InspectionReq(l.inboundLineId(), List.of(
                                new InboundOrderReq.LotInspectionReq(quantity, manufactured,
                                        expirationDate.atTime(manufactured.toLocalTime()), null,
                                        temperature == null ? null : new BigDecimal(temperature), quantity, 0))))
                        .toList()), inbound.inboundOrderId());
        return inbound;
    }

    private Long customer(Long orgId, Long userId, String code, String name, String address) {
        return history.at(daysAgo(INBOUND_DAYS - 1),
                () -> customerService.create(orgId, userId, new CustomerReq.CreateDto(code, name, address)).id());
    }

    private OutboundOrderReq.LineDto line(Long productId, int quantity) {
        return new OutboundOrderReq.LineDto(productId, quantity);
    }

    private Long order(Long orgId, Long userId, Long customerId, OutboundPriority priority,
                       OutboundOrderReq.LineDto... lines) {
        return order(orgId, userId, customerId, priority, 3, lines);
    }

    private Long order(Long orgId, Long userId, Long customerId, OutboundPriority priority, int daysLater,
                       OutboundOrderReq.LineDto... lines) {
        return outboundOrderService.create(orgId, userId, new OutboundOrderReq.CreateDto(
                LocalDateTime.now(clock).plusDays(daysLater), customerId, List.of(lines), priority)).id();
    }

    private void allocate(Long orgId, Long userId, Long orderId) {
        allocationService.allocate(orgId, userId, orderId);
    }
}
