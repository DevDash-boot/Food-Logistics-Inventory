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
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

// 출고 요청 목록의 우선순위 정렬 쿼리(searchOrderedByPriority)를 확인한다. (#9)
@SpringBootTest
@Transactional
class OutboundOrderPrioritySortRepositoryTest {

    private static final LocalDateTime BASE = LocalDateTime.now().plusDays(7);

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
        organization = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "우선순위 정렬 조직"));
        product = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build());
        customer = customerRepository.save(Customer.create(organization, "C001", "테스트 출고처", null));
    }

    @Test
    void sign이_1이면_상_중_하_순이고_같은_우선순위는_납기_빠른_순이다() {
        Long low = order(OutboundPriority.LOW, 1);
        Long normalLate = order(OutboundPriority.NORMAL, 5);
        Long high = order(OutboundPriority.HIGH, 9);
        Long normalSoon = order(OutboundPriority.NORMAL, 2);

        Page<OutboundOrder> page = search(null, 1, 0, 20);

        assertThat(page.getContent()).extracting(OutboundOrder::getId)
                .containsExactly(high, normalSoon, normalLate, low);
        assertThat(page.getTotalElements()).isEqualTo(4);
    }

    @Test
    void sign이_마이너스_1이면_하_중_상_순이다() {
        Long low = order(OutboundPriority.LOW, 1);
        Long normal = order(OutboundPriority.NORMAL, 5);
        Long high = order(OutboundPriority.HIGH, 9);

        assertThat(search(null, -1, 0, 20).getContent()).extracting(OutboundOrder::getId)
                .containsExactly(low, normal, high);
    }

    @Test
    void 우선순위와_납기가_같으면_요청_번호순이다() {
        Long first = order(OutboundPriority.NORMAL, 3);
        Long second = order(OutboundPriority.NORMAL, 3);

        assertThat(search(null, 1, 0, 20).getContent()).extracting(OutboundOrder::getId)
                .containsExactly(first, second);
    }

    @Test
    void 필터와_페이징을_함께_써도_정렬과_총_건수가_맞다() {
        order(OutboundPriority.LOW, 1);
        Long highLate = order(OutboundPriority.HIGH, 9);
        Long highSoon = order(OutboundPriority.HIGH, 2);
        order(OutboundPriority.HIGH, 5);

        Page<OutboundOrder> first = search(OutboundPriority.HIGH, 1, 0, 2);
        assertThat(first.getTotalElements()).isEqualTo(3);
        assertThat(first.getContent()).extracting(OutboundOrder::getId).startsWith(highSoon).doesNotContain(highLate);
        assertThat(search(OutboundPriority.HIGH, 1, 1, 2).getContent()).extracting(OutboundOrder::getId)
                .containsExactly(highLate);
    }

    private Page<OutboundOrder> search(OutboundPriority priority, int sign, int page, int size) {
        return outboundOrderRepository.searchOrderedByPriority(organization.getId(), null, null, null,
                priority, sign, false, null, null, PageRequest.of(page, size));
    }

    private Long order(OutboundPriority priority, int daysLater) {
        OutboundOrder order = OutboundOrder.create(organization, customer, BASE.plusDays(daysLater));
        order.addLine(product, 10);
        order.changePriority(priority);
        return outboundOrderRepository.save(order).getId();
    }
}
