package com.foodlogistics.outbound.outboundOrder;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// 일괄 할당 대상의 처리 순서와 조건을 확인한다. (#6 6-3)
@SpringBootTest
@Transactional
class OutboundOrderAllocatableIdsRepositoryTest {

    private static final LocalDateTime BASE = LocalDateTime.now().plusDays(7);
    private static final List<OutboundStatus> ALLOCATABLE = List.of(OutboundStatus.REQUESTED, OutboundStatus.WAITING_STOCK);

    @Autowired
    OrganizationRepository organizationRepository;
    @Autowired
    CustomerRepository customerRepository;
    @Autowired
    ProductRepository productRepository;
    @Autowired
    OutboundOrderRepository outboundOrderRepository;

    private Organization organization;
    private Customer customer;
    private Product product;

    @BeforeEach
    void setUp() {
        organization = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "일괄 할당 조직"));
        product = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-BATCH").name("일괄 상품").storageType(StorageType.CHILLED).build());
        customer = customerRepository.save(Customer.create(organization, "C001", "테스트 출고처", null));
    }

    @Test
    void 출고일이_빠른_순_같으면_긴급_순_같으면_번호_순이다() {
        Long low = order(organization, OutboundPriority.LOW, 1);
        Long normalLate = order(organization, OutboundPriority.NORMAL, 5);
        Long high = order(organization, OutboundPriority.HIGH, 9);
        Long normalSoon = order(organization, OutboundPriority.NORMAL, 2);
        Long normalSoonSecond = order(organization, OutboundPriority.NORMAL, 2);
        Long highSoon = order(organization, OutboundPriority.HIGH, 2);

        List<Long> ids = find(organization, low, normalLate, high, normalSoon, normalSoonSecond, highSoon);

        assertThat(ids).containsExactly(low, highSoon, normalSoon, normalSoonSecond, normalLate, high);
    }

    @Test
    void 요청한_id_순서와_상관없이_같은_순서로_나온다() {
        Long high = order(organization, OutboundPriority.HIGH, 3);
        Long low = order(organization, OutboundPriority.LOW, 1);

        assertThat(find(organization, low, high)).isEqualTo(find(organization, high, low)).containsExactly(low, high);
    }

    @Test
    void 요청하지_않은_출고_요청은_포함하지_않는다() {
        Long selected = order(organization, OutboundPriority.NORMAL, 1);
        order(organization, OutboundPriority.HIGH, 1);

        assertThat(find(organization, selected)).containsExactly(selected);
    }

    @Test
    void 이미_할당됐거나_취소된_요청은_제외한다() {
        Long requested = order(organization, OutboundPriority.NORMAL, 1);
        Long cancelled = order(organization, OutboundPriority.NORMAL, 2);
        outboundOrderRepository.findById(cancelled).orElseThrow().cancel();
        Long allocated = order(organization, OutboundPriority.NORMAL, 3);
        outboundOrderRepository.findById(allocated).orElseThrow().applyAllocationResult(true);

        assertThat(find(organization, requested, cancelled, allocated)).containsExactly(requested);
    }

    @Test
    void 부족해서_대기_중인_요청도_대상이다() {
        Long waiting = order(organization, OutboundPriority.NORMAL, 1);
        outboundOrderRepository.findById(waiting).orElseThrow().applyStockCheck(false);

        assertThat(find(organization, waiting)).containsExactly(waiting);
    }

    @Test
    void 다른_조직의_요청은_id를_알아도_포함하지_않는다() {
        Organization other = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "다른 조직"));
        Long mine = order(organization, OutboundPriority.NORMAL, 1);
        Long foreign = order(other, OutboundPriority.HIGH, 1);

        assertThat(find(organization, mine, foreign)).containsExactly(mine);
    }

    private List<Long> find(Organization org, Long... ids) {
        return outboundOrderRepository.findAllocatableIdsOrdered(org.getId(), ALLOCATABLE, List.of(ids));
    }

    private Long order(Organization org, OutboundPriority priority, int daysLater) {
        Customer orderCustomer = org.equals(organization) ? customer
                : customerRepository.save(Customer.create(org, "C-OTHER", "다른 출고처", null));
        Product orderProduct = org.equals(organization) ? product
                : productRepository.save(Product.builder()
                .organization(org).sku("SKU-OTHER").name("다른 상품").storageType(StorageType.CHILLED).build());
        OutboundOrder order = OutboundOrder.create(org, orderCustomer, BASE.plusDays(daysLater));
        order.addLine(orderProduct, 10);
        order.changePriority(priority);
        return outboundOrderRepository.save(order).getId();
    }
}
