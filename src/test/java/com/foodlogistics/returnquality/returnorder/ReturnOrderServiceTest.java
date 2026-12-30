package com.foodlogistics.returnquality.returnorder;

import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalanceRepository;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLotRepository;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransactionRepository;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransactionType;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocalRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.common.audit.AuditLog;
import com.foodlogistics.common.audit.AuditLogRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.warehouse.WarehouseRepository;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import com.foodlogistics.returnquality.disposal.DisposalRecordRepository;
import com.foodlogistics.returnquality.disposal.ReturnDisposalReq;
import com.foodlogistics.returnquality.qualityHold.QualityHoldRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

@SpringBootTest(properties = {
        "JWT_SECRET=0123456789012345678901234567890123456789012345678901234567890123"
})
@Transactional
class ReturnOrderServiceTest {

    @Autowired
    private ReturnOrderService returnOrderService;

    @Autowired
    private ReturnOrderRepository returnOrderRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private OutboundOrderRepository outboundOrderRepository;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private jakarta.persistence.EntityManager entityManager;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private InventoryLotRepository inventoryLotRepository;

    @Autowired
    private WarehouseRepository warehouseRepository;

    @Autowired
    private StorageLocalRepository storageLocalRepository;

    @Autowired
    private InventoryBalanceRepository inventoryBalanceRepository;

    @Autowired
    private InventoryTransactionRepository inventoryTransactionRepository;

    @Autowired
    private DisposalRecordRepository disposalRecordRepository;

    @Autowired
    private QualityHoldRepository qualityHoldRepository;

    @Autowired
    private ReturnProcessingRequestRepository returnProcessingRequestRepository;

    @Autowired
    private org.springframework.transaction.support.TransactionTemplate tx;

    private Long productId;
    private Long otherProductId;

    private Organization organization;
    private Organization otherOrganization;
    private User inspector;
    private User otherInspector;

