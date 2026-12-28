package com.foodlogistics.returnquality.disposal;

import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryChangeService;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.subscription.billing.SubscriptionAccessService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.time.ZoneId;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InventoryDisposalRequestService {

    private static final List<InventoryDisposalRequestStatus> ACTIVE_STATUSES = List.of(
            InventoryDisposalRequestStatus.PENDING_APPROVAL,
            InventoryDisposalRequestStatus.APPROVED,
            InventoryDisposalRequestStatus.IN_PROGRESS
    );

    private final InventoryDisposalRequestRepository requestRepository;
    private final InventoryChangeService inventoryChangeService;
    private final UserRepository userRepository;
    private final EntityManager entityManager;
    private final ApplicationEventPublisher eventPublisher;
    private final SubscriptionAccessService subscriptionAccessService;

    public PageResponse<InventoryDisposalRequestRes> search(
            Long organizationId,
            InventoryDisposalRequestStatus status,
            Pageable pageable
    ) {
        return PageResponse.from(
                requestRepository.findAllByOrganizationId(organizationId, status, pageable)
                        .map(InventoryDisposalRequestRes::from)
        );
    }

    public InventoryDisposalRequestRes detail(Long organizationId, Long requestId) {
        InventoryDisposalRequest request =
                requestRepository.findByIdAndOrganizationId(requestId, organizationId)
                        .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        return InventoryDisposalRequestRes.from(request);
    }


    @Transactional
    public InventoryDisposalRequest createRequest(
            Long organizationId,
            Long userId,
            Long inventoryBalanceId,
            String requestKey,
            int quantity,
            String reason,
            InventoryDisposalRequestSource source
    ) {
        // 수동 요청에만 구독 검사를 적용한다.
        // 스케줄러의 자동 폐기 요청은 계속 처리한다.
        if (source == InventoryDisposalRequestSource.MANUAL) {
            subscriptionAccessService.beginBusinessMutation(organizationId);
        }

        InventoryBalance balance = findExpiredBalanceForUpdate(
                organizationId,
                inventoryBalanceId
        );

        if (quantity <= 0 || quantity > balance.getAvailableQuantity()) {
            throw new ApiException(
                    ErrorCode.INVALID_STATE,
                    "요청 수량은 현재 가용 재고 수량 이하여야 합니다"
            );
        }

        if (requestRepository.existsByOrganization_IdAndRequestKey(
                organizationId, requestKey
        )) {
            throw new ApiException(ErrorCode.DUPLICATE_REQUEST);
        }

        if (requestRepository.existsByInventoryBalance_IdAndStatusIn(
                inventoryBalanceId,
                ACTIVE_STATUSES
        )) {
            throw new ApiException(ErrorCode.DUPLICATE_REQUEST, "이미 처리 중인 폐기 요청이 있습니다");
        }

        User requester = userId == null ? null : findUserInOrganization(organizationId, userId);

        InventoryDisposalRequest request = InventoryDisposalRequest.create(
                balance,
                source,
                requestKey,
                quantity,
                reason,
                requester,
                LocalDateTime.now(ZoneId.of("Asia/Seoul"))
        );
        InventoryDisposalRequest saved = requestRepository.save(request);

        // 자동 요청에는 로그인 사용자가 없으므로 감사 로그를 사용자 요청에만 기록한다.
        if (requester != null) {
            publishAudit(
                    organizationId,
                    requester.getId(),
                    "INVENTORY_DISPOSAL_REQUESTED",
                    saved.getId(),
                    "만료 LOT 폐기 요청 수량: " + quantity
            );
        }

        return saved;
    }

    @Transactional
    public InventoryDisposalRequest approve(Long organizationId, Long userId, Long requestId) {
        subscriptionAccessService.beginBusinessMutation(organizationId);
        InventoryDisposalRequest request = findRequestForUpdate(organizationId, requestId);
        User approver = findUserInOrganization(organizationId, userId);
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Seoul"));

        request.approve(approver, now);

        inventoryChangeService.quarantineExpiredInventory(
                organizationId,
                request.getInventoryBalance().getId(),
                request.getRequestedQuantity(),
                request.getId(),
                userId
        );

        publishAudit(
                organizationId,
                userId,
                "INVENTORY_DISPOSAL_APPROVED",
                request.getId(),
                "만료 LOT 폐기 요청 승인 수량: " + request.getRequestedQuantity()
        );

        return request;
    }

    @Transactional
    public InventoryDisposalRequest reject(
            Long organizationId,
            Long userId,
            Long requestId,
            String rejectionReason
    ) {
        subscriptionAccessService.beginBusinessMutation(organizationId);
        InventoryDisposalRequest request = findRequestForUpdate(organizationId, requestId);
        User approver = findUserInOrganization(organizationId, userId);

        request.reject(approver, rejectionReason, LocalDateTime.now(ZoneId.of("Asia/Seoul")));
        publishAudit(
                organizationId,
                userId,
                "INVENTORY_DISPOSAL_REJECTED",
                request.getId(),
                "만료 LOT 폐기 요청 반려"
        );

        return request;
    }

    @Transactional
    public InventoryDisposalRequest process(
            Long organizationId,
            Long userId,
            Long requestId,
            int quantity
    ) {
        subscriptionAccessService.beginBusinessMutation(organizationId);
        InventoryDisposalRequest request = findRequestForUpdate(organizationId, requestId);
        User processor = findUserInOrganization(organizationId, userId);

        request.recordDisposal(quantity, LocalDateTime.now(ZoneId.of("Asia/Seoul")));

        inventoryChangeService.disposeExpiredInventory(
                organizationId,
                request.getInventoryBalance().getId(),
                quantity,
                request.getId(),
                userId
        );

        publishAudit(
                organizationId,
                processor.getId(),
                "INVENTORY_DISPOSAL_PROCESSED",
                request.getId(),
                "만료 LOT 실제 폐기 수량: " + quantity
        );

        return request;
    }

    private InventoryDisposalRequest findRequestForUpdate(Long organizationId, Long requestId) {
        return requestRepository.findForUpdateByIdAndOrganizationId(requestId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
    }

    private InventoryBalance findExpiredBalanceForUpdate(
            Long organizationId,
            Long inventoryBalanceId
    ) {
        if (inventoryBalanceId == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "재고 ID는 필수입니다");
        }

        InventoryBalance balance = entityManager.find(
                InventoryBalance.class,
                inventoryBalanceId,
                LockModeType.PESSIMISTIC_WRITE
        );
        if (balance == null
                || !organizationId.equals(
                balance.getInventoryLot().getProduct().getOrganization().getId())
                || !organizationId.equals(
                balance.getStorageLocation().getWarehouse().getOrganization().getId())) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }

        if (!balance.getInventoryLot().getExpirationDate().isBefore(LocalDate.now(ZoneId.of("Asia/Seoul")))) {
            throw new ApiException(ErrorCode.INVALID_STATE, "만료된 LOT만 폐기 요청할 수 있습니다");
        }

        return balance;
    }

    private User findUserInOrganization(Long organizationId, Long userId) {
        return userRepository.findById(userId)
                .filter(user -> user.getOrganization() != null
                        && organizationId.equals(user.getOrganization().getId()))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
    }

    private void publishAudit(
            Long organizationId,
            Long userId,
            String action,
            Long requestId,
            String summary
    ) {
        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                action,
                "InventoryDisposalRequest",
                requestId,
                summary
        ));
    }
}