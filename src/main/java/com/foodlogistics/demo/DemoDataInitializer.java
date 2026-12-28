package com.foodlogistics.demo;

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

    // 기본 시나리오를 포함한 목표 건수
    private static final int INBOUND_COUNT = 100;
    private static final int REQUESTED_INBOUND_COUNT = 18;
    private static final int INSPECTED_INBOUND_COUNT = 8;
    private static final int PUTAWAY_INBOUND_COUNT = 14;
    private static final int OUTBOUND_COUNT = 192;
    private static final int SHIPPED_COUNT = 105;
    // 출고 완료 이후의 단계별 끝 순번
    private static final int INSPECTING_END = SHIPPED_COUNT + 13;
    private static final int PICKING_END = INSPECTING_END + 13;
    private static final int ALLOCATED_END = PICKING_END + 27;
    private static final int REQUESTED_END = ALLOCATED_END + 22;
    private static final int WAVE_ORDER_COUNT = 6;
    private static final int RETURN_COUNT = 100;
    private static final int TODAY_ORDER_COUNT = 6;
    private static final int NOTICE_COUNT = 10;
    private static final int HANDOVER_COUNT = 50;

    // 지난 실적의 기간, 재고가 먼저 쌓이고 출고가 뒤따르는 순서
    private static final int INBOUND_DAYS = 28;
    private static final int OUTBOUND_DAYS = 14;
    private static final int LOT_QUANTITY = 150;

    // 대량 데이터용 상품
    private record DemoProduct(Long id, StorageType type, Long locationId) {
    }

    private static final Map<String, ProductCategoryGroup> CATEGORIES = Map.of(
            "DEMO-MILK", ProductCategoryGroup.DAIRY, "DEMO-YOGURT", ProductCategoryGroup.DAIRY,
            "DEMO-RICE", ProductCategoryGroup.AGRICULTURE, "DEMO-EGG", ProductCategoryGroup.LIVESTOCK,
            "DEMO-PORK", ProductCategoryGroup.LIVESTOCK, "DEMO-FISH", ProductCategoryGroup.SEAFOOD);

    // 반품 대상이 되는 출고 완료 건
    private record Shipped(Long orderId, Long lotId, DemoProduct product, LocalDateTime shippedAt) {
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
                new UserReq.SignupDto(ADMIN_ID, password, "강현우", "FLoW 식품물류센터"));
        Long orgId = admin.organizationId();
        Long userId = admin.id();
        Long staffId = userService.createUser(orgId,
                new UserReq.CreateUserDto(STAFF_ID, password, "이서연", Set.of(RoleCode.OUTBOUND_STAFF))).id();

        demoStaff(orgId);
        subscribe(orgId, userId);
        // 만드는 동안 늦은 시각에도 당일 출고 허용
        outboundSettingService.changeCutoff(orgId, userId, LocalTime.of(23, 59, 59));
        Map<ProductCategoryGroup, Long> categoryIds = categories(orgId);

        Long warehouseId = warehouseService.addWarehouse(orgId,
                new WarehouseRequest.AddWarehouse("DEMO-WH", "FLoW 제1창고")).getId();
        Long supplierId = supplierService.addSupplier(orgId,
                new SupplierRequest.AddSupplier("DEMO-SUP", "대한식품유통")).getId();

        Long milk = product(orgId, categoryIds, "DEMO-MILK", "우유 1L", StorageType.CHILLED);
        Long rice = product(orgId, categoryIds, "DEMO-RICE", "쌀 10kg", StorageType.AMBIENT);
        Long dumpling = product(orgId, categoryIds, "DEMO-DUMPLING", "냉동 만두 1kg", StorageType.FROZEN);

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
        order(orgId, userId, mart, OutboundPriority.NORMAL, line(dumpling, 1_000));

        List<DemoProduct> products = bulkProducts(orgId, categoryIds, warehouseId, milk, rice, dumpling);
        List<Long> suppliers = suppliers(orgId, supplierId);
        bulkStocks(principal, suppliers, products);
        List<Long> customers = bulkCustomers(orgId, userId, mart, school);
        List<Long> waveOrderIds = new ArrayList<>();
        List<Shipped> shipped = bulkOrders(orgId, userId, staffId, products, customers, waveOrderIds);
        bulkReturns(orgId, userId, shipped);
        todayOrders(orgId, userId, products, customers);
        openInbounds(principal, suppliers, products);
        notices(orgId, userId);
        handovers(orgId, userId, staffId, shipped);
        cancelledOrders(orgId, userId, products, customers);
        featureData.inboundCases(principal, supplierId, milk);
        featureData.pickingWaves(orgId, userId, staffId, waveOrderIds);
        featureData.lotRecalls(orgId, userId, shipped.stream().map(Shipped::lotId).distinct().toList());
        featureData.movements(orgId, userId, Map.of(
                StorageType.AMBIENT, location(orgId, warehouseId, "A-08-01", StorageType.AMBIENT),
                StorageType.CHILLED, location(orgId, warehouseId, "B-08-01", StorageType.CHILLED),
                StorageType.FROZEN, location(orgId, warehouseId, "C-08-01", StorageType.FROZEN)));
        // 할당이 끝난 뒤 적치해 만료 처리할 재고
        Long expiredLocationId = location(orgId, warehouseId, "B-09-01", StorageType.CHILLED);
        for (int i = 0; i < 11; i++) {
            stock(principal, supplierId, milk, 20, 30 + i, "4", expiredLocationId, daysAgo(INBOUND_DAYS - 1));
        }
        featureData.disposalRequests(orgId, userId, expiredLocationId);
        featureData.stocktakes(orgId, userId, warehouseId);
        partialAllocation(principal, supplierId, categoryIds, warehouseId, mart);
        outboundSettingService.changeCutoff(orgId, userId, LocalTime.of(15, 0));
        history.apply();
    }

    // 하루 넘게 기다리는 부분 할당, 48시간이 지나면 자동 해제
    private void partialAllocation(JwtPrincipal principal, Long supplierId, Map<ProductCategoryGroup, Long> categoryIds,
                                   Long warehouseId, Long customerId) {
        Long orgId = principal.organizationId();
        Long userId = principal.userId();
        // 다른 시연 재고를 잡지 않는 전용 상품
        Long shrimp = product(orgId, categoryIds, "DEMO-SHRIMP", "냉동 새우 500g", StorageType.FROZEN);
        stock(principal, supplierId, shrimp, 20, 90, "-20",
                location(orgId, warehouseId, "C-09-01", StorageType.FROZEN));
        history.at(LocalDateTime.now(clock).minusHours(30), () -> {
            Long orderId = order(orgId, userId, customerId, OutboundPriority.NORMAL, line(shrimp, 50));
            allocate(orgId, userId, orderId);
            return orderId;
        });
    }

    // 역할별 직원
    private void demoStaff(Long orgId) {
        staff(orgId, "demo-inbound", "박준호", RoleCode.INBOUND_STAFF);
        staff(orgId, "demo-inbound2", "최유진", RoleCode.INBOUND_STAFF);
        staff(orgId, "demo-inventory", "정민수", RoleCode.INVENTORY_STAFF);
        staff(orgId, "demo-inventory2", "한지원", RoleCode.INVENTORY_STAFF);
        staff(orgId, "demo-quality", "오세영", RoleCode.QUALITY_STAFF);
    }

    private void staff(Long orgId, String loginId, String name, RoleCode role) {
        userService.createUser(orgId, new UserReq.CreateUserDto(loginId, password, name, Set.of(role)));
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
        List<String> names = List.of("한강유업", "들녘농산", "동해수산", "우리식품");
        for (int i = 0; i < names.size(); i++) {
            suppliers.add(supplierService.addSupplier(orgId,
                    new SupplierRequest.AddSupplier("DEMO-SUP" + (i + 2), names.get(i))).getId());
        }
        return suppliers;
    }

    private void cancelledOrders(Long orgId, Long userId, List<DemoProduct> products, List<Long> customers) {
        OutboundCancelReason[] reasons = OutboundCancelReason.values();
        for (int i = 0; i < reasons.length; i++) {
            Long orderId = order(orgId, userId, customers.get(i), OutboundPriority.NORMAL,
                    line(products.get(i).id(), 20));
            outboundOrderService.cancel(orgId, userId, orderId,
                    new OutboundOrderReq.CancelDto(reasons[i], "담당자 확인 후 취소"));
        }
    }

    // 오늘 출고 예정, 4건은 피킹 대기
    private void todayOrders(Long orgId, Long userId, List<DemoProduct> products, List<Long> customers) {
        LocalDateTime tonight = LocalDate.now(clock).atTime(23, 59);
        for (int i = 0; i < TODAY_ORDER_COUNT; i++) {
            Long orderId = outboundOrderService.create(orgId, userId, new OutboundOrderReq.CreateDto(
                    tonight, customers.get(i), List.of(line(products.get(i).id(), i < 4 ? 30 : 10)),
                    i % 3 == 0 ? OutboundPriority.HIGH : OutboundPriority.NORMAL)).id();
            if (i < 4) {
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
                inbound(principal, supplierId, product.id(), 40, LocalDate.now(clock).plusDays(i / 6));
                continue;
            }
            InboundOrderRes.InboundRes inspected = inspect(principal, supplierId, product.id(), 40,
                    LocalDate.now(clock).plusDays(60), temperature(product.type()), LocalDateTime.now(clock));
            if (i >= REQUESTED_INBOUND_COUNT + INSPECTED_INBOUND_COUNT) {
                inboundOrderService.confirm(principal, inspected.inboundOrderId());
            }
        }
    }

    // 상단 고정 2건
    private void notices(Long orgId, Long userId) {
        List<String> titles = List.of("냉동 창고 정기 점검 안내", "유통기한 임박 상품 우선 출고", "지게차 안전 교육 일정",
                "출고 마감 시각 준수 요청", "재고 실사 일정 안내", "입고장 동선 변경", "냉장 온도 기록 방법",
                "반품 상품 격리 구역 안내", "연말 근무 일정", "피킹 카트 반납 위치");
        for (int i = 0; i < NOTICE_COUNT; i++) {
            BoardPostReq.CreateNoticeDto notice = new BoardPostReq.CreateNoticeDto(
                    titles.get(i), titles.get(i) + " 내용입니다. 근무 전에 확인해 주세요.", i < 2, null, null);
            history.at(daysAgo(NOTICE_COUNT - 1 - i), () -> boardPostService.createNotice(orgId, userId, notice));
        }
    }

    // 분류 4종, 3건 중 1건 완료, 2건 중 1건 댓글
    private void handovers(Long orgId, Long userId, Long staffId, List<Shipped> shipped) {
        BoardPostCategory[] categories = BoardPostCategory.values();
        for (int i = 0; i < HANDOVER_COUNT; i++) {
            BoardPostCategory category = categories[i % categories.length];
            String subject = switch (category) {
                case INBOUND -> "입고 검수 확인 요청";
                case INVENTORY -> "보관 위치 재고 확인";
                case OUTBOUND -> "출고 차량 시간 변경";
                case QUALITY -> "포장 상태 점검 필요";
            };
            Long writerId = i % 2 == 0 ? userId : staffId;
            Long orderId = category == BoardPostCategory.OUTBOUND ? shipped.get(i).orderId() : null;
            BoardPostReq.CreateHandoverDto handover = new BoardPostReq.CreateHandoverDto(category,
                    subject + " " + (i + 1), subject + " 건입니다. 다음 근무자가 확인해 주세요.", orderId);
            boolean commented = i % 2 == 0;
            boolean done = i % 3 == 0;
            history.at(daysAgo((HANDOVER_COUNT - 1 - i) * OUTBOUND_DAYS / HANDOVER_COUNT), () -> {
                Long postId = boardPostService.createHandover(orgId, writerId, handover).getId();
                if (commented) {
                    boardCommentService.createComment(orgId, postId, staffId,
                            new BoardCommentReq.CreateCommentDto("확인했습니다."));
                }
                if (done) {
                    boardPostService.changeStatus(new JwtPrincipal(writerId, orgId, ADMIN_ID, List.of()), postId,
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

    // 상품 10종과 상품별 보관 위치
    private List<DemoProduct> bulkProducts(Long orgId, Map<ProductCategoryGroup, Long> categoryIds, Long warehouseId, Long milk, Long rice, Long dumpling) {
        List<DemoProduct> products = new ArrayList<>();
        products.add(bulkProduct(orgId, warehouseId, milk, StorageType.CHILLED, "B-02-01"));
        products.add(bulkProduct(orgId, warehouseId, rice, StorageType.AMBIENT, "A-02-01"));
        products.add(bulkProduct(orgId, warehouseId, dumpling, StorageType.FROZEN, "C-02-01"));
        newProduct(orgId, categoryIds, warehouseId, products, "DEMO-YOGURT", "플레인 요거트", StorageType.CHILLED, "B-02-02");
        newProduct(orgId, categoryIds, warehouseId, products, "DEMO-TOFU", "두부 300g", StorageType.CHILLED, "B-02-03");
        newProduct(orgId, categoryIds, warehouseId, products, "DEMO-EGG", "달걀 30구", StorageType.CHILLED, "B-02-04");
        newProduct(orgId, categoryIds, warehouseId, products, "DEMO-RAMEN", "라면 5입", StorageType.AMBIENT, "A-02-02");
        newProduct(orgId, categoryIds, warehouseId, products, "DEMO-OIL", "식용유 1.8L", StorageType.AMBIENT, "A-02-03");
        newProduct(orgId, categoryIds, warehouseId, products, "DEMO-FISH", "냉동 고등어 1kg", StorageType.FROZEN, "C-02-02");
        newProduct(orgId, categoryIds, warehouseId, products, "DEMO-PORK", "냉동 삼겹살 1kg", StorageType.FROZEN, "C-02-03");
        return products;
    }

    private void newProduct(Long orgId, Map<ProductCategoryGroup, Long> categoryIds, Long warehouseId,
                            List<DemoProduct> products,
                            String sku, String name, StorageType type, String locationCode) {
        products.add(bulkProduct(orgId, warehouseId, product(orgId, categoryIds, sku, name, type), type, locationCode));
    }

    private DemoProduct bulkProduct(Long orgId, Long warehouseId, Long productId, StorageType type, String code) {
        return new DemoProduct(productId, type, storageLocationService.addStorageLocation(orgId, warehouseId,
                new StorageLocationRequest.AddStorageLocation(code, type, 2000)).getId());
    }

    // 먼저 들어온 LOT일수록 유통기한이 빠른 입고, 냉장 상품은 짧은 유통기한
    private void bulkStocks(JwtPrincipal principal, List<Long> supplierIds, List<DemoProduct> products) {
        for (int i = 0; i < INBOUND_COUNT - 4; i++) {
            DemoProduct product = products.get(i % products.size());
            int daysToExpire = product.type() == StorageType.CHILLED ? 8 + i / 4 : 20 + i * 2;
            stock(principal, supplierIds.get(i % supplierIds.size()), product.id(), LOT_QUANTITY, daysToExpire,
                    temperature(product.type()), product.locationId(),
                    daysAgo(INBOUND_DAYS - 1 - i * INBOUND_DAYS / (INBOUND_COUNT - 4)));
        }
    }

    private List<Long> bulkCustomers(Long orgId, Long userId, Long mart, Long school) {
        List<Long> customers = new ArrayList<>(List.of(mart, school));
        List<String> names = List.of("새벽마트", "푸른유치원", "든든식당", "우리편의점",
                "햇살병원 급식실", "중앙시장 상회", "바다분식", "늘봄카페");
        for (int i = 0; i < names.size(); i++) {
            customers.add(customer(orgId, userId, "DEMO-C" + (i + 1), names.get(i), "서울시"));
        }
        return customers;
    }

    // 하루 출고 건수, 주말은 적은 물량
    private List<LocalDateTime> shipTimes() {
        List<LocalDateTime> times = new ArrayList<>();
        LocalDate today = LocalDate.now(clock);
        for (int day = OUTBOUND_DAYS - 1; day >= 0; day--) {
            LocalDate date = today.minusDays(day);
            int count = date.getDayOfWeek().getValue() >= 6 ? 4 : 9;
            for (int i = 0; i < count; i++) {
                times.add(untilNow(date.atTime(10, 0).plusMinutes(45L * i)));
            }
        }
        return times;
    }

    // 출고 완료, 검수 중, 피킹 중, 피킹 대기, 할당 전, 재고 부족 순서
    private List<Shipped> bulkOrders(Long orgId, Long userId, Long staffId,
                                     List<DemoProduct> products, List<Long> customers, List<Long> waveOrderIds) {
        List<Shipped> shipped = new ArrayList<>();
        OutboundPriority[] priorities = OutboundPriority.values();
        List<LocalDateTime> shipTimes = shipTimes();
        List<String> shortReasons = List.of("포장 파손", "수량 불일치", "표시 불량");
        for (int i = 0; i < OUTBOUND_COUNT - 5; i++) {
            DemoProduct product = products.get(i % products.size());
            // 재고 부족 건은 가용 재고보다 조금 많은 수량
            // 할당 전 요청은 시연하기 쉬운 작은 수량
            int quantity = i >= REQUESTED_END ? 1_000 + i % 4 * 100
                    : i >= ALLOCATED_END ? 5 + i % 6 * 2 : 30 + i % 6 * 12;
            Long customerId = customers.get(i % customers.size());
            // 처리 중인 요청의 긴급은 단계마다 한 건 정도
            OutboundPriority priority = i < SHIPPED_COUNT ? priorities[i % priorities.length]
                    : i % 20 == 0 ? OutboundPriority.HIGH
                    : i % 3 == 0 ? OutboundPriority.LOW : OutboundPriority.NORMAL;
            int daysLater = 1 + i % 7;
            // 출고 완료 건만 지난 시각
            LocalDateTime shippedAt = i < SHIPPED_COUNT ? shipTimes.get(i) : null;
            Long orderId = history.at(before(shippedAt, 20 * 60), () -> order(orgId, userId, customerId,
                    priority, daysLater, line(product.id(), quantity)));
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
                    .search(orgId, null, orderId, PageRequest.of(0, 1)).content().get(0);
            LocalDateTime startedAt = before(shippedAt, 50 + i % 10);
            LocalDateTime pickedAt = before(shippedAt, 40);
            history.at(startedAt, () -> pickingService.start(orgId, staffId, task.id()));
            if (i >= INSPECTING_END) {
                continue;
            }
            // 12건 중 1건은 2개 부족
            String shortReason = i % 12 == 0 ? shortReasons.get(i / 12 % shortReasons.size()) : null;
            Long firstLineId = task.lines().get(0).id();
            history.at(pickedAt, () -> pickingService.complete(orgId, staffId, task.id(),
                    new PickingReq.CompleteDto(task.lines().stream()
                            .map(l -> shortReason != null && l.id().equals(firstLineId) && l.allocatedQuantity() > 2
                                    ? new PickingReq.LineDto(l.id(), l.allocatedQuantity() - 2, shortReason)
                                    : new PickingReq.LineDto(l.id(), l.allocatedQuantity(), null))
                            .toList())));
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
            shipped.add(new Shipped(orderId, task.lines().get(0).inventoryLotId(), product, shippedAt));
        }
        return shipped;
    }

    private LocalDateTime before(LocalDateTime time, int minutes) {
        return time == null ? null : time.minusMinutes(minutes);
    }

    // 검수 전 40, 검수 중 20, 재입고 20, 폐기 10, 격리 10. 최근 출고일수록 처리 전
    private void bulkReturns(Long orgId, Long userId, List<Shipped> shipped) {
        List<String> reasons = List.of("포장 파손", "오배송", "수량 초과 납품", "온도 이탈 의심", "주문 취소");
        for (int i = 0; i < RETURN_COUNT; i++) {
            Shipped target = shipped.get(RETURN_COUNT - 1 - i);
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
        if (index < 40) {
            return;
        }
        InspectionResult result = index >= 90 ? InspectionResult.QUARANTINE
                : index >= 80 ? InspectionResult.DISPOSE : InspectionResult.RESTOCKABLE;
        returnOrderService.inspection(orgId, userId, returnId, new ReturnInspectionReq(result, "검수 완료"));
        String key = "demo-return-" + returnId;
        if (index >= 90) {
            returnOrderService.quarantine(orgId, userId, returnId, key, new ReturnQuarantineReq(
                    target.lotId(), target.product().locationId(), quantity, "품질 확인 필요"));
        } else if (index >= 80) {
            returnOrderService.dispose(orgId, userId, returnId, key,
                    new ReturnDisposalReq(quantity, "재판매 불가"));
        } else if (index >= 60) {
            returnOrderService.restock(orgId, userId, returnId, key, new ReturnRestockReq(
                    target.lotId(), target.product().locationId(), quantity));
        }
    }

    // 결제 연동 없는 로컬 구독
    private void subscribe(Long orgId, Long userId) {
        Organization organization = organizationRepository.findById(orgId).orElseThrow();
        SubscriptionPlan plan = subscriptionPlanRepository.findAll().get(0);
        BillingKey billingKey = billingKeyRepository.save(
                BillingKey.create(organization, "demo-billing-key-" + orgId, "법인카드"));
        Subscription subscription = Subscription.create(organization, plan, billingKey);
        LocalDateTime now = LocalDateTime.now(clock);
        subscription.activate(now);
        subscriptionRepository.save(subscription);
        payments(subscription, userId, plan.getMonthlyPrice(), now);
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
                         String sku, String name, StorageType type) {
        ProductCategoryGroup group = CATEGORIES.getOrDefault(sku, ProductCategoryGroup.PROCESSED_FOOD);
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
