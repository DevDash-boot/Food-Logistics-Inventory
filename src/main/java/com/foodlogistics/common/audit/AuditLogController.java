package com.foodlogistics.common.audit;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.common.response.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import com.foodlogistics.common.web.AllowedSort;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;



@RestController
@RequiredArgsConstructor
@RequestMapping("/api/audit-logs")
public class AuditLogController {

    private final AuditLogService auditLogService;

    @GetMapping
    public ResponseEntity<ApiResponse<PageResponse<AuditLogRes>>> search(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(required = false) String targetType,
            @RequestParam(required = false) Long targetId,
            @ParameterObject @AllowedSort({"createdAt", "id", "action", "targetType"}) Pageable pageable
            ) {
        PageResponse<AuditLogRes> result =
                auditLogService.searchByOrganization(
                        principal.organizationId(),
                        targetType,
                        targetId,
                        pageable
                );

        return ApiResponse.ok(result);
    }

}
