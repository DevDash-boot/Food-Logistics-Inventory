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
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuditLogService {

    private final AuditLogRepository auditLogRepository;
    private final UserRepository userRepository;

    public PageResponse<AuditLogRes> searchByOrganization(
            Long organizationId,
            Pageable pageable
    ) {
        // 정렬을 지정하지 않으면 최신 로그부터 조회한다.
        Pageable effectivePageable = pageable.getSort().isUnsorted()
                ? PageRequest.of(
                pageable.getPageNumber(),
                pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "createdAt", "id")
        )
                : pageable;

        return PageResponse.from(
                auditLogRepository
                        .searchByOrganization(organizationId, effectivePageable)
                        .map(AuditLogRes::new)
        );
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
