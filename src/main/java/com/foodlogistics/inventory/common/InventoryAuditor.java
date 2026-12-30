package com.foodlogistics.inventory.common;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.audit.AuditLogEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

// 재고·창고 기준정보 변경의 감사 로그 발행
@Component
@RequiredArgsConstructor
public class InventoryAuditor {

    private final ApplicationEventPublisher eventPublisher;

    public void record(Long organizationId, String action, String targetType, Long targetId, String summary) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();

        // 시연 데이터 생성처럼 로그인 사용자가 없는 작업 제외
        if (authentication == null || !(authentication.getPrincipal() instanceof JwtPrincipal principal)) {
            return;
        }

        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId, principal.userId(), action, targetType, targetId, summary));
    }
}
