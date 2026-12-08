package com.foodlogistics.outbound.customer;

import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.common.response.PageResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class CustomerController {
    private final CustomerService customerService;

    // todo - 임시 조직 id (OutboundOrderController와 같이 로그인 사용자 조직으로 바꿀 때 함께 바꾼다)
    private final Long TEMP_ORG_ID = 1L;

    // 출고처 등록
    @PostMapping("/api/customers")
    public ResponseEntity<ApiResponse<CustomerRes.CustomerDto>> create(
            @Valid @RequestBody CustomerReq.CreateDto createDto) {
        CustomerRes.CustomerDto res = customerService.create(TEMP_ORG_ID, createDto);
        return ApiResponse.created(res);
    }

    // 출고처 검색·목록
    @GetMapping("/api/customers")
    public ResponseEntity<ApiResponse<PageResponse<CustomerRes.CustomerDto>>> search(
            @ParameterObject @ModelAttribute CustomerReq.SearchDto searchDto,
            @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        PageResponse<CustomerRes.CustomerDto> res = customerService.search(TEMP_ORG_ID, searchDto, pageable);
        return ApiResponse.ok(res);
    }
}
