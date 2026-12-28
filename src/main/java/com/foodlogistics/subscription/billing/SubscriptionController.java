package com.foodlogistics.subscription.billing;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/subscriptions")
public class SubscriptionController {

    private final SubscriptionService subscriptionService;

    @PostMapping
    public ResponseEntity<ApiResponse<SubscriptionRes>> subscribe(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody SubscriptionReq request
            ) {
        SubscriptionRes result = subscriptionService.subscribe(
                principal.organizationId(),
                principal.userId(),
                request
        );
        return ApiResponse.created(result);
    }

    @GetMapping("/current")
    public ResponseEntity<ApiResponse<SubscriptionRes>> findCurrent(@AuthenticationPrincipal JwtPrincipal principal) {
        SubscriptionRes result = subscriptionService.findCurrent(principal.organizationId());
        return ApiResponse.ok(result);
    }

    @PostMapping("/{subscriptionId}/cancel")
    public ResponseEntity<ApiResponse<SubscriptionRes>> cancel(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long subscriptionId
    ) {
        return ApiResponse.ok(subscriptionService.cancel(subscriptionId, principal.organizationId(), principal.userId()));
    }

    @PostMapping("/{subscriptionId}/resume")
    public ResponseEntity<ApiResponse<SubscriptionRes>> resume(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long subscriptionId
    ) {
        SubscriptionRes result = subscriptionService.resume(
                subscriptionId,
                principal.organizationId(),
                principal.userId()
        );
        return ApiResponse.ok(result);
    }

    @PatchMapping("/{subscriptionId}/billing-key")
    public ResponseEntity<ApiResponse<SubscriptionRes>> changeBillingKey(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long subscriptionId,
            @Valid @RequestBody ChangeBillingKeyReq request
    ) {
        SubscriptionRes result = subscriptionService.changeBillingKey(
                subscriptionId,
                principal.organizationId(),
                principal.userId(),
                request.billingKey()
        );

        return ApiResponse.ok(result);
    }
}
