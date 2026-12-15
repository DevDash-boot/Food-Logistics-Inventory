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
}
