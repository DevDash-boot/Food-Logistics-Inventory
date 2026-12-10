package com.foodlogistics.common.audit;

import java.time.LocalDateTime;

public record AuditLogRes(
        Long id,
        Long userId,
        String username,
        String action,
        String targetType,
        Long targetId,
        String changeSummary,
        LocalDateTime createdAt) {

    public AuditLogRes(AuditLog auditLog) {
        this(
                auditLog.getId(),
                auditLog.getUser().getId(),
                auditLog.getUser().getName(),
                auditLog.getAction(),
                auditLog.getTargetType(),
                auditLog.getTargetId(),
                auditLog.getChangeSummary(),
                auditLog.getCreatedAt()
        );
    }
}
