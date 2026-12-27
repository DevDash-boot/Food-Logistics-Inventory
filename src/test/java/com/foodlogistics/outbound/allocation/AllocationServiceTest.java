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
import com.foodlogistics.common.audit.AuditLog;
import com.foodlogistics.common.audit.AuditLogRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 할당 Service를 내장 H2와 Fake 재고(FakeAllocationStockPort)로 확인한다. 테스트마다 롤백한다.
// 트랜잭션을 나누어야 하는 롤백·동시성 테스트는 AllocationServiceConcurrencyTest에 있다.
@SpringBootTest
@Import(AllocationTestConfig.class)
@Transactional
@DisableForeignKeys
class AllocationServiceTest {

    // 판정 기준일 = 출고 요청일. 요청일 검증은 Service(등록)에만 있어서 엔터티를 직접 만들면 고정 날짜를 써도 된다.
    private static final LocalDateTime REQUESTED_AT = LocalDateTime.of(2030, 1, 10, 9, 0);
    private static final LocalDate BASE = REQUESTED_AT.toLocalDate();

    @Autowired
    ProductRepository productRepository;
    private Product product;
    private Product otherProduct;

    @Autowired
    AllocationService allocationService;

    @Autowired
    AllocationRepository allocationRepository;

    @Autowired
    OutboundOrderRepository outboundOrderRepository;

    @Autowired
    OrganizationRepository organizationRepository;

    @Autowired
    CustomerRepository customerRepository;

    @Autowired
    FakeAllocationStockPort stock;

    @Autowired
    UserRepository userRepository;

    @Autowired
    AuditLogRepository auditLogRepository;

    private Organization org;
    private Organization otherOrg;
    private Customer customer;
    // 할당·해제는 감사 로그를 남기므로 조직에 속한 실제 사용자가 필요하다.
    private Long userId;

    private record Line(long productId, int quantity) { }

