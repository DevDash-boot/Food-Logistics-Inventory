package com.foodlogistics.outbound.allocation;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 할당이 없는 재고 행을 가리키면 DB가 막는지 확인한다. 테스트 H2는 보통 외래키 검사를 꺼 두므로 이 테스트에서만 켠다.
@SpringBootTest
@Transactional
class AllocationInventoryForeignKeyTest {

    @Autowired
    OrganizationRepository organizationRepository;
    @Autowired
    ProductRepository productRepository;
    @Autowired
    CustomerRepository customerRepository;
    @Autowired
    OutboundOrderRepository outboundOrderRepository;
    @Autowired
    AllocationRepository allocationRepository;
    @PersistenceContext
    EntityManager em;

    @Test
    void 존재하지_않는_재고를_가리키는_할당은_저장할_수_없다() {
        Organization org = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "외래키 조직"));
        Product product = productRepository.save(Product.builder()
                .organization(org).sku("SKU-FK").name("외래키 상품").storageType(StorageType.CHILLED).build());
        Customer customer = customerRepository.save(Customer.create(org, "C-FK", "외래키 출고처", null));
        OutboundOrder order = OutboundOrder.create(org, customer, LocalDateTime.now().plusDays(7));
        order.addLine(product, 10);
        outboundOrderRepository.saveAndFlush(order);

        em.createNativeQuery("SET REFERENTIAL_INTEGRITY TRUE").executeUpdate();
        try {
            Allocation allocation = AllocationFixture.create(em, order, order.getLines().get(0), 999_999L, 999_999L, 10);

            assertThatThrownBy(() -> allocationRepository.saveAndFlush(allocation))
                    .isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            // 실패한 엔티티가 남아 있으면 다음 쿼리의 자동 flush가 다시 실패한다.
            em.clear();
            em.createNativeQuery("SET REFERENTIAL_INTEGRITY FALSE").executeUpdate();
        }
    }
}
