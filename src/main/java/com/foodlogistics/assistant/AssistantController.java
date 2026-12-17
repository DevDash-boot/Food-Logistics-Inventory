package com.foodlogistics.assistant;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@ConditionalOnProperty(name = "wms.assistant.enabled", havingValue = "true")
public class AssistantController {
    private final AssistantService assistantService;

    @PostMapping("/api/assistant/messages")
    public ResponseEntity<ApiResponse<AssistantRes.MessageDto>> message(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody AssistantReq.MessageDto messageDto) {
        AssistantRes.MessageDto res = assistantService.ask(principal.userId(), messageDto);
        return ApiResponse.ok(res);
    }
}
