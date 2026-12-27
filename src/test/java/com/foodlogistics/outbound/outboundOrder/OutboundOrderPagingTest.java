package com.foodlogistics.outbound.outboundOrder;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 출고 요청 목록 API에 페이징 검증(#14)이 실제로 적용되는지 확인한다.
// 리졸버가 Spring Data 기본 리졸버보다 먼저 쓰이는지도 여기서 확인된다.
// (먼저 쓰이지 않으면 size=101 이 400 이 아니라 200 으로 나온다)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class OutboundOrderPagingTest {

    private static final String BASE = "/api/outbound-orders";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    OrganizationRepository organizationRepository;

    @Autowired
    CustomerRepository customerRepository;

    @Autowired
    OutboundOrderRepository outboundOrderRepository;

    @BeforeEach
    void login() {
        Organization organization = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "페이징 테스트 조직"));
        JwtPrincipal principal = new JwtPrincipal(1L, organization.getId(), "paging-tester", List.of());
        Authentication authentication = new UsernamePasswordAuthenticationToken(principal, null, principal.authorities());
        TestSecurityContextHolder.setAuthentication(authentication);
    }

    @Test
    void 파라미터를_생략하면_기본_page_size로_조회된다() throws Exception {
        mockMvc.perform(get(BASE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(20));
    }

    @Test
    void size_최대값_100은_조회된다() throws Exception {
        mockMvc.perform(get(BASE).param("page", "0").param("size", "100").param("sort", "requestedDate,desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(100));
    }

    @Test
    void size가_101이면_400이다() throws Exception {
        mockMvc.perform(get(BASE).param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void page가_음수이면_400이다() throws Exception {
        mockMvc.perform(get(BASE).param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 허용하지_않은_sort_필드는_500이_아니라_400이다() throws Exception {
        mockMvc.perform(get(BASE).param("sort", "unknown,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void sort_방향이_올바르지_않으면_400이다() throws Exception {
        mockMvc.perform(get(BASE).param("sort", "id,up"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 정렬_값이_같으면_최근_등록순이다() throws Exception {
        Organization organization = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "동순위 조직"));
        Customer customer = customerRepository.save(Customer.create(organization, "C001", "출고처", null));
        LocalDateTime requestedDate = LocalDateTime.of(2030, 1, 10, 9, 0);
        Long first = outboundOrderRepository.save(OutboundOrder.create(organization, customer, requestedDate)).getId();
        Long second = outboundOrderRepository.save(OutboundOrder.create(organization, customer, requestedDate)).getId();
        JwtPrincipal principal = new JwtPrincipal(1L, organization.getId(), "paging-tester", List.of());
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));

        mockMvc.perform(get(BASE).param("sort", "requestedDate,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].id").value(second))
                .andExpect(jsonPath("$.data.content[1].id").value(first));
    }
}
