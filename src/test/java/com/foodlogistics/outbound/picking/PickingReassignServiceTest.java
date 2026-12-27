package com.foodlogistics.outbound.picking;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.RoleCode;
import com.foodlogistics.account.user.RoleRepository;
import com.foodlogistics.account.user.UserRole;
import com.foodlogistics.account.user.UserRoleRepository;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import com.foodlogistics.outbound.allocation.AllocationTestConfig;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 피킹 담당자 변경 서비스를 확인한다. (#9)
@SpringBootTest
@Import(AllocationTestConfig.class)
@RecordApplicationEvents
@Transactional
class PickingReassignServiceTest {

    @Autowired
    PickingService pickingService;
    @Autowired
    PickingRepository pickingRepository;
    @Autowired
    OrganizationRepository organizationRepository;
    @Autowired
    CustomerRepository customerRepository;
    @Autowired
    ProductRepository productRepository;
    @Autowired
    OutboundOrderRepository outboundOrderRepository;
    @Autowired
    UserRepository userRepository;
    @Autowired
    RoleRepository roleRepository;
    @Autowired
    UserRoleRepository userRoleRepository;
    @Autowired
    ApplicationEvents events;

    private Organization organization;
    private User worker;
    private User colleague;
    private PickingTask task;

    @BeforeEach
    void setUp() {
        organization = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "담당자 변경 조직"));
        Product product = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build());
        Customer customer = customerRepository.save(Customer.create(organization, "C001", "테스트 출고처", null));
        OutboundOrder order = OutboundOrder.create(organization, customer, LocalDateTime.now().plusDays(7));
        order.addLine(product, 10);
        outboundOrderRepository.save(order);
        worker = user(organization, "reassign-worker");
        colleague = user(organization, "reassign-colleague");
        task = PickingTask.create(order);
        ReflectionTestUtils.setField(task, "status", PickingStatus.IN_PROGRESS);
        ReflectionTestUtils.setField(task, "assignee", worker);
        pickingRepository.save(task);
    }

    @Test
    void 같은_조직의_활성_사용자에게_넘기면_담당자가_바뀌고_감사_로그가_남는다() {
        PickingRes.PickingTaskDto res = pickingService.reassign(organization.getId(), worker.getId(), task.getId(), colleague.getId());

        assertThat(task.getAssignee().getId()).isEqualTo(colleague.getId());
        assertThat(res.id()).isEqualTo(task.getId());
        AuditLogEvent event = events.stream(AuditLogEvent.class).findFirst().orElseThrow();
        assertThat(event.action()).isEqualTo("PICKING_REASSIGNED");
        assertThat(event.targetType()).isEqualTo("OutboundOrder");
        assertThat(event.targetId()).isEqualTo(task.getOutboundOrder().getId());
        assertThat(event.changeSummary()).isEqualTo("작업 " + task.getId() + " 담당자: " + worker.getId() + " -> " + colleague.getId());
    }

    @Test
    void 없는_사용자에게는_넘길_수_없다() {
        expect(ErrorCode.NOT_FOUND_USER, () ->
                pickingService.reassign(organization.getId(), worker.getId(), task.getId(), 999_999L));
    }

    @Test
    void 다른_조직_사용자에게는_없는_사용자처럼_거부한다() {
        Organization other = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "다른 조직"));
        User outsider = user(other, "reassign-outsider");

        expect(ErrorCode.NOT_FOUND_USER, () ->
                pickingService.reassign(organization.getId(), worker.getId(), task.getId(), outsider.getId()));
        assertThat(task.getAssignee().getId()).isEqualTo(worker.getId());
    }

    @Test
    void 비활성_사용자에게는_넘길_수_없다() {
        ReflectionTestUtils.setField(colleague, "status", com.foodlogistics.account.user.UserStatus.INACTIVE);

        expect(ErrorCode.NOT_FOUND_USER, () ->
                pickingService.reassign(organization.getId(), worker.getId(), task.getId(), colleague.getId()));
    }

    @Test
    void 현재_담당자에게_넘기면_400이고_감사_로그가_없다() {
        expect(ErrorCode.VALIDATION_FAILED, () ->
                pickingService.reassign(organization.getId(), worker.getId(), task.getId(), worker.getId()));
        assertThat(events.stream(AuditLogEvent.class).count()).isZero();
    }

    @Test
    void 진행_중이_아닌_작업은_409이다() {
        ReflectionTestUtils.setField(task, "status", PickingStatus.PENDING);

        expect(ErrorCode.INVALID_STATE, () ->
                pickingService.reassign(organization.getId(), worker.getId(), task.getId(), colleague.getId()));
    }

    @Test
    void 다른_조직의_작업은_찾을_수_없다() {
        Organization other = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "다른 조직"));

        expect(ErrorCode.NOT_FOUND, () ->
                pickingService.reassign(other.getId(), worker.getId(), task.getId(), colleague.getId()));
    }

    private void expect(ErrorCode code, Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }

    private User user(Organization org, String loginId) {
        User saved = userRepository.save(User.builder()
                .loginId(loginId + "-" + org.getId()).encodedPassword("test-hash").name(loginId).organization(org).build());
        userRoleRepository.save(new UserRole(saved, roleRepository.findByRoleCode(RoleCode.OUTBOUND_STAFF)));
        return saved;
    }
}
