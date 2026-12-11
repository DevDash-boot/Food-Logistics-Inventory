package com.foodlogistics.common.audit;

public record AuditLogEvent(
        Long organizationId,
        Long userId,
        String action,
        String targetType,
        Long targetId,
        String changeSummary
) {
}