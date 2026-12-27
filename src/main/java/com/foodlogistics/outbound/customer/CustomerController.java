package com.foodlogistics.outbound.customer;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.common.web.AllowedSort;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class CustomerController {
    private final CustomerService customerService;

    // 출고처 등록
    @PostMapping("/api/customers")
    public ResponseEntity<ApiResponse<CustomerRes.CustomerDto>> create(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody CustomerReq.CreateDto createDto) {
        CustomerRes.CustomerDto res = customerService.create(principal.organizationId(), principal.userId(), createDto);
        return ApiResponse.created(res);
    }

    // 출고처 수정
    @PatchMapping("/api/customers/{id}")
    public ResponseEntity<ApiResponse<CustomerRes.CustomerDto>> update(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody CustomerReq.UpdateDto updateDto) {
        CustomerRes.CustomerDto res = customerService.update(principal.organizationId(), principal.userId(), id, updateDto);
        return ApiResponse.ok(res);
    }

    // 출고처 사용 중지
    @PostMapping("/api/customers/{id}/deactivate")
    public ResponseEntity<ApiResponse<CustomerRes.CustomerDto>> deactivate(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id) {
        CustomerRes.CustomerDto res = customerService.deactivate(principal.organizationId(), principal.userId(), id);
        return ApiResponse.ok(res);
    }

    // 출고처 다시 사용
    @PostMapping("/api/customers/{id}/activate")
    public ResponseEntity<ApiResponse<CustomerRes.CustomerDto>> activate(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id) {
        CustomerRes.CustomerDto res = customerService.activate(principal.organizationId(), principal.userId(), id);
        return ApiResponse.ok(res);
    }

    // 출고처 검색·목록
    @GetMapping("/api/customers")
    public ResponseEntity<ApiResponse<PageResponse<CustomerRes.CustomerDto>>> search(
            @AuthenticationPrincipal JwtPrincipal principal,
            @ParameterObject @ModelAttribute CustomerReq.SearchDto searchDto,
            @ParameterObject @AllowedSort({"name", "code", "id"}) Pageable pageable) {
        PageResponse<CustomerRes.CustomerDto> res = customerService.search(principal.organizationId(), searchDto, pageable);
        return ApiResponse.ok(res);
    }
}
