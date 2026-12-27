package com.foodlogistics.common.exception;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

// 실제 DB가 낸 제약 위반이 입력 오류(400)와 충돌(409)로 나뉘는지 확인한다.
@SpringBootTest
@Transactional
class DataIntegrityResponseTest {

    @Autowired
    CustomerRepository customerRepository;
    @Autowired
    EntityManager em;

    private Organization organization;

    @BeforeEach
    void setUp() {
        organization = new Organization("제약 위반 " + UUID.randomUUID());
        em.persist(organization);
    }

    @Test
    void 컬럼_길이를_넘긴_값은_400이다() {
        assertThat(codeOf(Customer.create(organization, "C001", "가".repeat(101), null)))
                .isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void 유니크_키_중복은_409다() {
        customerRepository.saveAndFlush(Customer.create(organization, "C001", "출고처", null));

        assertThat(codeOf(Customer.create(organization, "C001", "같은 코드", null))).isEqualTo("CONFLICT");
    }

    private String codeOf(Customer customer) {
        DataIntegrityViolationException e = catchThrowableOfType(DataIntegrityViolationException.class,
                () -> customerRepository.saveAndFlush(customer));
        return new GlobalExceptionHandler().exDataIntegrityViolation(e).getBody().code();
    }
}
