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

import java.time.Clock;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuditLogService {

    private final AuditLogRepository auditLogRepository;
    private final UserRepository userRepository;
    private final Clock clock;

    public PageResponse<AuditLogRes> searchByOrganization(
            Long organizationId, String targetType, Long targetId, Pageable pageable) {
        String type = targetType == null || targetType.isBlank() ? null : targetType;
        // 대상 ID 단독 조회 차단
        if (targetId != null && type == null) {
            throw new ApiException(ErrorCode.INVALID_REQUEST, "targetId는 targetType과 함께 보내야 합니다");
        }
        // 정렬 미지정 시 최신순
        Pageable effectivePageable = pageable.getSort().isUnsorted()
                ? PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                        Sort.by(Sort.Direction.DESC, "createdAt", "id"))
                : pageable;
        return PageResponse.from(
                auditLogRepository
                        .searchByTargetFilter(organizationId, type, targetId, effectivePageable)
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
                LocalDateTime.now(clock)
        );

        auditLogRepository.save(auditLog);
    }
}
