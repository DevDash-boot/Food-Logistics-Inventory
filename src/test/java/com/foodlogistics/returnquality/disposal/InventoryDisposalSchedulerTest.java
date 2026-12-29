package com.foodlogistics.returnquality.disposal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InventoryDisposalSchedulerTest {

    @Mock
    private InventoryDisposalRequestRepository repository;

    @Mock
    private InventoryDisposalRequestService service;

    @Spy
    private Clock clock = Clock.systemDefaultZone();

    @InjectMocks
    private InventoryDisposalScheduler scheduler;

    // 만료 재고 조회 결과를 테스트용으로 구성한다.
    private record Candidate(
            Long balanceId,
            Long organizationId,
            Long balanceVersion,
            Integer quantity
    ) implements InventoryDisposalRequestRepository.ExpiredBalanceCandidate {

        @Override
        public Long getBalanceId() {
            return balanceId;
        }

        @Override
        public Long getOrganizationId() {
            return organizationId;
        }

        @Override
        public Long getBalanceVersion() {
            return balanceVersion;
        }

        @Override
        public Integer getQuantity() {
            return quantity;
        }
    }

    @Test
    void 만료재고에_자동폐기요청을_생성한다() {
        var candidate = new Candidate(10L, 1L, 3L, 5);

        when(repository.findExpiredCandidates(
                any(LocalDate.class), eq(0L), anyList(), any()
        )).thenReturn(List.of(candidate));

        when(repository.findExpiredCandidates(
                any(LocalDate.class), eq(10L), anyList(), any()
        )).thenReturn(List.of());

        scheduler.createExpiredDisposalRequests();

        verify(service).createRequest(
                1L,
                null,
                10L,
                "AUTO-EXP-10-3",
                5,
                "유통기한 만료에 따른 자동 폐기 요청",
                InventoryDisposalRequestSource.SCHEDULED
        );
    }

    @Test
    void 동일한_요청키가_있으면_생성을_건너뛴다() {
        var candidate = new Candidate(10L, 1L, 3L, 5);

        when(repository.findExpiredCandidates(
                any(LocalDate.class), eq(0L), anyList(), any()
        )).thenReturn(List.of(candidate));

        when(repository.findExpiredCandidates(
                any(LocalDate.class), eq(10L), anyList(), any()
        )).thenReturn(List.of());

        when(repository.existsByOrganization_IdAndRequestKey(
                1L, "AUTO-EXP-10-3"
        )).thenReturn(true);

        scheduler.createExpiredDisposalRequests();

        verifyNoInteractions(service);
    }

    @Test
    void 만료재고가_없으면_요청을_생성하지_않는다() {
        when(repository.findExpiredCandidates(
                any(LocalDate.class), eq(0L), anyList(), any()
        )).thenReturn(List.of());

        scheduler.createExpiredDisposalRequests();

        verifyNoInteractions(service);
    }

    @Test
    void 한_요청이_실패해도_다음_요청을_처리한다() {
        var first = new Candidate(10L, 1L, 3L, 5);
        var second = new Candidate(20L, 2L, 4L, 8);

        when(repository.findExpiredCandidates(
                any(LocalDate.class), eq(0L), anyList(), any()
        )).thenReturn(List.of(first, second));

        when(repository.findExpiredCandidates(
                any(LocalDate.class), eq(20L), anyList(), any()
        )).thenReturn(List.of());

        doThrow(new IllegalStateException("요청 생성 실패"))
                .when(service).createRequest(
                        eq(1L), isNull(), eq(10L),
                        eq("AUTO-EXP-10-3"), eq(5), anyString(),
                        eq(InventoryDisposalRequestSource.SCHEDULED)
                );

        scheduler.createExpiredDisposalRequests();

        verify(service).createRequest(
                eq(2L), isNull(), eq(20L),
                eq("AUTO-EXP-20-4"), eq(8), anyString(),
                eq(InventoryDisposalRequestSource.SCHEDULED)
        );
    }
}