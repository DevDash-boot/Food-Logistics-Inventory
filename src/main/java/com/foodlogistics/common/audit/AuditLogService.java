package com.foodlogistics.common.audit;

import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuditLogService {

    private final AuditLogRepository auditLogRepository;
    private final UserRepository userRepository;

    public PageResponse<AuditLogRes> searchByOrganization(Long organizationId, Pageable pageable) {
        return PageResponse.from(
                auditLogRepository
                        .searchByOrganization(organizationId, pageable)
                        .map(AuditLogRes::new));
    }

    @Transactional
    public void record(
            Long organizationId,
            Long userId,
            String action,
            String targetType,
            Long targetId,
            String changeSummary
    ) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND_USER));

        if (!user.getOrganization().getId().equals(organizationId)) {
            throw new ApiException(ErrorCode.FORBIDDEN);
        }

        AuditLog auditLog = AuditLog.create(
                user.getOrganization(),
                user,
                action,
                targetType,
                targetId,
                changeSummary,
                LocalDateTime.now()
        );

        auditLogRepository.save(auditLog);
    }
}