    @BeforeEach
    void setUp() {
        organization = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "반품 테스트 조직")
        );
        otherOrganization = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "다른 테스트 조직")
        );

        productId = productRepository.save(Product.builder()
                .organization(organization)
                .sku("SKU-TEST")
                .name("테스트 상품")
                .storageType(StorageType.CHILLED)
                .build()).getId();

        otherProductId = productRepository.save(Product.builder()
                .organization(otherOrganization)
                .sku("SKU-TEST")
                .name("테스트 상품")
                .storageType(StorageType.CHILLED)
                .build()).getId();

        inspector = userRepository.save(
                new User(null, "return-inspector", "encoded-password",
                        "검수 담당자", organization, UserStatus.ACTIVE)
        );

        otherInspector = userRepository.save(
                new User(null, "other-return-inspector", "encoded-password",
                        "다른 조직 검수자", otherOrganization, UserStatus.ACTIVE)
        );

        ReturnSubscriptionFixture.create(
                entityManager, organization.getId(), inspector.getId()
        );

        ReturnSubscriptionFixture.create(
                entityManager, otherOrganization.getId(), otherInspector.getId()
        );
    }

    @Test
    void 검수_성공시_감사로그를_기록한다() {
        OutboundOrder outbound = createShippedOutbound(productId, 5);
        ReturnOrder returnOrder = registerReturn(
                organization.getId(),
                request(outbound, "감사 로그 테스트", line(productId, 1))
        );

        returnOrderService.inspection(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnInspectionReq(InspectionResult.RESTOCKABLE, "재판매 가능")
        );

        entityManager.flush();

        var logs = auditLogRepository.searchByOrganization(
                organization.getId(),
                org.springframework.data.domain.PageRequest.of(0, 20)
        );

        assertThat(logs.getTotalElements()).isEqualTo(2);
        assertThat(logs.getContent())
                .filteredOn(log -> log.getAction().equals("RETURN_INSPECTION_RECORDED"))
                .singleElement()
                .satisfies(log -> {
                    assertThat(log.getUser().getId()).isEqualTo(inspector.getId());
                    assertThat(log.getTargetType()).isEqualTo("ReturnOrder");
                    assertThat(log.getTargetId()).isEqualTo(returnOrder.getId());
                    assertThat(log.getChangeSummary()).contains("RESTOCKABLE");
                });
    }

    @Test
    void 중복_검수_실패는_감사로그를_추가하지_않는다() {
        OutboundOrder outbound = createShippedOutbound(productId, 5);
        ReturnOrder returnOrder = registerReturn(
                organization.getId(),
                request(outbound, "중복 검수 로그 테스트", line(productId, 1))
        );

        returnOrderService.inspection(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnInspectionReq(InspectionResult.RESTOCKABLE, null)
        );

        assertApiError(
                () -> returnOrderService.inspection(
                        organization.getId(),
                        inspector.getId(),
                        returnOrder.getId(),
                        new ReturnInspectionReq(InspectionResult.DISPOSE, null)
                ),
                ErrorCode.INVALID_STATE
        );

        entityManager.flush();

        var logs = auditLogRepository.searchByOrganization(
                organization.getId(),
                org.springframework.data.domain.PageRequest.of(0, 20)
        );

        assertThat(logs.getTotalElements()).isEqualTo(2);
        assertThat(logs.getContent())
                .extracting(AuditLog::getAction)
                .containsExactlyInAnyOrder(
                        "RETURN_REGISTERED",
                        "RETURN_INSPECTION_RECORDED"
                );
    }

    @Test
    void SHIPPED_출고의_상품을_반품_접수한다() {
        OutboundOrder outbound = createShippedOutbound(productId, 5);

        ReturnOrder result = registerReturn(
                organization.getId(),
                request(outbound, "포장 파손", line(productId, 2))
        );

        assertThat(result.getId()).isNotNull();
        assertThat(result.getOutboundOrder().getId()).isEqualTo(outbound.getId());
        assertThat(result.getStatus()).isEqualTo(ReturnOrderStatus.REQUESTED);
        assertThat(result.getReason()).isEqualTo("포장 파손");
        assertThat(result.getLines())
                .extracting(ReturnLine::getProductId, ReturnLine::getQuantity)
                .containsExactly(tuple(productId, 2));
    }

    @Test
    void SHIPPED가_아닌_출고는_반품_접수할_수_없다() {
        OutboundOrder outbound = createOutbound(
                OutboundStatus.REQUESTED, productId, 5
        );

        assertApiError(
                () -> registerReturn(
                        organization.getId(),
                        request(outbound, "단순 확인", line(productId, 1))
                ),
                ErrorCode.INVALID_STATE
        );
    }

    @Test
    void 접수_실패시_감사로그를_기록하지_않는다() {
        OutboundOrder outbound = createOutbound(
                OutboundStatus.REQUESTED, productId, 5
        );

        assertApiError(
                () -> registerReturn(
                        organization.getId(),
                        request(outbound, "접수 실패 테스트", line(productId, 1))
                ),
                ErrorCode.INVALID_STATE
        );

        entityManager.flush();

        var logs = auditLogRepository.searchByOrganization(
                organization.getId(),
                org.springframework.data.domain.PageRequest.of(0, 20)
        );

        assertThat(logs.getTotalElements()).isZero();
    }

    @Test
    void 다른_조직의_출고는_반품_접수할_수_없다() {
        OutboundOrder outbound = createShippedOutbound(productId, 5);

        assertApiError(
                () -> registerReturn(
                        otherOrganization.getId(),
                        request(outbound, "다른 조직 접근", line(productId, 1))
                ),
                ErrorCode.NOT_FOUND
        );
    }

    @Test
    void 원출고에_없는_상품은_반품할_수_없다() {
        OutboundOrder outbound = createShippedOutbound(productId, 5);

        assertApiError(
                () -> registerReturn(
                        organization.getId(),
                        request(outbound, "다른 상품", line(999L, 1))
                ),
                ErrorCode.VALIDATION_FAILED
        );
    }

    @Test
    void 원출고_수량을_초과해_반품할_수_없다() {
        OutboundOrder outbound = createShippedOutbound(productId, 5);

        assertApiError(
                () -> registerReturn(
                        organization.getId(),
                        request(outbound, "수량 초과", line(productId, 6))
                ),
                ErrorCode.VALIDATION_FAILED
        );
    }

    @Test
    void 같은_요청의_중복_상품_라인도_합산해_수량을_검사한다() {
        OutboundOrder outbound = createShippedOutbound(productId, 5);

        assertApiError(
                () -> registerReturn(
                        organization.getId(),
                        request(outbound, "중복 라인", line(productId, 3), line(productId, 3))
                ),
                ErrorCode.VALIDATION_FAILED
        );
    }

    @Test
    void 이전에_반품된_수량을_포함해_남은_수량을_검사한다() {
        OutboundOrder outbound = createShippedOutbound(productId, 5);

        registerReturn(
                organization.getId(),
                request(outbound, "첫 반품", line(productId, 3))
        );

        assertApiError(
                () -> registerReturn(
                        organization.getId(),
                        request(outbound, "두 번째 반품", line(productId, 3))
                ),
                ErrorCode.VALIDATION_FAILED
        );
    }

    @Test
    void REJECT_판정된_반품은_추가_반품_가능_수량에서_제외한다() {
        OutboundOrder outbound = createShippedOutbound(productId, 5);
        ReturnOrder firstReturn = registerReturn(
                organization.getId(),
                request(outbound, "반품 거부 테스트", line(productId, 2))
        );

        ReturnInspection inspection = returnOrderService.inspection(
                organization.getId(),
                inspector.getId(),
                firstReturn.getId(),
                new ReturnInspectionReq(InspectionResult.REJECT, "반품 대상 아님")
        );

        assertThat(inspection.getReturnOrder().getStatus())
                .isEqualTo(ReturnOrderStatus.REJECTED);

        ReturnOrder secondReturn = registerReturn(
                organization.getId(),
                request(outbound, "재접수", line(productId, 5))
        );

        assertThat(secondReturn.getStatus()).isEqualTo(ReturnOrderStatus.REQUESTED);
    }

    @Test
    void 검수_판정이_저장되고_반품은_INSPECTING으로_전이한다() {
        OutboundOrder outbound = createShippedOutbound(productId, 5);
        ReturnOrder returnOrder = registerReturn(
                organization.getId(),
                request(outbound, "검수 테스트", line(productId, 2))
        );

        returnOrderService.inspection(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnInspectionReq(
                        InspectionResult.RESTOCKABLE,
                        "재판매 가능"
                )
        );

        entityManager.flush();
        entityManager.clear();

        ReturnOrderRes reloaded = returnOrderService.detail(
                organization.getId(),
                returnOrder.getId()
        );

        assertThat(reloaded.inspection()).isNotNull();
        assertThat(reloaded.inspection().result())
                .isEqualTo(InspectionResult.RESTOCKABLE);
        assertThat(reloaded.status())
                .isEqualTo(ReturnOrderStatus.INSPECTING);
    }

    @Test
    void 이미_검수한_반품은_다시_검수할_수_없다() {
        OutboundOrder outbound = createShippedOutbound(productId, 5);
        ReturnOrder returnOrder = registerReturn(
                organization.getId(),
                request(outbound, "중복 검수 테스트", line(productId, 1))
        );

        returnOrderService.inspection(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnInspectionReq(InspectionResult.QUARANTINE, "격리")
        );

        assertApiError(
                () -> returnOrderService.inspection(
                        organization.getId(),
                        inspector.getId(),
                        returnOrder.getId(),
                        new ReturnInspectionReq(InspectionResult.DISPOSE, "폐기")
                ),
                ErrorCode.INVALID_STATE
        );
    }

    @Test
    void 재판매_격리_폐기_거부_판정값을_저장한다() {
        for (InspectionResult result : InspectionResult.values()) {
            OutboundOrder outbound = createShippedOutbound(productId, 5);
            ReturnOrder returnOrder = registerReturn(
                    organization.getId(),
                    request(outbound, "판정값 확인", line(productId, 1))
            );

            ReturnInspection inspection = returnOrderService.inspection(
                    organization.getId(),
                    inspector.getId(),
                    returnOrder.getId(),
                    new ReturnInspectionReq(result, null)
            );

            assertThat(inspection.getResult()).isEqualTo(result);
            assertThat(inspection.getReturnOrder().getStatus())
                    .isEqualTo(result == InspectionResult.REJECT
                            ? ReturnOrderStatus.REJECTED
                            : ReturnOrderStatus.INSPECTING);
        }
    }

    @Test
    void 다른_조직의_검수자나_반품은_조회할_수_없다() {
        OutboundOrder outbound = createShippedOutbound(productId, 5);
        ReturnOrder returnOrder = registerReturn(
                organization.getId(),
                request(outbound, "조직 범위 확인", line(productId, 1))
        );

        assertApiError(
                () -> returnOrderService.inspection(
                        otherOrganization.getId(),
                        inspector.getId(),
                        returnOrder.getId(),
                        new ReturnInspectionReq(InspectionResult.RESTOCKABLE, null)
                ),
                ErrorCode.NOT_FOUND
        );

        assertApiError(
                () -> returnOrderService.detail(
                        otherOrganization.getId(), returnOrder.getId()
                ),
                ErrorCode.NOT_FOUND
        );
    }

    @Test
    void 목록은_같은_조직의_반품만_반환한다() {
        OutboundOrder ownOutbound = createShippedOutbound(productId, 5);
        OutboundOrder otherOutbound = createShippedOutbound(
                otherOrganization, otherProductId, 5
        );

        registerReturn(
                organization.getId(),
                request(ownOutbound, "내 반품", line(productId, 1))
        );
        registerReturn(
                otherOrganization.getId(),
                request(otherOutbound, "다른 조직 반품", line(otherProductId, 1))
        );

        PageResponse<ReturnOrderRes> result = returnOrderService.search(
                organization.getId(),
                null,
                null,
                org.springframework.data.domain.PageRequest.of(0, 20)
        );

        assertThat(result.content()).hasSize(1);
        assertThat(result.content().get(0).reason()).isEqualTo("내 반품");
    }

    @Test
    void 상세에서_검수_결과를_조회한다() {
        OutboundOrder outbound = createShippedOutbound(productId, 5);
        ReturnOrder returnOrder = registerReturn(
                organization.getId(),
                request(outbound, "상세 조회", line(productId, 1))
        );

        returnOrderService.inspection(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnInspectionReq(InspectionResult.QUARANTINE, "품질 확인 필요")
        );

        ReturnOrderRes result = returnOrderService.detail(
                organization.getId(), returnOrder.getId()
        );

        assertThat(result.id()).isEqualTo(returnOrder.getId());
        assertThat(result.inspection().result()).isEqualTo(InspectionResult.QUARANTINE);
        assertThat(result.inspection().note()).isEqualTo("품질 확인 필요");
    }

    @Test
    void 재입고는_나눠_처리하고_전량_완료될_때_상태를_변경한다() {
        OutboundOrder outbound = createShippedOutbound(productId, 3);
        ReturnOrder returnOrder = registerReturn(
                organization.getId(),
                request(outbound, "분할 재입고", line(productId, 3))
        );

        returnOrderService.inspection(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnInspectionReq(InspectionResult.RESTOCKABLE, "재판매 가능")
        );

        ReturnInventoryFixture fixture = createReturnInventoryFixture(
                returnOrder.getOutboundOrder().getId(),
                productId
        );

        ReturnOrderRes partial = restock(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnRestockReq(fixture.lot().getId(), fixture.location().getId(), 2)
        );

        assertThat(partial.status()).isEqualTo(ReturnOrderStatus.INSPECTING);

        ReturnOrderRes completed = restock(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnRestockReq(fixture.lot().getId(), fixture.location().getId(), 1)
        );

        assertThat(completed.status()).isEqualTo(ReturnOrderStatus.RESTOCKED);
        assertThat(inventoryBalanceRepository
                .findByInventoryLotIdAndStorageLocationId(
                        fixture.lot().getId(), fixture.location().getId())
                .orElseThrow()
                .getAvailableQuantity()).isEqualTo(3);
    }

    @Test
    void 격리는_나눠_처리하고_전량_완료될_때_상태를_변경한다() {
        OutboundOrder outbound = createShippedOutbound(productId, 3);
        ReturnOrder returnOrder = registerReturn(
                organization.getId(),
                request(outbound, "분할 격리", line(productId, 3))
        );

        returnOrderService.inspection(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnInspectionReq(InspectionResult.QUARANTINE, "품질 확인 필요")
        );

        ReturnInventoryFixture fixture = createReturnInventoryFixture(
                returnOrder.getOutboundOrder().getId(),
                productId
        );

        ReturnOrderRes partial = quarantine(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnQuarantineReq(
                        fixture.lot().getId(), fixture.location().getId(), 2, "품질 확인 필요")
        );

        assertThat(partial.status()).isEqualTo(ReturnOrderStatus.INSPECTING);

        ReturnOrderRes completed = quarantine(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnQuarantineReq(
                        fixture.lot().getId(), fixture.location().getId(), 1, "품질 확인 필요")
        );

        assertThat(completed.status()).isEqualTo(ReturnOrderStatus.QUARANTINED);
        assertThat(qualityHoldRepository.sumReturnQuarantinedQuantity(returnOrder.getId()))
                .isEqualTo(3);
        assertThat(inventoryBalanceRepository
                .findByInventoryLotIdAndStorageLocationId(
                        fixture.lot().getId(), fixture.location().getId())
                .orElseThrow()
                .getQuarantinedQuantity()).isEqualTo(3);
    }

    @Test
    void 폐기는_나눠_처리하고_전량_완료될_때_상태를_변경한다() {
        OutboundOrder outbound = createShippedOutbound(productId, 3);
        ReturnOrder returnOrder = registerReturn(
                organization.getId(),
                request(outbound, "분할 폐기", line(productId, 3))
        );

        returnOrderService.inspection(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnInspectionReq(InspectionResult.DISPOSE, "폐기 대상")
        );

        ReturnOrderRes partial = dispose(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnDisposalReq(2, "폐기 대상")
        );

        assertThat(partial.status()).isEqualTo(ReturnOrderStatus.INSPECTING);

        ReturnOrderRes completed = dispose(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnDisposalReq(1, "폐기 대상")
        );

        assertThat(completed.status()).isEqualTo(ReturnOrderStatus.DISPOSED);
        assertThat(disposalRecordRepository.sumQuantityByReturnOrderId(returnOrder.getId()))
                .isEqualTo(3);
    }

    @Test
    void 같은_재입고_요청키는_중복_처리하지_않는다() {
        OutboundOrder outbound = createShippedOutbound(productId, 3);
        ReturnOrder returnOrder = registerReturn(
                organization.getId(),
                request(outbound, "재입고 중복 요청 테스트", line(productId, 1))
        );

        returnOrderService.inspection(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnInspectionReq(InspectionResult.RESTOCKABLE, "재판매 가능")
        );

        ReturnInventoryFixture fixture = createReturnInventoryFixture(
                returnOrder.getOutboundOrder().getId(),
                productId
        );
        String requestKey = newRequestKey();

        ReturnRestockReq request = new ReturnRestockReq(
                fixture.lot().getId(),
                fixture.location().getId(),
                1
        );

        returnOrderService.restock(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                requestKey,
                request
        );

        entityManager.flush();

        assertApiError(
                () -> returnOrderService.restock(
                        organization.getId(),
                        inspector.getId(),
                        returnOrder.getId(),
                        requestKey,
                        request
                ),
                ErrorCode.DUPLICATE_REQUEST
        );

        entityManager.flush();

        assertThat(inventoryTransactionRepository.sumReturnRestockedQuantity(
                returnOrder.getId(),
                InventoryTransactionType.RETURN
        )).isEqualTo(1);

        assertThat(returnProcessingRequestRepository
                .existsByReturnOrder_IdAndRequestKey(returnOrder.getId(), requestKey))
                .isTrue();

        assertThat(inventoryBalanceRepository
                .findByInventoryLotIdAndStorageLocationId(
                        fixture.lot().getId(), fixture.location().getId())
                .orElseThrow()
                .getAvailableQuantity()).isEqualTo(1);

        // 같은 요청 키 재시도에도 재입고 감사 로그는 한 건만 남는다.
        var auditLogs = auditLogRepository.searchByOrganization(
                organization.getId(),
                org.springframework.data.domain.PageRequest.of(0, 20)
        );

        assertThat(auditLogs.getContent())
                .filteredOn(log -> "RETURN_RESTOCKED".equals(log.getAction()))
                .filteredOn(log -> returnOrder.getId().equals(log.getTargetId()))
                .hasSize(1);
    }

    @Test
    void 격리한_반품_재고를_나눠_폐기한다() {
        OutboundOrder outbound = createShippedOutbound(productId, 3);
        ReturnOrder returnOrder = registerReturn(
                organization.getId(), request(outbound, "격리분 폐기", line(productId, 3)));
        returnOrderService.inspection(organization.getId(), inspector.getId(), returnOrder.getId(),
                new ReturnInspectionReq(InspectionResult.QUARANTINE, "품질 확인 필요"));
        ReturnInventoryFixture fixture = createReturnInventoryFixture(
                returnOrder.getOutboundOrder().getId(), productId);
        Long lotId = fixture.lot().getId();
        Long locationId = fixture.location().getId();
        quarantine(organization.getId(), inspector.getId(), returnOrder.getId(),
                new ReturnQuarantineReq(lotId, locationId, 3, "품질 확인 필요"));

        returnOrderService.disposeQuarantine(organization.getId(), inspector.getId(), returnOrder.getId(),
                newRequestKey(), new ReturnQuarantineReq(lotId, locationId, 2, "재검 불합격"));

        assertThat(inventoryBalanceRepository.findByInventoryLotIdAndStorageLocationId(lotId, locationId)
                .orElseThrow().getQuarantinedQuantity()).isEqualTo(1);
        assertApiError(() -> returnOrderService.disposeQuarantine(
                organization.getId(), inspector.getId(), returnOrder.getId(),
                newRequestKey(), new ReturnQuarantineReq(lotId, locationId, 2, "초과")),
                ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void 다른_반품이_격리한_위치의_재고는_폐기하지_않는다() {
        OutboundOrder outbound = createShippedOutbound(productId, 4);
        ReturnOrder first = registerReturn(organization.getId(), request(outbound, "첫 반품", line(productId, 2)));
        ReturnOrder second = registerReturn(organization.getId(), request(outbound, "둘째 반품", line(productId, 2)));
        for (ReturnOrder order : java.util.List.of(first, second)) {
            returnOrderService.inspection(organization.getId(), inspector.getId(), order.getId(),
                    new ReturnInspectionReq(InspectionResult.QUARANTINE, "품질 확인 필요"));
        }
        ReturnInventoryFixture a = createReturnInventoryFixture(outbound.getId(), productId);
        ReturnInventoryFixture b = createReturnInventoryFixture(outbound.getId(), productId);
        Long lotId = a.lot().getId();
        quarantine(organization.getId(), inspector.getId(), first.getId(),
                new ReturnQuarantineReq(lotId, a.location().getId(), 2, "품질 확인 필요"));
        quarantine(organization.getId(), inspector.getId(), second.getId(),
                new ReturnQuarantineReq(lotId, b.location().getId(), 2, "품질 확인 필요"));

        assertApiError(() -> returnOrderService.disposeQuarantine(
                organization.getId(), inspector.getId(), first.getId(),
                newRequestKey(), new ReturnQuarantineReq(lotId, b.location().getId(), 2, "재검 불합격")),
                ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void 같은_격리_요청키는_중복_처리하지_않는다() {
        OutboundOrder outbound = createShippedOutbound(productId, 3);
        ReturnOrder returnOrder = registerReturn(
                organization.getId(),
                request(outbound, "격리 중복 요청 테스트", line(productId, 1))
        );

        returnOrderService.inspection(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnInspectionReq(InspectionResult.QUARANTINE, "품질 확인 필요")
        );

        ReturnInventoryFixture fixture = createReturnInventoryFixture(
                returnOrder.getOutboundOrder().getId(),
                productId
        );
        String requestKey = newRequestKey();

        ReturnQuarantineReq request = new ReturnQuarantineReq(
                fixture.lot().getId(),
                fixture.location().getId(),
                1,
                "품질 확인 필요"
        );

        returnOrderService.quarantine(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                requestKey,
                request
        );

        entityManager.flush();

        assertApiError(
                () -> returnOrderService.quarantine(
                        organization.getId(),
                        inspector.getId(),
                        returnOrder.getId(),
                        requestKey,
                        request
                ),
                ErrorCode.DUPLICATE_REQUEST
        );

        entityManager.flush();

        assertThat(qualityHoldRepository.sumReturnQuarantinedQuantity(returnOrder.getId()))
                .isEqualTo(1);

        assertThat(returnProcessingRequestRepository
                .existsByReturnOrder_IdAndRequestKey(returnOrder.getId(), requestKey))
                .isTrue();

        assertThat(inventoryBalanceRepository
                .findByInventoryLotIdAndStorageLocationId(
                        fixture.lot().getId(), fixture.location().getId())
                .orElseThrow()
                .getQuarantinedQuantity()).isEqualTo(1);
    }

    @Test
    void 같은_폐기_요청키는_중복_처리하지_않는다() {
        OutboundOrder outbound = createShippedOutbound(productId, 3);
        ReturnOrder returnOrder = registerReturn(
                organization.getId(),
                request(outbound, "폐기 중복 요청 테스트", line(productId, 1))
        );

        returnOrderService.inspection(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnInspectionReq(InspectionResult.DISPOSE, "폐기 대상")
        );

        String requestKey = newRequestKey();

        ReturnDisposalReq request = new ReturnDisposalReq(1, "폐기 대상");

        returnOrderService.dispose(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                requestKey,
                request
        );

        entityManager.flush();

        assertApiError(
                () -> returnOrderService.dispose(
                        organization.getId(),
                        inspector.getId(),
                        returnOrder.getId(),
                        requestKey,
                        request
                ),
                ErrorCode.DUPLICATE_REQUEST
        );

        entityManager.flush();

        assertThat(disposalRecordRepository.sumQuantityByReturnOrderId(returnOrder.getId()))
                .isEqualTo(1);

        assertThat(returnProcessingRequestRepository
                .existsByReturnOrder_IdAndRequestKey(returnOrder.getId(), requestKey))
                .isTrue();
    }

    @Test
    void 해당_상품의_반품수량을_초과한_재입고는_거부한다() {
        ReturnOrder returnOrder = createMultiProductReturn(InspectionResult.RESTOCKABLE);
        ReturnInventoryFixture fixture = createReturnInventoryFixture(
                returnOrder.getOutboundOrder().getId(),
                productId
        );

        // 첫 번째 상품은 1개만 반품됐지만 2개 재입고를 요청한다.
        assertApiError(
                () -> restock(
                        organization.getId(),
                        inspector.getId(),
                        returnOrder.getId(),
                        new ReturnRestockReq(fixture.lot().getId(), fixture.location().getId(), 2)
                ),
                ErrorCode.VALIDATION_FAILED
        );

        assertThat(inventoryBalanceRepository
                .findByInventoryLotIdAndStorageLocationId(
                        fixture.lot().getId(), fixture.location().getId()))
                .isEmpty();
    }

    @Test
    void 해당_상품의_반품수량을_초과한_격리는_거부한다() {
        ReturnOrder returnOrder = createMultiProductReturn(InspectionResult.QUARANTINE);
        ReturnInventoryFixture fixture = createReturnInventoryFixture(
                returnOrder.getOutboundOrder().getId(),
                productId
        );

        // 첫 번째 상품은 1개만 반품됐지만 2개 격리를 요청한다.
        assertApiError(
                () -> quarantine(
                        organization.getId(),
                        inspector.getId(),
                        returnOrder.getId(),
                        new ReturnQuarantineReq(
                                fixture.lot().getId(),
                                fixture.location().getId(),
                                2,
                                "상품별 수량 초과 테스트"
                        )
                ),
                ErrorCode.VALIDATION_FAILED
        );

        assertThat(qualityHoldRepository.sumReturnQuarantinedQuantity(returnOrder.getId()))
                .isZero();

        assertThat(inventoryBalanceRepository
                .findByInventoryLotIdAndStorageLocationId(
                        fixture.lot().getId(), fixture.location().getId()))
                .isEmpty();
    }

    @Test
    void 재입고_누계가_반품수량을_초과하면_거부한다() {
        OutboundOrder outbound = createShippedOutbound(productId, 3);
        ReturnOrder returnOrder = registerReturn(
                organization.getId(),
                request(outbound, "재입고 수량 초과", line(productId, 3))
        );

        returnOrderService.inspection(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnInspectionReq(InspectionResult.RESTOCKABLE, null)
        );

        ReturnInventoryFixture fixture = createReturnInventoryFixture(
                returnOrder.getOutboundOrder().getId(),
                productId
        );

        restock(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnRestockReq(fixture.lot().getId(), fixture.location().getId(), 2)
        );

        assertApiError(
                () -> restock(
                        organization.getId(),
                        inspector.getId(),
                        returnOrder.getId(),
                        new ReturnRestockReq(fixture.lot().getId(), fixture.location().getId(), 2)
                ),
                ErrorCode.VALIDATION_FAILED
        );

        assertThat(inventoryBalanceRepository
                .findByInventoryLotIdAndStorageLocationId(
                        fixture.lot().getId(), fixture.location().getId())
                .orElseThrow()
                .getAvailableQuantity()).isEqualTo(2);
    }

    @Test
    void 만료된_LOT는_재입고할_수_없다() {
        OutboundOrder outbound = createShippedOutbound(productId, 1);
        ReturnOrder returnOrder = registerReturn(
                organization.getId(),
                request(outbound, "만료 LOT 재입고 테스트", line(productId, 1))
        );

        returnOrderService.inspection(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnInspectionReq(InspectionResult.RESTOCKABLE, "재판매 가능")
        );

        ReturnInventoryFixture fixture = createReturnInventoryFixture(
                returnOrder.getOutboundOrder().getId(),
                productId,
                java.time.LocalDate.now().minusDays(1)
        );

        assertApiError(
                () -> restock(
                        organization.getId(),
                        inspector.getId(),
                        returnOrder.getId(),
                        new ReturnRestockReq(fixture.lot().getId(), fixture.location().getId(), 1)
                ),
                ErrorCode.INVALID_STATE
        );

        assertThat(inventoryBalanceRepository
                .findByInventoryLotIdAndStorageLocationId(
                        fixture.lot().getId(), fixture.location().getId()))
                .isEmpty();
    }

    @Test
    void 격리_누계가_반품수량을_초과하면_거부한다() {
        OutboundOrder outbound = createShippedOutbound(productId, 3);
        ReturnOrder returnOrder = registerReturn(
                organization.getId(),
                request(outbound, "격리 수량 초과", line(productId, 3))
        );

        returnOrderService.inspection(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnInspectionReq(InspectionResult.QUARANTINE, null)
        );

        ReturnInventoryFixture fixture = createReturnInventoryFixture(
                returnOrder.getOutboundOrder().getId(),
                productId
        );

        quarantine(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnQuarantineReq(
                        fixture.lot().getId(), fixture.location().getId(), 2, "품질 확인 필요")
        );

        assertApiError(
                () -> quarantine(
                        organization.getId(),
                        inspector.getId(),
                        returnOrder.getId(),
                        new ReturnQuarantineReq(
                                fixture.lot().getId(), fixture.location().getId(), 2, "품질 확인 필요")
                ),
                ErrorCode.VALIDATION_FAILED
        );

        assertThat(qualityHoldRepository.sumReturnQuarantinedQuantity(returnOrder.getId()))
                .isEqualTo(2);
    }

    @Test
    void 폐기_누계가_반품수량을_초과하면_거부한다() {
        OutboundOrder outbound = createShippedOutbound(productId, 3);
        ReturnOrder returnOrder = registerReturn(
                organization.getId(),
                request(outbound, "폐기 수량 초과", line(productId, 3))
        );

        returnOrderService.inspection(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnInspectionReq(InspectionResult.DISPOSE, null)
        );

        dispose(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnDisposalReq(2, "폐기 대상")
        );

        assertApiError(
                () -> dispose(
                        organization.getId(),
                        inspector.getId(),
                        returnOrder.getId(),
                        new ReturnDisposalReq(2, "폐기 대상")
                ),
                ErrorCode.VALIDATION_FAILED
        );

        assertThat(disposalRecordRepository.sumQuantityByReturnOrderId(returnOrder.getId()))
                .isEqualTo(2);
    }

    private ReturnOrder createMultiProductReturn(InspectionResult result) {
        Product secondProduct = productRepository.save(Product.builder()
                .organization(organization)
                .sku("SKU-SECOND-" + UUID.randomUUID())
                .name("두 번째 테스트 상품")
                .storageType(StorageType.CHILLED)
                .build());

        OutboundOrder outbound = createOutbound(
                OutboundStatus.REQUESTED,
                productId,
                3
        );

        outbound.addLine(secondProduct, 3);
        ReflectionTestUtils.setField(outbound, "status", OutboundStatus.SHIPPED);
        outboundOrderRepository.saveAndFlush(outbound);

        ReturnShipmentFixture.saveShipment(
                entityManager, tx,
                organization.getId(), inspector.getId(),
                outbound.getId(), productId, 3
        );

        ReturnShipmentFixture.saveShipment(
                entityManager, tx,
                organization.getId(), inspector.getId(),
                outbound.getId(), secondProduct.getId(), 3
        );

        ReturnOrder returnOrder = registerReturn(
                organization.getId(),
                request(
                        outbound,
                        "상품별 수량 검증",
                        line(productId, 1),
                        line(secondProduct.getId(), 2)
                )
        );

        returnOrderService.inspection(
                organization.getId(),
                inspector.getId(),
                returnOrder.getId(),
                new ReturnInspectionReq(result, "테스트 판정")
        );

        return returnOrder;
    }

    private ReturnOrder registerReturn(
            Long organizationId,
            ReturnOrderReq request
    ) {
        User actor = organizationId.equals(otherOrganization.getId())
                ? otherInspector
                : inspector;

        return returnOrderService.register(
                organizationId,
                actor.getId(),
                request
        );
    }

    private ReturnOrderRes restock(
            Long organizationId,
            Long userId,
            Long returnOrderId,
            ReturnRestockReq request
    ) {
        return returnOrderService.restock(
                organizationId,
                userId,
                returnOrderId,
                newRequestKey(),
                request
        );
    }

    private ReturnOrderRes quarantine(
            Long organizationId,
            Long userId,
            Long returnOrderId,
            ReturnQuarantineReq request
    ) {
        return returnOrderService.quarantine(
                organizationId,
                userId,
                returnOrderId,
                newRequestKey(),
                request
        );
    }

    private ReturnOrderRes dispose(
            Long organizationId,
            Long userId,
            Long returnOrderId,
            ReturnDisposalReq request
    ) {
        return returnOrderService.dispose(
                organizationId,
                userId,
                returnOrderId,
                newRequestKey(),
                request
        );
    }

    private ReturnInventoryFixture createReturnInventoryFixture(
            Long outboundId,
            Long productId
    ) {
        return createReturnInventoryFixture(outboundId, productId, null);
    }

    private ReturnInventoryFixture createReturnInventoryFixture(
            Long outboundId,
            Long productId,
            java.time.LocalDate expirationDate
    ) {
        InventoryLot lot = entityManager.createQuery("""
            SELECT t.inventoryBalance.inventoryLot
            FROM InventoryTransaction t
            WHERE t.referenceType = 'OUTBOUND_ORDER'
              AND t.referenceId = :outboundId
              AND t.type = :type
              AND t.inventoryBalance.inventoryLot.product.id = :productId
            """, InventoryLot.class)
                .setParameter("outboundId", outboundId)
                .setParameter("type", InventoryTransactionType.SHIPMENT)
                .setParameter("productId", productId)
                .getSingleResult();

        // 만료 LOT 테스트에서만 유통기한을 변경한다.
        if (expirationDate != null) {
            ReflectionTestUtils.setField(lot, "expirationDate", expirationDate);
        }

        Warehouse warehouse = warehouseRepository.save(
                Warehouse.builder()
                        .organization(organization)
                        .code("RETURN-WH-" + UUID.randomUUID())
                        .name("반품 테스트 창고")
                        .build()
        );

        StorageLocation location = storageLocalRepository.save(
                StorageLocation.builder()
                        .warehouse(warehouse)
                        .code("RETURN-LOC-" + UUID.randomUUID())
                        .storageType(StorageType.CHILLED)
                        .capacity(100)
                        .usedCapacity(0)
                        .build()
        );

        return new ReturnInventoryFixture(lot, location);
    }

    private record ReturnInventoryFixture(
            InventoryLot lot,
            StorageLocation location
    ) {
    }

    private OutboundOrder createShippedOutbound(Long productId, int quantity) {
        return createShippedOutbound(organization, productId, quantity);
    }

    private OutboundOrder createShippedOutbound(
            Organization owner,
            Long productId,
            int quantity
    ) {
        OutboundOrder outbound = createOutbound(
                OutboundStatus.SHIPPED, owner, productId, quantity
        );

        User actor = owner.getId().equals(otherOrganization.getId())
                ? otherInspector : inspector;

        ReturnShipmentFixture.saveShipment(
                entityManager,
                tx,
                owner.getId(),
                actor.getId(),
                outbound.getId(),
                productId,
                quantity
        );

        return outbound;
    }

    private OutboundOrder createOutbound(
            OutboundStatus status,
            Long productId,
            int quantity
    ) {
        return createOutbound(status, organization, productId, quantity);
    }

    private OutboundOrder createOutbound(
            OutboundStatus status,
            Organization owner,
            Long productId,
            int quantity
    ) {
        Customer customer = customerRepository.save(
                Customer.create(
                        owner,
                        UUID.randomUUID().toString(),
                        "반품 테스트 출고처",
                        null
                )
        );

        OutboundOrder outbound =
                OutboundOrder.create(owner, customer, LocalDateTime.now());

        outbound.addLine(productRepository.getReferenceById(productId), quantity);

        // 테스트 데이터에서만 #10 출고 확정이 끝난 상태를 준비한다.
        ReflectionTestUtils.setField(outbound, "status", status);

        return outboundOrderRepository.save(outbound);
    }

    private ReturnOrderReq request(
            OutboundOrder outbound,
            String reason,
            ReturnOrderReq.ReturnLineReq... lines
    ) {
        return new ReturnOrderReq(
                outbound.getId(),
                reason,
                List.of(lines)
        );
    }

    private ReturnOrderReq.ReturnLineReq line(Long productId, int quantity) {
        return new ReturnOrderReq.ReturnLineReq(productId, quantity);
    }

    private void assertApiError(Runnable action, ErrorCode expected) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(ApiException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(expected)
                );
    }

    private String newRequestKey() {
        return UUID.randomUUID().toString();
    }

    @Test
    void 실제_출고수량을_초과한_반품은_거부한다() {
        // 10개를 요청했지만 실제로는 7개만 출고한 상황
        OutboundOrder outbound = createOutbound(
                OutboundStatus.SHIPPED,
                productId,
                10
        );

        ReturnShipmentFixture.saveShipment(
                entityManager, tx,
                organization.getId(), inspector.getId(),
                outbound.getId(), productId, 7
        );

        // 실제 출고량보다 많은 8개는 거부한다.
        assertApiError(
                () -> registerReturn(
                        organization.getId(),
                        request(outbound, "출고량 초과", line(productId, 8))
                ),
                ErrorCode.VALIDATION_FAILED
        );

        // 실제 출고량인 7개까지는 접수할 수 있다.
        ReturnOrder accepted = registerReturn(
                organization.getId(),
                request(outbound, "정상 반품", line(productId, 7))
        );

        assertThat(accepted.getStatus())
                .isEqualTo(ReturnOrderStatus.REQUESTED);
    }

    @Test
    void 원출고에_없는_LOT는_재입고와_격리를_할_수_없다() {
        for (InspectionResult result : List.of(
                InspectionResult.RESTOCKABLE,
                InspectionResult.QUARANTINE
        )) {
            OutboundOrder outbound = createShippedOutbound(productId, 3);

            ReturnOrder returnOrder = registerReturn(
                    organization.getId(),
                    request(outbound, "미출고 LOT 차단", line(productId, 2))
            );

            returnOrderService.inspection(
                    organization.getId(),
                    inspector.getId(),
                    returnOrder.getId(),
                    new ReturnInspectionReq(result, null)
            );

            ReturnInventoryFixture fixture = createReturnInventoryFixture(
                    outbound.getId(), productId
            );

            // 같은 상품이지만 원출고에는 없는 LOT
            InventoryLot unshippedLot = inventoryLotRepository.save(
                    InventoryLot.builder()
                            .product(productRepository.getReferenceById(productId))
                            .lotNumber("UNSHIPPED-" + UUID.randomUUID())
                            .manufacturedDate(java.time.LocalDate.now().minusDays(10))
                            .expirationDate(java.time.LocalDate.now().plusMonths(6))
                            .build()
            );

            if (result == InspectionResult.RESTOCKABLE) {
                assertApiError(
                        () -> restock(
                                organization.getId(),
                                inspector.getId(),
                                returnOrder.getId(),
                                new ReturnRestockReq(
                                        unshippedLot.getId(),
                                        fixture.location().getId(),
                                        1
                                )
                        ),
                        ErrorCode.VALIDATION_FAILED
                );
            } else {
                assertApiError(
                        () -> quarantine(
                                organization.getId(),
                                inspector.getId(),
                                returnOrder.getId(),
                                new ReturnQuarantineReq(
                                        unshippedLot.getId(),
                                        fixture.location().getId(),
                                        1,
                                        "미출고 LOT 차단"
                                )
                        ),
                        ErrorCode.VALIDATION_FAILED
                );
            }

            // 차단된 LOT에는 재고가 생성되지 않는다.
            assertThat(inventoryBalanceRepository
                    .findByInventoryLotIdAndStorageLocationId(
                            unshippedLot.getId(), fixture.location().getId()))
                    .isEmpty();
        }
    }

    @Test
    void LOT별_재입고_누적수량을_초과할_수_없다() {
        verifyLotReturnLimit(InspectionResult.RESTOCKABLE);
    }

    @Test
    void LOT별_격리_누적수량을_초과할_수_없다() {
        verifyLotReturnLimit(InspectionResult.QUARANTINE);
    }

    private void verifyLotReturnLimit(InspectionResult result) {
        OutboundOrder outbound = createOutbound(
                OutboundStatus.SHIPPED, productId, 7
        );

        // 같은 상품을 LOT A에서 3개, LOT B에서 4개 출고한다.
        ReturnShipmentFixture.saveShipment(
                entityManager, tx,
                organization.getId(), inspector.getId(),
                outbound.getId(), productId, 3
        );

        // LOT B를 추가하기 전에 LOT A와 반품 위치를 확보한다.
        ReturnInventoryFixture fixture = createReturnInventoryFixture(
                outbound.getId(), productId
        );

        ReturnShipmentFixture.saveShipment(
                entityManager, tx,
                organization.getId(), inspector.getId(),
                outbound.getId(), productId, 4
        );

        ReturnOrder first = registerReturn(
                organization.getId(),
                request(outbound, "첫 반품", line(productId, 3))
        );

        ReturnOrder second = registerReturn(
                organization.getId(),
                request(outbound, "두 번째 반품", line(productId, 4))
        );

        returnOrderService.inspection(
                organization.getId(), inspector.getId(),
                first.getId(), new ReturnInspectionReq(result, null)
        );

        returnOrderService.inspection(
                organization.getId(), inspector.getId(),
                second.getId(), new ReturnInspectionReq(result, null)
        );

        if (result == InspectionResult.RESTOCKABLE) {
            restock(
                    organization.getId(), inspector.getId(), first.getId(),
                    new ReturnRestockReq(
                            fixture.lot().getId(), fixture.location().getId(), 3
                    )
            );

            assertApiError(
                    () -> restock(
                            organization.getId(), inspector.getId(), second.getId(),
                            new ReturnRestockReq(
                                    fixture.lot().getId(), fixture.location().getId(), 1
                            )
                    ),
                    ErrorCode.VALIDATION_FAILED
            );
        } else {
            quarantine(
                    organization.getId(), inspector.getId(), first.getId(),
                    new ReturnQuarantineReq(
                            fixture.lot().getId(), fixture.location().getId(),
                            3, "품질 확인"
                    )
            );

            assertApiError(
                    () -> quarantine(
                            organization.getId(), inspector.getId(), second.getId(),
                            new ReturnQuarantineReq(
                                    fixture.lot().getId(), fixture.location().getId(),
                                    1, "품질 확인"
                            )
                    ),
                    ErrorCode.VALIDATION_FAILED
            );
        }
    }
}