package com.foodlogistics.outbound.outboundSetting;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.LocalTime;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OutboundSettingService {
    private final OutboundSettingRepository outboundSettingRepository;
    private final OrganizationRepository organizationRepository;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final Clock outboundClock;
    // 식품 물류 WMS는 10:00 ~ 14:00 에 보통 출고 마감한다(신선 식품이 있어서)
    private static final LocalTime DEFAULT_CUTOFF = LocalTime.of(14,0);

    // 마감 시각 조회
    public OutboundSettingRes.SettingDto getCutoff(Long organizationId){
        LocalTime cutoffTime = outboundSettingRepository.findByOrganizationId(organizationId)
                .map(OutboundSetting::getCutoffTime)
                .orElse(DEFAULT_CUTOFF);
        return new OutboundSettingRes.SettingDto(cutoffTime);
    }

    // 마감 시각 변경
    @Transactional
    public OutboundSettingRes.SettingDto changeCutoff(Long organizationId, Long userId, LocalTime cutoffTime){
        if (organizationId == null) {
            throw new ApiException(ErrorCode.FORBIDDEN, "소속 조직이 없어 변경할 수 없습니다.");
        }
        LocalDateTime now = LocalDateTime.now(outboundClock);
        OutboundSetting outboundSetting = outboundSettingRepository.findByOrganizationId(organizationId).orElse(null);
        LocalTime previous = outboundSetting == null ? DEFAULT_CUTOFF : outboundSetting.getCutoffTime();

        if (outboundSetting == null) {
            Organization organization = organizationRepository.findById(organizationId)
                    .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "조직을 찾을 수 없습니다."));
            outboundSetting = OutboundSetting.create(organization, cutoffTime, userId, now);
        } else {
            outboundSetting.changeCutoff(cutoffTime, userId, now);
        }
        try {
            outboundSettingRepository.saveAndFlush(outboundSetting);
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(ErrorCode.INVALID_STATE, "다른 요청이 먼저 저장했습니다. 다시 시도해 주세요.");
        }
        applicationEventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "OUTBOUND_CUTOFF_CHANGED",
                "OutboundSetting",
                outboundSetting.getId(),
                "마감 시각: " + previous + " -> " + cutoffTime
        ));
        return new OutboundSettingRes.SettingDto(cutoffTime);
    }
}