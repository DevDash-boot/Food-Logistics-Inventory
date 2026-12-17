package com.foodlogistics.assistant;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Path;
import java.util.List;

@Slf4j
@RestController
@RequiredArgsConstructor
@ConditionalOnProperty(name = "wms.assistant.enabled", havingValue = "true")
public class AssistantController {
    private final AssistantService assistantService;
    private final ObjectProvider<AssistantRagConfig> ragConfig;
    private final Environment environment;

    // 지시나 질문을 받아 AI의 변경안 또는 답변을 돌려준다
    @PostMapping("/api/assistant/messages")
    public ResponseEntity<ApiResponse<AssistantRes.MessageDto>> message(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody AssistantReq.MessageDto messageDto) {
        AssistantRes.MessageDto res = assistantService.ask(principal.userId(), principal.organizationId(), messageDto);
        return ApiResponse.ok(res);
    }

    // 검색 대상 문서 목록. RAG가 꺼져 있으면 빈 목록
    @GetMapping("/api/assistant/sources")
    public ResponseEntity<ApiResponse<List<String>>> sources() {
        if (ragConfig.getIfAvailable() == null) {
            return ApiResponse.ok(List.of());
        }
        List<String> names = AssistantRagConfig.FILES.stream()
                .map(path -> Path.of(path).getFileName().toString())
                .toList();
        return ApiResponse.ok(names);
    }

    // 문서 다시 읽기. 저장한 조각 수를 돌려준다
    @PostMapping("/api/assistant/index/reload")
    public ResponseEntity<ApiResponse<Integer>> reload(@AuthenticationPrincipal JwtPrincipal principal) {
        boolean admin = principal.authorities().stream()
                .anyMatch(a -> "ROLE_ORG_ADMIN".equals(a.getAuthority()));
        if (environment.acceptsProfiles(Profiles.of("prod")) || !admin) {
            throw new ApiException(ErrorCode.FORBIDDEN);
        }
        AssistantRagConfig rag = ragConfig.getIfAvailable();
        if (rag == null) {
            throw new ApiException(ErrorCode.INVALID_STATE, "문서 검색이 꺼져 있습니다.");
        }
        try {
            return ApiResponse.ok(rag.reload());
        } catch (Exception e) {
            log.error("문서 재색인 실패", e);
            throw new ApiException(ErrorCode.AI_UNAVAILABLE);
        }
    }
}
