package com.foodlogistics.common.audit;

import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class AuditLogEventListener {

    private final AuditLogService auditLogService;

    @EventListener
    public void handle(AuditLogEvent event) {
        auditLogService.record(
                event.organizationId(),
                event.userId(),
                event.action(),
                event.targetType(),
                event.targetId(),
                event.changeSummary()
        );
    }
}