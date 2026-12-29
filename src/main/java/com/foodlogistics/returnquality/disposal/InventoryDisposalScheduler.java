package com.foodlogistics.returnquality.disposal;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class InventoryDisposalScheduler {

    private static final int BATCH_SIZE = 100;

    private static final List<InventoryDisposalRequestStatus> ACTIVE_STATUSES =
            List.of(
                    InventoryDisposalRequestStatus.PENDING_APPROVAL,
                    InventoryDisposalRequestStatus.APPROVED,
                    InventoryDisposalRequestStatus.IN_PROGRESS
            );

    private final InventoryDisposalRequestRepository inventoryDisposalRequestRepository;
    private final InventoryDisposalRequestService inventoryDisposalRequestService;
    private final Clock clock;

    // 매일 오전 2시 만료 재고를 확인한다.
    @Scheduled(
            cron = "${inventory.disposal.scheduler-cron:0 0 2 * * *}",
            zone = "Asia/Seoul"
    )
    public void createExpiredDisposalRequests() {
        LocalDate today = LocalDate.now(clock);
        long afterId = 0L;

        while (true) {
            var candidates = inventoryDisposalRequestRepository.findExpiredCandidates(
                    today,
                    afterId,
                    ACTIVE_STATUSES,
                    PageRequest.of(0, BATCH_SIZE)
            );

            if (candidates.isEmpty()) {
                return;
            }

            for (var candidate : candidates) {
                afterId = candidate.getBalanceId();

                // 같은 재고 버전은 같은 요청 키를 사용한다.
                String requestKey = "AUTO-EXP-"
                        + candidate.getBalanceId()
                        + "-"
                        + candidate.getBalanceVersion();

                if (inventoryDisposalRequestRepository
                        .existsByOrganization_IdAndRequestKey(
                                candidate.getOrganizationId(), requestKey
                        )) {
                    continue;
                }

                try {
                    inventoryDisposalRequestService.createRequest(
                            candidate.getOrganizationId(),
                            null,
                            candidate.getBalanceId(),
                            requestKey,
                            candidate.getQuantity(),
                            "유통기한 만료에 따른 자동 폐기 요청",
                            InventoryDisposalRequestSource.SCHEDULED
                    );
                } catch (RuntimeException e) {
                    log.warn(
                            "만료 재고 폐기 요청 생성 실패. balanceId={}",
                            candidate.getBalanceId(),
                            e
                    );
                }
            }
        }
    }

}