    @BeforeEach
    void setUp() {
        stock.reset();
        org = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "할당 테스트 조직"));
        product = productRepository.save(Product.builder()
                .organization(org).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build());
        otherProduct = productRepository.save(Product.builder()
                .organization(org).sku("SKU-OTHER").name("테스트 상품").storageType(StorageType.CHILLED).build());
        otherOrg = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "다른 조직"));
        customer = customerRepository.save(Customer.create(org, "C001", "테스트 출고처", null));
        userId = userRepository.save(User.builder()
                .loginId("alloc-tester-" + org.getId())
                .encodedPassword("test-hash")
                .name("할당 테스트")
                .organization(org)
                .build()).getId();
    }

    private OutboundOrder newOrder(Line... lines) {
        OutboundOrder order = OutboundOrder.create(org, customer, REQUESTED_AT);
        for (Line line : lines) {
            order.addLine(productRepository.getReferenceById(line.productId()), line.quantity());
        }
        return outboundOrderRepository.save(order);
    }

    // 위치 재고 id = LOT id, 유통기한 = 요청일 + daysFromBase
    private void lot(long id, long productId, int daysFromBase, int qty) {
        stock.addLot(id, id, productId, BASE.plusDays(daysFromBase), qty);
    }

    private AllocationRes.ResultDto allocate(OutboundOrder order) {
        return allocationService.allocate(org.getId(), userId, order.getId());
    }

    private void assertApiError(Runnable action, ErrorCode expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(expected);
    }

    private static List<Integer> quantities(AllocationRes.ResultDto res) {
        return res.allocations().stream().map(AllocationRes.AllocationDto::quantity).toList();
    }

    // ---------- 정상: FEFO 분할 ----------

    @Test
    void 두_LOT에_50개와_20개로_분할하고_전부_할당되면_ALLOCATED() {
        lot(2, product.getId(), 60, 20);   // 일부러 유통기한이 늦은 LOT를 먼저 등록
        lot(1, product.getId(), 30, 50);
        OutboundOrder order = newOrder(new Line(product.getId(), 70));

        AllocationRes.ResultDto res = allocate(order);

        assertThat(res.status()).isEqualTo(OutboundStatus.ALLOCATED);
        assertThat(res.allocations()).extracting(AllocationRes.AllocationDto::inventoryBalanceId)
                .containsExactly(1L, 2L);
        assertThat(quantities(res)).containsExactly(50, 20);
        assertThat(res.allocations()).allSatisfy(a -> {
            assertThat(a.id()).isNotNull();
            assertThat(a.status()).isEqualTo(AllocationStatus.ALLOCATED);
        });
    }

    @Test
    void 할당_후_가용_수량과_할당_수량의_합이_재고와_일치한다() {
        lot(1, product.getId(), 30, 50);
        lot(2, product.getId(), 60, 20);
        OutboundOrder order = newOrder(new Line(product.getId(), 60));

        allocate(order);

        assertThat(stock.balance(1).getAllocated()).isEqualTo(50);
        assertThat(stock.balance(1).getAvailable()).isZero();
        assertThat(stock.balance(2).getAllocated()).isEqualTo(10);
        assertThat(stock.balance(2).getAvailable()).isEqualTo(10);
        assertThat(stock.balance(1).getAvailable() + stock.balance(1).getAllocated()).isEqualTo(50);
        assertThat(stock.balance(2).getAvailable() + stock.balance(2).getAllocated()).isEqualTo(20);
    }

    @Test
    void 여러_상품_라인은_상품별로_자기_LOT에서_할당한다() {
        lot(1, product.getId(), 30, 10);
        lot(2, otherProduct.getId(), 30, 10);
        OutboundOrder order = newOrder(new Line(product.getId(), 5), new Line(otherProduct.getId(), 7));

        AllocationRes.ResultDto res = allocate(order);

        assertThat(res.status()).isEqualTo(OutboundStatus.ALLOCATED);
        assertThat(stock.balance(1).getAllocated()).isEqualTo(5);
        assertThat(stock.balance(2).getAllocated()).isEqualTo(7);
        assertThat(res.allocations()).extracting(AllocationRes.AllocationDto::outboundLineId).doesNotContainNull();
    }

    // ---------- 재고 부족: 부분 할당과 대기 ----------

    @Test
    void 가용_재고보다_큰_요청은_가용_수량까지만_할당하고_WAITING_STOCK() {
        lot(1, product.getId(), 30, 50);
        OutboundOrder order = newOrder(new Line(product.getId(), 70));

        AllocationRes.ResultDto res = allocate(order);

        assertThat(res.status()).isEqualTo(OutboundStatus.WAITING_STOCK);
        assertThat(quantities(res)).containsExactly(50);
        assertThat(stock.balance(1).getAllocated()).isEqualTo(50);
        assertThat(stock.balance(1).getAvailable()).isZero();
    }

    @Test
    void 가용_재고가_없으면_할당_없이_WAITING_STOCK() {
        OutboundOrder order = newOrder(new Line(product.getId(), 10));

        AllocationRes.ResultDto res = allocate(order);

        assertThat(res.status()).isEqualTo(OutboundStatus.WAITING_STOCK);
        assertThat(res.allocations()).isEmpty();
    }

    @Test
    void 두_출고_요청이_같은_재고를_나눠도_초과_할당하지_않는다() {
        lot(1, product.getId(), 30, 10);
        OutboundOrder first = newOrder(new Line(product.getId(), 7));
        OutboundOrder second = newOrder(new Line(product.getId(), 7));

        AllocationRes.ResultDto firstRes = allocate(first);
        AllocationRes.ResultDto secondRes = allocate(second);

        assertThat(firstRes.status()).isEqualTo(OutboundStatus.ALLOCATED);
        assertThat(secondRes.status()).isEqualTo(OutboundStatus.WAITING_STOCK);
        assertThat(quantities(secondRes)).containsExactly(3);
        assertThat(stock.balance(1).getAllocated()).isEqualTo(10);
        assertThat(stock.balance(1).getAvailable()).isZero();
    }

    // ---------- 경계: 만료·잔여 일수 ----------

    @Test
    void 만료_LOT는_할당하지_않고_수량도_건드리지_않는다() {
        lot(1, product.getId(), -1, 50);   // 출고 요청일 전날 만료
        lot(2, product.getId(), 30, 30);
        OutboundOrder order = newOrder(new Line(product.getId(), 40));

        AllocationRes.ResultDto res = allocate(order);

        assertThat(res.status()).isEqualTo(OutboundStatus.WAITING_STOCK);
        assertThat(quantities(res)).containsExactly(30);
        assertThat(stock.balance(1).getAllocated()).isZero();
        assertThat(stock.balance(1).getAvailable()).isEqualTo(50);
    }

    @Test
    void 정책값이_1일이면_유통기한이_출고_요청일_당일인_LOT는_할당하지_않는다() {
        stock.minShippableDays(product.getId(), 1);
        lot(1, product.getId(), 0, 50);
        OutboundOrder order = newOrder(new Line(product.getId(), 10));

        AllocationRes.ResultDto res = allocate(order);

        assertThat(res.status()).isEqualTo(OutboundStatus.WAITING_STOCK);
        assertThat(res.allocations()).isEmpty();
    }

    @Test
    void 정책값이_0이면_유통기한이_출고_요청일_당일인_LOT도_할당한다() {
        stock.minShippableDays(product.getId(), 0);
        lot(1, product.getId(), 0, 50);
        OutboundOrder order = newOrder(new Line(product.getId(), 10));

        AllocationRes.ResultDto res = allocate(order);

        assertThat(res.status()).isEqualTo(OutboundStatus.ALLOCATED);
        assertThat(quantities(res)).containsExactly(10);
    }

    @Test
    void 정책값이_0이어도_유통기한이_출고_요청일보다_이르면_할당하지_않는다() {
        stock.minShippableDays(product.getId(), 0);
        lot(1, product.getId(), -1, 50);
        OutboundOrder order = newOrder(new Line(product.getId(), 10));

        AllocationRes.ResultDto res = allocate(order);

        assertThat(res.status()).isEqualTo(OutboundStatus.WAITING_STOCK);
        assertThat(res.allocations()).isEmpty();
    }

    @Test
    void 잔여_일수_기준에_못_미치는_이른_LOT는_건너뛰고_다음_LOT에_할당한다() {
        stock.minShippableDays(product.getId(), 3);
        lot(1, product.getId(), 2, 10);    // 하루 모자람
        lot(2, product.getId(), 3, 10);    // 기준과 같음
        OutboundOrder order = newOrder(new Line(product.getId(), 10));

        AllocationRes.ResultDto res = allocate(order);

        assertThat(res.status()).isEqualTo(OutboundStatus.ALLOCATED);
        assertThat(res.allocations()).extracting(AllocationRes.AllocationDto::inventoryBalanceId)
                .containsExactly(2L);
        assertThat(stock.balance(1).getAllocated()).isZero();
        assertThat(stock.balance(1).getAvailable()).isEqualTo(10);
    }

    // ---------- 멱등성 ----------

    @Test
    void 같은_요청의_allocate를_다시_호출해도_수량이_두_번_잡히지_않는다() {
        lot(1, product.getId(), 30, 50);
        OutboundOrder order = newOrder(new Line(product.getId(), 20));

        AllocationRes.ResultDto first = allocate(order);
        AllocationRes.ResultDto second = allocate(order);

        assertThat(second.allocations()).extracting(AllocationRes.AllocationDto::id)
                .containsExactlyElementsOf(first.allocations().stream().map(AllocationRes.AllocationDto::id).toList());
        assertThat(allocationRepository.findByOutboundOrderIdAndOutboundOrderOrganizationId(order.getId(), org.getId()))
                .hasSize(1);
        assertThat(stock.balance(1).getAllocated()).isEqualTo(20);
        assertThat(stock.balance(1).getAvailable()).isEqualTo(30);
    }

    @Test
    void 부분_할당_뒤에는_재고가_생겨도_부족분을_추가로_할당하지_않는다() {
        lot(1, product.getId(), 30, 50);
        OutboundOrder order = newOrder(new Line(product.getId(), 70));
        allocate(order);
        lot(2, product.getId(), 60, 20);   // 나중에 입고된 재고

        AllocationRes.ResultDto again = allocate(order);

        assertThat(again.status()).isEqualTo(OutboundStatus.WAITING_STOCK);
        assertThat(quantities(again)).containsExactly(50);
        assertThat(stock.balance(2).getAllocated()).isZero();
        assertThat(stock.balance(2).getAvailable()).isEqualTo(20);
    }

    // ---------- 할당 해제와 재할당 ----------

    @Test
    void 할당을_해제하면_수량이_가용으로_돌아가고_요청은_REQUESTED가_된다() {
        lot(1, product.getId(), 30, 50);
        OutboundOrder order = newOrder(new Line(product.getId(), 20));
        allocate(order);

        AllocationRes.ResultDto res = allocationService.release(org.getId(), userId, order.getId());

        assertThat(res.status()).isEqualTo(OutboundStatus.REQUESTED);
        assertThat(res.allocations()).allSatisfy(a -> assertThat(a.status()).isEqualTo(AllocationStatus.RELEASED));
        assertThat(stock.balance(1).getAllocated()).isZero();
        assertThat(stock.balance(1).getAvailable()).isEqualTo(50);
    }

    @Test
    void 부분_할당을_해제한_뒤_다시_할당하면_부족분까지_채운다() {
        lot(1, product.getId(), 30, 50);
        OutboundOrder order = newOrder(new Line(product.getId(), 70));
        allocate(order);           // 50개만 할당, WAITING_STOCK
        lot(2, product.getId(), 60, 20);   // 나중에 입고된 재고
        allocationService.release(org.getId(), userId, order.getId());

        AllocationRes.ResultDto res = allocate(order);

        assertThat(res.status()).isEqualTo(OutboundStatus.ALLOCATED);
        assertThat(quantities(res)).containsExactly(50, 20);
        assertThat(stock.balance(1).getAllocated()).isEqualTo(50);
        assertThat(stock.balance(2).getAllocated()).isEqualTo(20);
    }

    @Test
    void 해제한_할당은_조회하면_RELEASED로_남는다() {
        lot(1, product.getId(), 30, 50);
        OutboundOrder order = newOrder(new Line(product.getId(), 20));
        allocate(order);
        allocationService.release(org.getId(), userId, order.getId());

        List<AllocationRes.AllocationDto> list = allocationService.getAllocations(org.getId(), order.getId());

        assertThat(list).hasSize(1);
        assertThat(list.get(0).status()).isEqualTo(AllocationStatus.RELEASED);
    }

    @Test
    void 해제할_할당이_없으면_INVALID_STATE() {
        OutboundOrder order = newOrder(new Line(product.getId(), 20));

        assertApiError(() -> allocationService.release(org.getId(), userId, order.getId()), ErrorCode.INVALID_STATE);
    }

    @Test
    void 이미_해제한_요청을_다시_해제하면_INVALID_STATE이고_수량이_두_번_돌아오지_않는다() {
        lot(1, product.getId(), 30, 50);
        OutboundOrder order = newOrder(new Line(product.getId(), 20));
        allocate(order);
        allocationService.release(org.getId(), userId, order.getId());

        assertApiError(() -> allocationService.release(org.getId(), userId, order.getId()), ErrorCode.INVALID_STATE);
        assertThat(stock.balance(1).getAvailable()).isEqualTo(50);
    }

    // ---------- 상태·조직 검증 ----------

    @Test
    void 취소된_요청은_할당할_수_없다() {
        lot(1, product.getId(), 30, 50);
        OutboundOrder order = newOrder(new Line(product.getId(), 20));
        order.cancel();

        assertApiError(() -> allocate(order), ErrorCode.INVALID_STATE);
        assertThat(stock.balance(1).getAllocated()).isZero();
    }

    @Test
    void 없는_출고_요청이면_NOT_FOUND() {
        assertApiError(() -> allocationService.allocate(org.getId(), userId, Long.MAX_VALUE), ErrorCode.NOT_FOUND);
        assertApiError(() -> allocationService.release(org.getId(), userId, Long.MAX_VALUE), ErrorCode.NOT_FOUND);
        assertApiError(() -> allocationService.getAllocations(org.getId(), Long.MAX_VALUE), ErrorCode.NOT_FOUND);
    }

    @Test
    void 다른_조직의_출고_요청은_할당_해제_조회_모두_NOT_FOUND() {
        lot(1, product.getId(), 30, 50);
        OutboundOrder order = newOrder(new Line(product.getId(), 20));

        assertApiError(() -> allocationService.allocate(otherOrg.getId(), userId, order.getId()), ErrorCode.NOT_FOUND);
        assertApiError(() -> allocationService.release(otherOrg.getId(), userId, order.getId()), ErrorCode.NOT_FOUND);
        assertApiError(() -> allocationService.getAllocations(otherOrg.getId(), order.getId()), ErrorCode.NOT_FOUND);
        assertThat(stock.balance(1).getAllocated()).isZero();
    }

    // ---------- 조회 ----------

    @Test
    void 할당이_없는_요청의_조회는_빈_목록() {
        OutboundOrder order = newOrder(new Line(product.getId(), 20));

        assertThat(allocationService.getAllocations(org.getId(), order.getId())).isEmpty();
    }

    @Test
    void 할당_결과_조회는_LOT별_할당을_돌려준다() {
        lot(1, product.getId(), 30, 50);
        lot(2, product.getId(), 60, 20);
        OutboundOrder order = newOrder(new Line(product.getId(), 70));
        allocate(order);

        List<AllocationRes.AllocationDto> list = allocationService.getAllocations(org.getId(), order.getId());

        assertThat(list).extracting(AllocationRes.AllocationDto::quantity).containsExactlyInAnyOrder(50, 20);
        assertThat(list).extracting(AllocationRes.AllocationDto::inventoryLotId).containsExactlyInAnyOrder(1L, 2L);
    }

    // ---------- 할당 근거 표시 ----------

    @Test
    void 할당_응답에는_유통기한_순번_잔여_일수가_채워진다() {
        lot(2, product.getId(), 60, 20);   // 일부러 유통기한이 늦은 LOT를 먼저 등록
        lot(1, product.getId(), 30, 50);
        OutboundOrder order = newOrder(new Line(product.getId(), 70));

        AllocationRes.ResultDto res = allocate(order);

        assertThat(res.allocations()).extracting(AllocationRes.AllocationDto::inventoryLotId).containsExactly(1L, 2L);
        assertThat(res.allocations()).extracting(AllocationRes.AllocationDto::fefoRank).containsExactly(1, 2);
        assertThat(res.allocations()).extracting(AllocationRes.AllocationDto::remainingDays).containsExactly(30L, 60L);
        assertThat(res.allocations()).extracting(AllocationRes.AllocationDto::expirationDate)
                .containsExactly(BASE.plusDays(30), BASE.plusDays(60));
    }

    @Test
    void 기준_미달_LOT를_건너뛰어도_순번은_할당된_LOT끼리_1부터_매긴다() {
        lot(1, product.getId(), 0, 50);    // 정책값 1일에 못 미쳐 제외
        lot(2, product.getId(), 5, 10);
        lot(3, product.getId(), 9, 10);
        OutboundOrder order = newOrder(new Line(product.getId(), 20));

        AllocationRes.ResultDto res = allocate(order);

        assertThat(res.allocations()).extracting(AllocationRes.AllocationDto::inventoryLotId).containsExactly(2L, 3L);
        assertThat(res.allocations()).extracting(AllocationRes.AllocationDto::fefoRank).containsExactly(1, 2);
        assertThat(res.allocations()).extracting(AllocationRes.AllocationDto::remainingDays).containsExactly(5L, 9L);
    }

    @Test
    void 순번은_출고_라인별로_따로_매긴다() {
        lot(1, product.getId(), 30, 10);
        lot(2, otherProduct.getId(), 40, 10);
        OutboundOrder order = newOrder(new Line(product.getId(), 10), new Line(otherProduct.getId(), 10));

        AllocationRes.ResultDto res = allocate(order);

        assertThat(res.allocations()).extracting(AllocationRes.AllocationDto::fefoRank).containsExactly(1, 1);
    }

    @Test
    void 조회와_해제_응답에도_근거가_채워진다() {
        lot(1, product.getId(), 30, 50);
        lot(2, product.getId(), 60, 20);
        OutboundOrder order = newOrder(new Line(product.getId(), 70));
        allocate(order);

        List<AllocationRes.AllocationDto> list = allocationService.getAllocations(org.getId(), order.getId());
        AllocationRes.ResultDto released = allocationService.release(org.getId(), userId, order.getId());

        assertThat(list).extracting(AllocationRes.AllocationDto::fefoRank).containsExactlyInAnyOrder(1, 2);
        assertThat(list).extracting(AllocationRes.AllocationDto::remainingDays).containsExactlyInAnyOrder(30L, 60L);
        assertThat(released.allocations()).extracting(AllocationRes.AllocationDto::fefoRank)
                .containsExactlyInAnyOrder(1, 2);
        assertThat(released.allocations()).extracting(AllocationRes.AllocationDto::status)
                .containsOnly(AllocationStatus.RELEASED);
    }

    @Test
    void 멱등_재호출의_응답에도_근거가_채워진다() {
        lot(1, product.getId(), 30, 50);
        OutboundOrder order = newOrder(new Line(product.getId(), 20));
        allocate(order);

        AllocationRes.ResultDto again = allocate(order);

        assertThat(again.allocations()).extracting(AllocationRes.AllocationDto::fefoRank).containsExactly(1);
        assertThat(again.allocations()).extracting(AllocationRes.AllocationDto::remainingDays).containsExactly(30L);
    }

    // ---------- 할당 미리 보기 ----------

    @Test
    void 미리_보기는_어느_LOT에서_몇_개가_잡힐지_근거와_함께_보여_준다() {
        lot(2, product.getId(), 60, 20);
        lot(1, product.getId(), 30, 50);
        OutboundOrder order = newOrder(new Line(product.getId(), 70));

        AllocationRes.PreviewDto preview = allocationService.preview(org.getId(), order.getId());

        assertThat(preview.fullyAllocatable()).isTrue();
        assertThat(preview.calculatedAt()).isNotNull();
        assertThat(preview.lines()).hasSize(1);
        AllocationRes.PreviewLineDto line = preview.lines().getFirst();
        assertThat(line.requestedQuantity()).isEqualTo(70);
        assertThat(line.allocatableQuantity()).isEqualTo(70);
        assertThat(line.shortage()).isZero();
        assertThat(line.picks()).extracting(AllocationRes.PreviewPickDto::inventoryLotId).containsExactly(1L, 2L);
        assertThat(line.picks()).extracting(AllocationRes.PreviewPickDto::quantity).containsExactly(50, 20);
        assertThat(line.picks()).extracting(AllocationRes.PreviewPickDto::fefoRank).containsExactly(1, 2);
        assertThat(line.picks()).extracting(AllocationRes.PreviewPickDto::remainingDays).containsExactly(30L, 60L);
    }

    @Test
    void 미리_보기는_재고도_할당도_출고_요청_상태도_바꾸지_않는다() {
        lot(1, product.getId(), 30, 50);
        OutboundOrder order = newOrder(new Line(product.getId(), 20));
        OutboundStatus before = order.getStatus();

        allocationService.preview(org.getId(), order.getId());

        assertThat(stock.balance(1).getAvailable()).isEqualTo(50);
        assertThat(stock.balance(1).getAllocated()).isZero();
        assertThat(allocationRepository.findByOutboundOrderIdAndOutboundOrderOrganizationId(order.getId(), org.getId()))
                .isEmpty();
        assertThat(outboundOrderRepository.findById(order.getId()).orElseThrow().getStatus()).isEqualTo(before);
    }

    @Test
    void 재고가_모자라면_할당_가능_수량까지만_보여_주고_부족분을_알려_준다() {
        lot(1, product.getId(), 30, 50);
        OutboundOrder order = newOrder(new Line(product.getId(), 70));

        AllocationRes.PreviewDto preview = allocationService.preview(org.getId(), order.getId());

        assertThat(preview.fullyAllocatable()).isFalse();
        AllocationRes.PreviewLineDto line = preview.lines().getFirst();
        assertThat(line.allocatableQuantity()).isEqualTo(50);
        assertThat(line.shortage()).isEqualTo(20);
        assertThat(line.picks().stream().mapToInt(AllocationRes.PreviewPickDto::quantity).sum())
                .isEqualTo(line.allocatableQuantity());
    }

    @Test
    void 미리_보기와_실제_할당은_같은_LOT와_수량을_고른다() {
        lot(1, product.getId(), 0, 50);    // 기준 미달로 제외
        lot(2, product.getId(), 5, 30);
        lot(3, product.getId(), 9, 30);
        OutboundOrder order = newOrder(new Line(product.getId(), 40));

        AllocationRes.PreviewDto preview = allocationService.preview(org.getId(), order.getId());
        AllocationRes.ResultDto res = allocate(order);

        List<AllocationRes.PreviewPickDto> picks = preview.lines().getFirst().picks();
        assertThat(picks).extracting(AllocationRes.PreviewPickDto::inventoryBalanceId)
                .containsExactlyElementsOf(res.allocations().stream().map(AllocationRes.AllocationDto::inventoryBalanceId).toList());
        assertThat(picks).extracting(AllocationRes.PreviewPickDto::quantity)
                .containsExactlyElementsOf(quantities(res));
    }

    @Test
    void 여러_라인은_라인별로_미리_본다() {
        lot(1, product.getId(), 30, 10);
        lot(2, otherProduct.getId(), 40, 5);
        OutboundOrder order = newOrder(new Line(product.getId(), 10), new Line(otherProduct.getId(), 8));

        AllocationRes.PreviewDto preview = allocationService.preview(org.getId(), order.getId());

        assertThat(preview.fullyAllocatable()).isFalse();
        assertThat(preview.lines()).extracting(AllocationRes.PreviewLineDto::shortage).containsExactly(0, 3);
    }

    @Test
    void 이미_할당된_요청은_미리_볼_수_없다() {
        lot(1, product.getId(), 30, 50);
        OutboundOrder order = newOrder(new Line(product.getId(), 20));
        allocate(order);

        assertApiError(() -> allocationService.preview(org.getId(), order.getId()), ErrorCode.INVALID_STATE);
    }

    @Test
    void 취소된_요청은_미리_볼_수_없다() {
        lot(1, product.getId(), 30, 50);
        OutboundOrder order = newOrder(new Line(product.getId(), 20));
        order.cancel();

        assertApiError(() -> allocationService.preview(org.getId(), order.getId()), ErrorCode.INVALID_STATE);
    }

    @Test
    void 없거나_다른_조직의_출고_요청은_미리_볼_수_없다() {
        lot(1, product.getId(), 30, 50);
        OutboundOrder order = newOrder(new Line(product.getId(), 20));

        assertApiError(() -> allocationService.preview(org.getId(), Long.MAX_VALUE), ErrorCode.NOT_FOUND);
        assertApiError(() -> allocationService.preview(otherOrg.getId(), order.getId()), ErrorCode.NOT_FOUND);
    }

    // ---------- 감사 로그 ----------

    private List<String> auditActions() {
        return auditLogRepository.searchByOrganization(org.getId(), Pageable.unpaged()).stream()
                .map(AuditLog::getAction).toList();
    }

    @Test
    void 할당과_해제는_감사_로그를_한_건씩_남기고_재호출은_남기지_않는다() {
        lot(1, product.getId(), 30, 50);
        OutboundOrder order = newOrder(new Line(product.getId(), 10));

        allocate(order);
        allocate(order);
        assertThat(auditActions()).containsExactly("OUTBOUND_ALLOCATED");

        allocationService.release(org.getId(), userId, order.getId());
        assertThat(auditActions()).containsExactlyInAnyOrder("OUTBOUND_ALLOCATED", "OUTBOUND_ALLOCATION_RELEASED");
    }

    @Test
    void 요청일이_지난_주문에는_오늘_이미_만료된_LOT를_할당하지_않는다() {
        LocalDate today = LocalDate.now(java.time.ZoneId.of("Asia/Seoul"));
        stock.addLot(1, 1, product.getId(), today.minusDays(3), 10);   // 요청일엔 유효, 오늘은 만료
        stock.addLot(2, 2, product.getId(), today.plusDays(30), 10);
        OutboundOrder order = OutboundOrder.create(org, customer, today.minusDays(10).atTime(9, 0));
        order.addLine(product, 5);
        outboundOrderRepository.save(order);

        AllocationRes.ResultDto res = allocate(order);

        assertThat(res.allocations()).extracting(AllocationRes.AllocationDto::inventoryLotId).containsExactly(2L);
    }
}
