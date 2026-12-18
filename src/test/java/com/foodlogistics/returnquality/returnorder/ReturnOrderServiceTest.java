package com.foodlogistics.returnquality.returnorder;

import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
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
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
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
                .organization(organization).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build()).getId();
        otherProductId = productRepository.save(Product.builder()
                .organization(otherOrganization).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build()).getId();

        inspector = userRepository.save(
                new User(null, "return-inspector", "encoded-password",
                        "검수 담당자", organization, UserStatus.ACTIVE)
        );
        otherInspector = userRepository.save(
                new User(null, "other-return-inspector", "encoded-password",
                        "다른 조직 검수자", otherOrganization, UserStatus.ACTIVE)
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

        returnOrderService.inspection(
                organization.getId(),
                inspector.getId(),
                firstReturn.getId(),
                new ReturnInspectionReq(InspectionResult.REJECT, "반품 대상 아님")
        );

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
            assertThat(returnOrder.getStatus()).isEqualTo(ReturnOrderStatus.INSPECTING);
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

    private OutboundOrder createShippedOutbound(Long productId, int quantity) {
        return createShippedOutbound(organization, productId, quantity);
    }

    private OutboundOrder createShippedOutbound(
            Organization owner,
            Long productId,
            int quantity
    ) {
        return createOutbound(OutboundStatus.SHIPPED, owner, productId, quantity);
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
}