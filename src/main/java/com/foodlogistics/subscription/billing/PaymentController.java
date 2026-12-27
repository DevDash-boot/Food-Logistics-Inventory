package com.foodlogistics.subscription.billing;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.subscription.portone.PortOneWebhookPayload;
import com.foodlogistics.subscription.portone.PortOneWebhookVerifier;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import com.foodlogistics.common.web.AllowedSort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.core.JacksonException;


@RestController
@RequiredArgsConstructor
@RequestMapping("/api/payments")
public class PaymentController {

    private final PaymentService paymentService;
    private final PortOneWebhookVerifier portOneWebhookVerifier;
    private final PaymentWebhookService paymentWebhookService;
    private final ObjectMapper objectMapper;
    private final PaymentRefundService paymentRefundService;

    @GetMapping
    public ResponseEntity<ApiResponse<PageResponse<PaymentRes>>> search(
            @AuthenticationPrincipal JwtPrincipal principal,
            @ParameterObject @AllowedSort({"id", "paidAt", "amount", "status"}) Pageable pageable
    ) {
        PageResponse<PaymentRes> result = paymentService.searchByOrganization(
                principal.organizationId(), pageable
        );
        return ApiResponse.ok(result);
    }

    @PostMapping("/{paymentId}/refund")
    public ResponseEntity<ApiResponse<PaymentRes>> refund(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long paymentId,
            @Valid @RequestBody RefundReq request
    ) {
        PaymentRes result = paymentRefundService.refund(paymentId, principal.organizationId(), principal.userId(), request.reason());
        return ApiResponse.ok(result);
    }

    @PostMapping("/webhook")
    public ResponseEntity<ApiResponse<Void>> receiveWebhook(
            @RequestBody String rawBody,
            @RequestHeader HttpHeaders headers
    ) {
        if (!portOneWebhookVerifier.verify(rawBody, headers)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "웹훅 서명 검증에 실패했습니다");
        }
        PortOneWebhookPayload payload;
        try {
            payload = objectMapper.readValue(rawBody, PortOneWebhookPayload.class);
        } catch (JacksonException e) {
            throw new ApiException(ErrorCode.INVALID_REQUEST, "웹훅 본문 형식이 올바르지 않습니다");
        }
        paymentWebhookService.process(headers.getFirst("webhook-id"), payload);
        return ApiResponse.ok();
    }
}
