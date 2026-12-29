package com.foodlogistics.outbound.outboundOrder;

import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.audit.AuditLog;
import com.foodlogistics.common.audit.AuditLogRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRes.OrderDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

// 출고 요청 Service를 내장 H2로 확인한다. 테스트마다 롤백한다.
// 가용 재고는 #5 연동 전이라 Service의 임시 고정값(상품마다 100)을 기준으로 한다.
@SpringBootTest
@org.springframework.context.annotation.Import(ShippableStockTestConfig.class)
@Transactional
class OutboundOrderServiceTest {

    private static final int STUB_AVAILABLE = 100;
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Seoul");
    private static final LocalTime DEFAULT_CUTOFF = LocalTime.of(14, 0);

    @Autowired
    ProductRepository productRepository;
    private Long productId;
    private Long secondProductId;
    private Long otherOrgProductId;

    @Autowired
    OutboundOrderService outboundOrderService;

    @Autowired
    OutboundOrderRepository outboundOrderRepository;

    @Autowired
    OrganizationRepository organizationRepository;

    @Autowired
    CustomerRepository customerRepository;

    @Autowired
    UserRepository userRepository;

    @Autowired
    AuditLogRepository auditLogRepository;

    // 조직 FK 때문에 실제 조직 행을 만들어 쓴다. 테스트 트랜잭션과 함께 롤백된다.
    private Long orgId;
    private Long otherOrgId;
    // 출고처 FK 때문에 조직마다 출고처 행을 하나씩 만든다.
    private Long customerId;
    private Long otherCustomerId;
    private Long userId;
    private Long otherUserId;

