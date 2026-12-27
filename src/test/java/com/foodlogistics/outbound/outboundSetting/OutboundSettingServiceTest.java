package com.foodlogistics.outbound.outboundSetting;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Clock;
import java.time.LocalTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

// 처음 저장이 겹칠 때의 응답
class OutboundSettingServiceTest {

    private final OutboundSettingRepository repository = mock(OutboundSettingRepository.class);
    private final OrganizationRepository organizationRepository = mock(OrganizationRepository.class);
    private final OutboundSettingService service = new OutboundSettingService(
            repository, organizationRepository, mock(ApplicationEventPublisher.class), Clock.systemUTC());

    @Test
    void 처음_저장이_겹치면_409로_바꾼다() {
        given(repository.findByOrganizationId(1L)).willReturn(Optional.empty());
        given(organizationRepository.findById(1L)).willReturn(Optional.of(mock(Organization.class)));
        given(repository.saveAndFlush(any())).willThrow(new DataIntegrityViolationException("unique"));

        assertThatThrownBy(() -> service.changeCutoff(1L, 1L, LocalTime.of(15, 0)))
                .isInstanceOf(ApiException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_STATE);
    }
}
