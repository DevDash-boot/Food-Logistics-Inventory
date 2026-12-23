package com.foodlogistics.outbound.customer;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CustomerService {
    private final CustomerRepository customerRepository;
    private final OrganizationRepository organizationRepository;

    // 출고처 등록
    @Transactional
    public CustomerRes.CustomerDto create(Long organizationId, CustomerReq.CreateDto req) {
        Organization organization = organizationRepository.findById(organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "조직을 찾을 수 없습니다."));
        if (customerRepository.existsByOrganizationIdAndCode(organizationId, req.code())) {
            throw new ApiException(ErrorCode.CONFLICT, "이미 사용중인 출고처 코드입니다.");
        }
        Customer customer = Customer.create(organization, req.code(), req.name(), req.address());
        return new CustomerRes.CustomerDto(customerRepository.save(customer));
    }

    // 출고처 검색·목록 (같은 조직만)
    public PageResponse<CustomerRes.CustomerDto> search(Long organizationId, CustomerReq.SearchDto searchDto, Pageable pageable) {
        // 목록 순서 고정용 id 정렬
        Pageable ordered = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                pageable.getSort().and(Sort.by("id")));
        Page<Customer> pages = customerRepository.searchPage(organizationId, searchDto.keyword(), searchDto.active(), ordered);
        return PageResponse.from(pages.map(CustomerRes.CustomerDto::new));
    }

    // 출고처 이름·배송지 수정
    @Transactional
    public CustomerRes.CustomerDto update(Long organizationId, Long id, CustomerReq.UpdateDto req) {
        Customer customer = findCustomer(organizationId, id);
        customer.update(req.name(), req.address());
        return new CustomerRes.CustomerDto(customer);
    }

    // 출고처 사용 중지
    @Transactional
    public CustomerRes.CustomerDto deactivate(Long organizationId, Long id) {
        Customer customer = findCustomer(organizationId, id);
        customer.deactivate();
        return new CustomerRes.CustomerDto(customer);
    }

    // 출고처 다시 사용
    @Transactional
    public CustomerRes.CustomerDto activate(Long organizationId, Long id) {
        Customer customer = findCustomer(organizationId, id);
        customer.activate();
        return new CustomerRes.CustomerDto(customer);
    }

    // 같은 조직의 출고처 조회
    private Customer findCustomer(Long organizationId, Long id) {
        return customerRepository.findByIdAndOrganizationId(id, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "출고처를 찾을 수 없습니다."));
    }

    // 출고 요청 등록 때 쓰는 출고처 조회: 같은 조직의 활성 출고처만 허용
    public Customer getActiveCustomer(Long organizationId, Long customerId) {
        Customer customer = customerRepository.findByIdAndOrganizationId(customerId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "출고처를 찾을 수 없습니다."));
        if (!customer.isActive()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "사용 중지된 출고처입니다.");
        }
        return customer;
    }
}