    @BeforeEach
    void setUpOrganizations() {
        Organization org = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "테스트 조직")
        );
        Organization otherOrg = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "다른 조직")
        );

        orgId = org.getId();
        otherOrgId = otherOrg.getId();
        productId = productRepository.save(Product.builder()
                .status(InventoryStatus.ACTIVE)
                .organization(org).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build()).getId();
        secondProductId = productRepository.save(Product.builder()
                .status(InventoryStatus.ACTIVE)
                .organization(org).sku("SKU-SECOND").name("테스트 상품").storageType(StorageType.CHILLED).build()).getId();
        otherOrgProductId = productRepository.save(Product.builder()
                .status(InventoryStatus.ACTIVE)
                .organization(otherOrg).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build()).getId();

        userId = userRepository.save(User.builder()
                .loginId("test-user-" + orgId)
                .encodedPassword("test-hash")
                .name("테스트 사용자")
                .organization(org)
                .build()).getId();

        otherUserId = userRepository.save(User.builder()
                .loginId("test-user-" + otherOrgId)
                .encodedPassword("test-hash")
                .name("다른 조직 사용자")
                .organization(otherOrg)
                .build()).getId();

        customerId = customerRepository.save(
                Customer.create(org, "C001", "테스트 출고처", null)
        ).getId();

        otherCustomerId = customerRepository.save(
                Customer.create(otherOrg, "C001", "다른 조직 출고처", null)
        ).getId();
    }

    // 오늘부터 N일 뒤 오전 9시 (요청일 규칙이 "오늘 이후"라서 고정 날짜를 쓰지 않는다)
    private static LocalDateTime futureAt(int days) {
        return LocalDate.now(BUSINESS_ZONE).plusDays(days).atTime(9, 0);
    }

    // 테스트 조직(orgId)의 출고처로 요청을 만든다
    private OutboundOrderReq.CreateDto createReq(
            LocalDateTime date,
            OutboundOrderReq.LineDto... lines
    ) {
        return createReqWithCustomer(customerId, date, lines);
    }

    private OutboundOrderReq.CreateDto createReqWithCustomer(
            Long customerId,
            LocalDateTime date,
            OutboundOrderReq.LineDto... lines
    ) {
        return new OutboundOrderReq.CreateDto(date, customerId, List.of(lines), null);
    }

    @Test
    void 없는_상품으로_등록하면_NOT_FOUND() {
        assertApiError(() -> createOrder(
                orgId,
                createReq(futureAt(7), line(Long.MAX_VALUE, 10))
        ), ErrorCode.NOT_FOUND);
    }

    @Test
    void 다른_조직의_상품으로_등록하면_NOT_FOUND() {
        assertApiError(() -> createOrder(
                orgId,
                createReq(futureAt(7), line(otherOrgProductId, 10))
        ), ErrorCode.NOT_FOUND);
    }

    @Test
    void 거래가_중지된_상품으로_등록하면_VALIDATION_FAILED() {
        productRepository.findById(secondProductId).orElseThrow().changeStatus(InventoryStatus.INACTIVE);
        productRepository.flush();

        assertApiError(() -> createOrder(
                orgId,
                createReq(futureAt(7), line(secondProductId, 10))
        ), ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void 삭제된_상품으로_등록하면_VALIDATION_FAILED() {
        productRepository.findById(secondProductId).orElseThrow().changeStatus(InventoryStatus.DELETED);
        productRepository.flush();

        assertApiError(() -> createOrder(
                orgId,
                createReq(futureAt(7), line(secondProductId, 10))
        ), ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void 상품이_중지되면_그_상품이_든_요청은_복사할_수_없다() {
        OrderDto created = createOrder(orgId, createReq(futureAt(7), line(secondProductId, 10)));
        productRepository.findById(secondProductId).orElseThrow().changeStatus(InventoryStatus.INACTIVE);
        productRepository.flush();

        assertApiError(() -> outboundOrderService.copy(orgId, userId, created.id(), null), ErrorCode.VALIDATION_FAILED);
    }

    private OutboundOrderReq.LineDto line(Long productId, int quantity) {
        return new OutboundOrderReq.LineDto(productId, quantity);
    }

    private Long userIdFor(Long targetOrganizationId) {
        return targetOrganizationId.equals(orgId) ? userId : otherUserId;
    }

    private OrderDto createOrder(
            Long targetOrganizationId,
            OutboundOrderReq.CreateDto request
    ) {
        return outboundOrderService.create(
                targetOrganizationId,
                userIdFor(targetOrganizationId),
                request);
    }

    private OrderDto create(Long targetOrganizationId, int quantity) {
        return createOrder(
                targetOrganizationId,
                createReq(futureAt(7), line(productId, quantity))
        );
    }

    private List<AuditLog> logsForAction(String action) {
        return auditLogRepository.findAll().stream()
                .filter(log -> log.getAction().equals(action))
                .toList();
    }

    private void assertApiError(Runnable action, ErrorCode expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(expected);
    }

    // ---------- 등록 ----------

    @Test
    void 재고가_충분하면_REQUESTED로_저장된다() {
        OrderDto res = create(orgId, 20);

        assertThat(res.id()).isNotNull();
        assertThat(res.status()).isEqualTo(OutboundStatus.REQUESTED);
        assertThat(res.lines()).hasSize(1);
        assertThat(res.lines().get(0).id()).isNotNull();
        assertThat(res.lines().get(0).requestedQuantity()).isEqualTo(20);
    }

    @Test
    void 출고_요청_등록_성공_시_감사_로그가_기록된다() {
        OrderDto res = create(orgId, 20);

        List<AuditLog> logs = logsForAction("OUTBOUND_REQUESTED");

        assertThat(logs).hasSize(1);
        assertThat(logs.get(0).getOrganization().getId()).isEqualTo(orgId);
        assertThat(logs.get(0).getUser().getId()).isEqualTo(userId);
        assertThat(logs.get(0).getTargetId()).isEqualTo(res.id());
    }

    // ---------- 우선순위 ----------

    @Test
    void 우선순위를_생략하면_NORMAL로_등록된다() {
        OrderDto res = create(orgId, 20);

        assertThat(res.priority()).isEqualTo(OutboundPriority.NORMAL);
        assertThat(outboundOrderRepository.findById(res.id()).orElseThrow().getPriority())
                .isEqualTo(OutboundPriority.NORMAL);
    }

    @Test
    void 등록할_때_지정한_우선순위가_저장된다() {
        for (OutboundPriority priority : OutboundPriority.values()) {
            OrderDto res = createOrder(orgId, new OutboundOrderReq.CreateDto(
                    futureAt(7), customerId, List.of(line(productId, 10)), priority));

            assertThat(res.priority()).isEqualTo(priority);
            assertThat(outboundOrderRepository.findById(res.id()).orElseThrow().getPriority())
                    .isEqualTo(priority);
        }
    }

    // ---------- 출고처 ----------

    @Test
    void 등록_응답에_출고처_id와_이름이_담긴다() {
        OrderDto res = create(orgId, 20);

        assertThat(res.customerId()).isEqualTo(customerId);
        assertThat(res.customerName()).isEqualTo("테스트 출고처");
    }

    @Test
    void 다른_조직의_출고처로_등록하면_NOT_FOUND() {
        assertApiError(() -> createOrder(
                orgId,
                createReqWithCustomer(otherCustomerId, futureAt(7), line(productId, 10))
        ), ErrorCode.NOT_FOUND);
    }

    @Test
    void 없는_출고처로_등록하면_NOT_FOUND() {
        assertApiError(() -> createOrder(
                orgId,
                createReqWithCustomer(Long.MAX_VALUE, futureAt(7), line(productId, 10))
        ), ErrorCode.NOT_FOUND);
    }

    @Test
    void 사용_중지된_출고처로_등록하면_VALIDATION_FAILED() {
        customerRepository.findById(customerId).orElseThrow().deactivate();

        assertApiError(() -> create(orgId, 10), ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void 가용과_요청이_같으면_REQUESTED() {
        OrderDto res = create(orgId, STUB_AVAILABLE);

        assertThat(res.status()).isEqualTo(OutboundStatus.REQUESTED);
    }

    @Test
    void 한_상품이라도_재고가_부족하면_WAITING_STOCK() {
        OrderDto res = createOrder(
                orgId,
                createReq(
                        futureAt(7),
                        line(productId, 5),
                        line(secondProductId, STUB_AVAILABLE + 1)
                )
        );

        assertThat(res.status()).isEqualTo(OutboundStatus.WAITING_STOCK);
    }

    @Test
    void 같은_상품을_여러_줄로_요청하면_VALIDATION_FAILED이고_저장되지_않는다() {
        assertApiError(() -> createOrder(
                orgId,
                createReq(
                        futureAt(7),
                        line(productId, 60),
                        line(productId, 40)
                )
        ), ErrorCode.VALIDATION_FAILED);

        PageResponse<OrderDto> all = outboundOrderService.search(
                orgId,
                new OutboundOrderReq.SearchDto(null, null, null, null, null, null, null),
                PageRequest.of(0, 20)
        );

        assertThat(all.content()).isEmpty();
    }

    @Test
    void 요청일이_어제이면_VALIDATION_FAILED() {
        LocalDateTime yesterday = LocalDate.now(BUSINESS_ZONE)
                .minusDays(1)
                .atTime(9, 0);

        assertApiError(() -> createOrder(
                orgId,
                createReq(yesterday, line(productId, 10))
        ), ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void 가장_이른_출고일이면_등록된다() {
        // 실행 시각에 따라 가장 이른 출고일(오늘 또는 내일)이 달라지므로 규칙 함수로 계산한다
        LocalDateTime earliest = OutboundRequestDatePolicy
                .earliestRequestDate(LocalDateTime.now(BUSINESS_ZONE), DEFAULT_CUTOFF)
                .atStartOfDay();

        OrderDto res = createOrder(
                orgId,
                createReq(earliest, line(productId, 10))
        );

        assertThat(res.id()).isNotNull();
        assertThat(res.requestedDate()).isEqualTo(earliest);
    }

    @Test
    void 가장_이른_출고일_하루_전이면_VALIDATION_FAILED() {
        LocalDateTime tooEarly = OutboundRequestDatePolicy
                .earliestRequestDate(LocalDateTime.now(BUSINESS_ZONE), DEFAULT_CUTOFF)
                .minusDays(1)
                .atStartOfDay();

        assertApiError(() -> createOrder(
                orgId,
                createReq(tooEarly, line(productId, 10))
        ), ErrorCode.VALIDATION_FAILED);
    }

    // ---------- 상세 ----------

    @Test
    void 상세는_라인마다_현재_가용_수량을_보여준다() {
        OrderDto created = create(orgId, 20);

        OrderDto res = outboundOrderService.detail(orgId, created.id());

        assertThat(res.id()).isEqualTo(created.id());
        assertThat(res.lines().get(0).availableQuantity()).isEqualTo(STUB_AVAILABLE);
    }

    @Test
    void 다른_조직의_요청은_NOT_FOUND() {
        OrderDto created = create(orgId, 20);

        assertApiError(
                () -> outboundOrderService.detail(otherOrgId, created.id()),
                ErrorCode.NOT_FOUND
        );
    }

    @Test
    void 없는_요청은_NOT_FOUND() {
        assertApiError(
                () -> outboundOrderService.detail(orgId, 999_999L),
                ErrorCode.NOT_FOUND
        );
    }

    // ---------- 목록 ----------

    @Test
    void 목록은_같은_조직만_조회하고_상태와_기간으로_거른다() {
        OrderDto requested = createOrder(
                orgId,
                createReq(futureAt(7), line(productId, 10))
        );

        OrderDto waiting = createOrder(
                orgId,
                createReq(futureAt(14), line(productId, STUB_AVAILABLE + 1))
        );

        createOrder(
                otherOrgId,
                createReqWithCustomer(
                        otherCustomerId,
                        futureAt(7),
                        line(otherOrgProductId, 10)
                )
        );

        PageResponse<OrderDto> all = outboundOrderService.search(
                orgId,
                new OutboundOrderReq.SearchDto(null, null, null, null, null, null, null),
                PageRequest.of(0, 20)
        );

        PageResponse<OrderDto> onlyWaiting = outboundOrderService.search(
                orgId,
                new OutboundOrderReq.SearchDto(
                        OutboundStatus.WAITING_STOCK,
                        null,
                        null,
                        null,
                        null
                , null, null),
                PageRequest.of(0, 20)
        );

        PageResponse<OrderDto> inRange = outboundOrderService.search(
                orgId,
                new OutboundOrderReq.SearchDto(
                        null,
                        LocalDate.now(BUSINESS_ZONE).plusDays(5),
                        LocalDate.now(BUSINESS_ZONE).plusDays(10),
                        null,
                        null
                , null, null),
                PageRequest.of(0, 20)
        );

        assertThat(all.content()).extracting(OrderDto::id)
                .containsExactlyInAnyOrder(requested.id(), waiting.id());

        assertThat(onlyWaiting.content()).extracting(OrderDto::id)
                .containsExactly(waiting.id());

        assertThat(inRange.content()).extracting(OrderDto::id)
                .containsExactly(requested.id());
    }

    // ---------- 수량 수정 ----------

    @Test
    void 수량을_늘려_재고가_부족해지면_WAITING_STOCK() {
        OrderDto created = create(orgId, 20);
        Long lineId = created.lines().get(0).id();

        OrderDto res = outboundOrderService.changeQuantity(
                orgId,
                userId,
                created.id(),
                lineId,
                new OutboundOrderReq.ChangeQuantityDto(STUB_AVAILABLE + 1)
        );

        assertThat(res.status()).isEqualTo(OutboundStatus.WAITING_STOCK);
        assertThat(res.lines().get(0).requestedQuantity())
                .isEqualTo(STUB_AVAILABLE + 1);
    }

    @Test
    void 수량을_줄여_재고가_충분해지면_REQUESTED로_돌아간다() {
        OrderDto created = create(orgId, STUB_AVAILABLE + 1);
        Long lineId = created.lines().get(0).id();

        OrderDto res = outboundOrderService.changeQuantity(
                orgId,
                userId,
                created.id(),
                lineId,
                new OutboundOrderReq.ChangeQuantityDto(30)
        );

        assertThat(res.status()).isEqualTo(OutboundStatus.REQUESTED);
    }

    @Test
    void 수량_변경_성공_시_변경_내용이_감사_로그에_기록된다() {
        OrderDto created = create(orgId, 20);
        Long lineId = created.lines().get(0).id();

        outboundOrderService.changeQuantity(
                orgId,
                userId,
                created.id(),
                lineId,
                new OutboundOrderReq.ChangeQuantityDto(30)
        );

        List<AuditLog> logs = logsForAction("OUTBOUND_LINE_QUANTITY_CHANGED");

        assertThat(logs).hasSize(1);
        assertThat(logs.get(0).getOrganization().getId()).isEqualTo(orgId);
        assertThat(logs.get(0).getUser().getId()).isEqualTo(userId);
        assertThat(logs.get(0).getTargetId()).isEqualTo(created.id());
        assertThat(logs.get(0).getChangeSummary())
                .contains("요청 수량: 20 -> 30");
    }

    @Test
    void 수량_변경이_실패하면_수량_변경_감사_로그가_생성되지_않는다() {
        OrderDto created = create(orgId, 20);
        Long lineId = created.lines().get(0).id();

        assertApiError(() -> outboundOrderService.changeQuantity(
                orgId,
                userId,
                created.id(),
                lineId,
                new OutboundOrderReq.ChangeQuantityDto(0)
        ), ErrorCode.VALIDATION_FAILED);

        assertThat(logsForAction("OUTBOUND_LINE_QUANTITY_CHANGED")).isEmpty();
    }

    @Test
    void 다른_조직의_요청은_수정할_수_없다() {
        OrderDto created = create(orgId, 20);
        Long lineId = created.lines().get(0).id();

        assertApiError(() -> outboundOrderService.changeQuantity(
                otherOrgId,
                otherUserId,
                created.id(),
                lineId,
                new OutboundOrderReq.ChangeQuantityDto(30)
        ), ErrorCode.NOT_FOUND);
    }

    // ---------- 요청일·출고처 변경 ----------

    private Long secondCustomerId() {
        Organization org = organizationRepository.findById(orgId).orElseThrow();
        return customerRepository.save(Customer.create(org, "C002", "두 번째 출고처", null)).getId();
    }

    @Test
    void 요청일과_출고처를_바꾸면_응답과_저장값이_바뀐다() {
        OrderDto created = create(orgId, 20);
        Long newCustomerId = secondCustomerId();
        LocalDateTime newDate = futureAt(10);

        OrderDto res = outboundOrderService.update(orgId, userId, created.id(),
                new OutboundOrderReq.UpdateDto(newDate, newCustomerId, null, null));

        assertThat(res.requestedDate()).isEqualTo(newDate);
        OutboundOrder saved = outboundOrderRepository.findById(created.id()).orElseThrow();
        assertThat(saved.getRequestedDate()).isEqualTo(newDate);
        assertThat(saved.getCustomer().getId()).isEqualTo(newCustomerId);
    }

    @Test
    void 보내지_않은_값은_유지한다() {
        OrderDto created = create(orgId, 20);

        outboundOrderService.update(orgId, userId, created.id(),
                new OutboundOrderReq.UpdateDto(futureAt(9), null, null, null));

        OutboundOrder saved = outboundOrderRepository.findById(created.id()).orElseThrow();
        assertThat(saved.getRequestedDate()).isEqualTo(futureAt(9));
        assertThat(saved.getCustomer().getId()).isEqualTo(customerId);
    }

    @Test
    void 변경할_값이_하나도_없으면_VALIDATION_FAILED() {
        OrderDto created = create(orgId, 20);

        assertApiError(() -> outboundOrderService.update(orgId, userId, created.id(),
                new OutboundOrderReq.UpdateDto(null, null, null, null)), ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void 가장_이른_출고일보다_이른_요청일로는_바꿀_수_없다() {
        OrderDto created = create(orgId, 20);

        assertApiError(() -> outboundOrderService.update(orgId, userId, created.id(),
                new OutboundOrderReq.UpdateDto(futureAt(-1), null, null, null)), ErrorCode.VALIDATION_FAILED);
        assertThat(outboundOrderRepository.findById(created.id()).orElseThrow().getRequestedDate())
                .isEqualTo(futureAt(7));
    }

    @Test
    void 없는_출고처와_다른_조직의_출고처로는_바꿀_수_없다() {
        OrderDto created = create(orgId, 20);

        assertApiError(() -> outboundOrderService.update(orgId, userId, created.id(),
                new OutboundOrderReq.UpdateDto(null, Long.MAX_VALUE, null, null)), ErrorCode.NOT_FOUND);
        assertApiError(() -> outboundOrderService.update(orgId, userId, created.id(),
                new OutboundOrderReq.UpdateDto(null, otherCustomerId, null, null)), ErrorCode.NOT_FOUND);
    }

    @Test
    void 사용_중지된_출고처로는_바꿀_수_없다() {
        OrderDto created = create(orgId, 20);
        Long inactiveId = secondCustomerId();
        customerRepository.findById(inactiveId).orElseThrow().deactivate();

        assertApiError(() -> outboundOrderService.update(orgId, userId, created.id(),
                new OutboundOrderReq.UpdateDto(null, inactiveId, null, null)), ErrorCode.VALIDATION_FAILED);
        assertThat(outboundOrderRepository.findById(created.id()).orElseThrow().getCustomer().getId())
                .isEqualTo(customerId);
    }

    @Test
    void 다른_조직의_요청은_바꿀_수_없다() {
        OrderDto created = create(orgId, 20);

        assertApiError(() -> outboundOrderService.update(otherOrgId, otherUserId, created.id(),
                new OutboundOrderReq.UpdateDto(futureAt(9), null, null, null)), ErrorCode.NOT_FOUND);
    }

    @Test
    void 취소된_요청은_바꿀_수_없다() {
        OrderDto created = create(orgId, 20);
        outboundOrderService.cancel(orgId, userId, created.id());

        assertApiError(() -> outboundOrderService.update(orgId, userId, created.id(),
                new OutboundOrderReq.UpdateDto(futureAt(9), null, null, null)), ErrorCode.INVALID_STATE);
    }

    @Test
    void 재고_대기_요청은_바꾼_뒤_재고를_다시_판단한다() {
        OrderDto created = create(orgId, 20);
        ReflectionTestUtils.setField(outboundOrderRepository.findById(created.id()).orElseThrow(),
                "status", OutboundStatus.WAITING_STOCK);

        OrderDto res = outboundOrderService.update(orgId, userId, created.id(),
                new OutboundOrderReq.UpdateDto(futureAt(9), null, null, null));

        assertThat(res.status()).isEqualTo(OutboundStatus.REQUESTED);
    }

    @Test
    void 변경_성공_시_변경_전후가_감사_로그에_기록된다() {
        OrderDto created = create(orgId, 20);
        Long newCustomerId = secondCustomerId();

        outboundOrderService.update(orgId, userId, created.id(),
                new OutboundOrderReq.UpdateDto(futureAt(10), newCustomerId, null, null));

        List<AuditLog> logs = logsForAction("OUTBOUND_UPDATED");
        assertThat(logs).hasSize(1);
        assertThat(logs.get(0).getOrganization().getId()).isEqualTo(orgId);
        assertThat(logs.get(0).getUser().getId()).isEqualTo(userId);
        assertThat(logs.get(0).getTargetId()).isEqualTo(created.id());
        assertThat(logs.get(0).getChangeSummary())
                .contains(futureAt(7) + " -> " + futureAt(10))
                .contains(customerId + " -> " + newCustomerId);
    }

    @Test
    void 변경이_실패하면_변경_감사_로그가_생성되지_않는다() {
        OrderDto created = create(orgId, 20);

        assertApiError(() -> outboundOrderService.update(orgId, userId, created.id(),
                new OutboundOrderReq.UpdateDto(null, null, null, null)), ErrorCode.VALIDATION_FAILED);

        assertThat(logsForAction("OUTBOUND_UPDATED")).isEmpty();
    }

    @Test
    void 요청일과_수량과_우선순위를_한_번에_바꾸고_각각_감사_로그를_남긴다() {
        OrderDto created = create(orgId, 20);
        Long lineId = created.lines().getFirst().id();

        OrderDto res = outboundOrderService.update(orgId, userId, created.id(), new OutboundOrderReq.UpdateDto(
                futureAt(9), null, OutboundPriority.HIGH, List.of(new OutboundOrderReq.UpdateLineDto(lineId, 30))));

        assertThat(res.requestedDate()).isEqualTo(futureAt(9));
        assertThat(res.priority()).isEqualTo(OutboundPriority.HIGH);
        assertThat(res.lines().getFirst().requestedQuantity()).isEqualTo(30);
        assertThat(res.status()).isEqualTo(OutboundStatus.REQUESTED);
        assertThat(logsForAction("OUTBOUND_UPDATED")).hasSize(1);
        assertThat(logsForAction("OUTBOUND_LINE_QUANTITY_CHANGED")).singleElement()
                .satisfies(log -> assertThat(log.getChangeSummary()).contains("20 -> 30"));
        assertThat(logsForAction("OUTBOUND_PRIORITY_CHANGED")).singleElement()
                .satisfies(log -> assertThat(log.getChangeSummary()).contains("NORMAL -> HIGH"));
    }

    @Test
    void 우선순위만_보내면_우선순위만_바꾼다() {
        OrderDto created = create(orgId, 20);

        OrderDto res = outboundOrderService.update(orgId, userId, created.id(),
                new OutboundOrderReq.UpdateDto(null, null, OutboundPriority.LOW, null));

        assertThat(res.priority()).isEqualTo(OutboundPriority.LOW);
        assertThat(res.requestedDate()).isEqualTo(created.requestedDate());
        assertThat(logsForAction("OUTBOUND_UPDATED")).isEmpty();
    }

    @Test
    void 수량을_가용_재고보다_늘리면_재고_대기가_된다() {
        OrderDto created = create(orgId, 20);
        Long lineId = created.lines().getFirst().id();

        OrderDto res = outboundOrderService.update(orgId, userId, created.id(), new OutboundOrderReq.UpdateDto(
                null, null, null, List.of(new OutboundOrderReq.UpdateLineDto(lineId, STUB_AVAILABLE + 1))));

        assertThat(res.status()).isEqualTo(OutboundStatus.WAITING_STOCK);
    }

    @Test
    void 같은_라인을_두_번_보내거나_다른_요청의_라인을_보내면_거부한다() {
        OrderDto created = create(orgId, 20);
        Long lineId = created.lines().getFirst().id();
        Long otherLineId = create(orgId, 10).lines().getFirst().id();

        assertApiError(() -> outboundOrderService.update(orgId, userId, created.id(), new OutboundOrderReq.UpdateDto(
                null, null, null, List.of(new OutboundOrderReq.UpdateLineDto(lineId, 30),
                        new OutboundOrderReq.UpdateLineDto(lineId, 40)))), ErrorCode.VALIDATION_FAILED);
        assertApiError(() -> outboundOrderService.update(orgId, userId, created.id(), new OutboundOrderReq.UpdateDto(
                null, null, null, List.of(new OutboundOrderReq.UpdateLineDto(otherLineId, 30)))), ErrorCode.NOT_FOUND);
    }

    // ---------- 복사 ----------

    @Test
    void 복사하면_같은_출고처_상품_수량_우선순위의_새_요청이_만들어진다() {
        OrderDto created = createOrder(orgId, new OutboundOrderReq.CreateDto(futureAt(7), customerId,
                List.of(line(productId, 20), line(secondProductId, 5)), OutboundPriority.HIGH));

        OrderDto copied = outboundOrderService.copy(orgId, userId, created.id(),
                new OutboundOrderReq.CopyDto(futureAt(14)));

        assertThat(copied.id()).isNotEqualTo(created.id());
        assertThat(copied.status()).isEqualTo(OutboundStatus.REQUESTED);
        assertThat(copied.priority()).isEqualTo(OutboundPriority.HIGH);
        assertThat(copied.requestedDate()).isEqualTo(futureAt(14));
        assertThat(copied.lines()).extracting(OutboundOrderRes.LineDto::productId, OutboundOrderRes.LineDto::requestedQuantity)
                .containsExactlyInAnyOrder(tuple(productId, 20), tuple(secondProductId, 5));
        assertThat(copied.lines()).extracting(OutboundOrderRes.LineDto::id)
                .doesNotContainAnyElementsOf(created.lines().stream().map(OutboundOrderRes.LineDto::id).toList());
        OutboundOrder saved = outboundOrderRepository.findById(copied.id()).orElseThrow();
        assertThat(saved.getCustomer().getId()).isEqualTo(customerId);
    }

    @Test
    void 요청일을_생략하면_가장_이른_출고일로_정한다() {
        OrderDto created = create(orgId, 20);

        OrderDto copied = outboundOrderService.copy(orgId, userId, created.id(), null);

        assertThat(copied.requestedDate().toLocalDate())
                .isEqualTo(OutboundRequestDatePolicy.earliestRequestDate(LocalDateTime.now(BUSINESS_ZONE), DEFAULT_CUTOFF));
    }

    @Test
    void 취소된_요청도_복사할_수_있고_원본은_그대로다() {
        OrderDto created = create(orgId, 20);
        outboundOrderService.cancel(orgId, userId, created.id());

        OrderDto copied = outboundOrderService.copy(orgId, userId, created.id(),
                new OutboundOrderReq.CopyDto(futureAt(10)));

        assertThat(copied.status()).isEqualTo(OutboundStatus.REQUESTED);
        assertThat(outboundOrderRepository.findById(created.id()).orElseThrow().getStatus())
                .isEqualTo(OutboundStatus.CANCELLED);
    }

    @Test
    void 재고가_충분하면_복사한_요청은_REQUESTED가_된다() {
        OrderDto big = create(orgId, STUB_AVAILABLE);

        assertThat(outboundOrderService.copy(orgId, userId, big.id(), null).status())
                .isEqualTo(OutboundStatus.REQUESTED);
    }

    @Test
    void 가장_이른_출고일보다_이른_요청일로는_복사할_수_없다() {
        OrderDto created = create(orgId, 20);

        assertApiError(() -> outboundOrderService.copy(orgId, userId, created.id(),
                new OutboundOrderReq.CopyDto(futureAt(-1))), ErrorCode.VALIDATION_FAILED);
        assertThat(outboundOrderRepository.findAll()).hasSize(1);
    }

    @Test
    void 사용_중지된_출고처의_요청은_복사할_수_없다() {
        OrderDto created = create(orgId, 20);
        customerRepository.findById(customerId).orElseThrow().deactivate();

        assertApiError(() -> outboundOrderService.copy(orgId, userId, created.id(), null),
                ErrorCode.VALIDATION_FAILED);
        assertThat(outboundOrderRepository.findAll()).hasSize(1);
    }

    @Test
    void 없는_요청과_다른_조직의_요청은_복사할_수_없다() {
        OrderDto created = create(orgId, 20);

        assertApiError(() -> outboundOrderService.copy(orgId, userId, Long.MAX_VALUE, null), ErrorCode.NOT_FOUND);
        assertApiError(() -> outboundOrderService.copy(otherOrgId, otherUserId, created.id(), null),
                ErrorCode.NOT_FOUND);
    }

    @Test
    void 복사_성공_시_원본_번호가_감사_로그에_기록된다() {
        OrderDto created = create(orgId, 20);

        OrderDto copied = outboundOrderService.copy(orgId, userId, created.id(),
                new OutboundOrderReq.CopyDto(futureAt(10)));

        List<AuditLog> logs = logsForAction("OUTBOUND_REQUESTED").stream()
                .filter(log -> log.getTargetId().equals(copied.id())).toList();
        assertThat(logs).hasSize(1);
        assertThat(logs.get(0).getUser().getId()).isEqualTo(userId);
        assertThat(logs.get(0).getChangeSummary()).contains("원본 " + created.id());
    }

    // ---------- 취소 사유 ----------

    @Test
    void 사유를_보내고_취소하면_응답과_저장값에_사유가_남는다() {
        OrderDto created = create(orgId, 20);

        OrderDto res = outboundOrderService.cancel(orgId, userId, created.id(),
                new OutboundOrderReq.CancelDto(OutboundCancelReason.DUPLICATE_ORDER, "같은 요청이 두 번 들어옴"));

        assertThat(res.status()).isEqualTo(OutboundStatus.CANCELLED);
        assertThat(res.cancelReason()).isEqualTo(OutboundCancelReason.DUPLICATE_ORDER);
        assertThat(res.cancelMemo()).isEqualTo("같은 요청이 두 번 들어옴");
        OutboundOrder saved = outboundOrderRepository.findById(created.id()).orElseThrow();
        assertThat(saved.getCancelReason()).isEqualTo(OutboundCancelReason.DUPLICATE_ORDER);
    }

    @Test
    void 사유_없이_취소하면_사유는_비어_있다() {
        OrderDto created = create(orgId, 20);

        OrderDto res = outboundOrderService.cancel(orgId, userId, created.id());

        assertThat(res.status()).isEqualTo(OutboundStatus.CANCELLED);
        assertThat(res.cancelReason()).isNull();
        assertThat(res.cancelMemo()).isNull();
    }

    @Test
    void 기타_사유에_메모가_없으면_VALIDATION_FAILED이고_취소되지_않는다() {
        OrderDto created = create(orgId, 20);

        assertApiError(() -> outboundOrderService.cancel(orgId, userId, created.id(),
                new OutboundOrderReq.CancelDto(OutboundCancelReason.OTHER, null)), ErrorCode.VALIDATION_FAILED);

        assertThat(outboundOrderRepository.findById(created.id()).orElseThrow().getStatus())
                .isEqualTo(OutboundStatus.REQUESTED);
        assertThat(logsForAction("OUTBOUND_CANCELLED")).isEmpty();
    }

    @Test
    void 취소_사유와_메모가_감사_로그에_기록된다() {
        OrderDto created = create(orgId, 20);

        outboundOrderService.cancel(orgId, userId, created.id(),
                new OutboundOrderReq.CancelDto(OutboundCancelReason.OUT_OF_STOCK, "입고 지연"));

        List<AuditLog> logs = logsForAction("OUTBOUND_CANCELLED");
        assertThat(logs).hasSize(1);
        assertThat(logs.get(0).getChangeSummary())
                .contains("취소 사유: OUT_OF_STOCK")
                .contains("메모: 입고 지연");
    }

    // ---------- 취소 ----------

    @Test
    void 취소하면_CANCELLED가_되고_이후_수정과_재취소는_INVALID_STATE() {
        OrderDto created = create(orgId, 20);
        Long lineId = created.lines().get(0).id();

        OrderDto res = outboundOrderService.cancel(
                orgId,
                userId,
                created.id()
        );

        assertThat(res.status()).isEqualTo(OutboundStatus.CANCELLED);

        List<AuditLog> logs = logsForAction("OUTBOUND_CANCELLED");

        assertThat(logs).hasSize(1);
        assertThat(logs.get(0).getOrganization().getId()).isEqualTo(orgId);
        assertThat(logs.get(0).getUser().getId()).isEqualTo(userId);
        assertThat(logs.get(0).getTargetId()).isEqualTo(created.id());
        assertThat(logs.get(0).getChangeSummary())
                .contains("출고 요청 상태: REQUESTED -> CANCELLED");

        assertApiError(
                () -> outboundOrderService.cancel(orgId, userId, created.id()),
                ErrorCode.INVALID_STATE
        );

        assertThat(logsForAction("OUTBOUND_CANCELLED")).hasSize(1);

        assertApiError(() -> outboundOrderService.changeQuantity(
                orgId,
                userId,
                created.id(),
                lineId,
                new OutboundOrderReq.ChangeQuantityDto(30)
        ), ErrorCode.INVALID_STATE);
    }

    @Autowired
    FakeShippableStockPort shippableStock;

    @Test
    void 요청일이_지난_주문의_재고_확인은_오늘을_기준으로_한다() {
        OutboundOrder order = OutboundOrder.create(organizationRepository.getReferenceById(orgId),
                customerRepository.getReferenceById(customerId), LocalDateTime.now(BUSINESS_ZONE).minusDays(5));
        order.addLine(productRepository.getReferenceById(productId), 1);
        Long orderId = outboundOrderRepository.save(order).getId();

        outboundOrderService.stockCheck(orgId, orderId);

        assertThat(shippableStock.lastBaseDate()).isEqualTo(LocalDate.now(BUSINESS_ZONE));
    }

    @Test
    void 취소_메모가_길어도_취소되고_감사_로그는_255자를_넘지_않는다() {
        Long orderId = outboundOrderService.create(orgId, userId, new OutboundOrderReq.CreateDto(
                LocalDateTime.now(BUSINESS_ZONE).plusDays(3), customerId,
                List.of(new OutboundOrderReq.LineDto(productId, 1)), null)).id();

        outboundOrderService.cancel(orgId, userId, orderId,
                new OutboundOrderReq.CancelDto(OutboundCancelReason.OTHER, "가".repeat(500)));

        assertThat(outboundOrderRepository.findById(orderId).orElseThrow().getStatus())
                .isEqualTo(OutboundStatus.CANCELLED);
        assertThat(auditLogRepository.findAll()).filteredOn(log -> "OUTBOUND_CANCELLED".equals(log.getAction()))
                .allSatisfy(log -> assertThat(log.getChangeSummary()).hasSizeLessThanOrEqualTo(255))
                .isNotEmpty();
    }
}
