package com.foodlogistics.returnquality.disposal;

import com.foodlogistics.account.user.User;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.account.organization.Organization;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Getter
@Entity
@Table(
        name = "inventory_disposal_request_tb",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_disposal_request_org_key",
                columnNames = {"organization_id", "request_key"}
        )
)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class InventoryDisposalRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 폐기 요청의 조직 범위를 구분한다.
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false)
    private Organization organization;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "inventory_balance_id", nullable = false)
    private InventoryBalance inventoryBalance;

    @Enumerated(EnumType.STRING)
    @Column(name = "request_source", nullable = false, length = 20)
    private InventoryDisposalRequestSource source;

    @Column(name = "request_key", nullable = false, length = 100)
    private String requestKey;

    @Column(name = "requested_quantity", nullable = false)
    private int requestedQuantity;

    @Column(name = "disposed_quantity", nullable = false)
    private int disposedQuantity;

    @Column(nullable = false, length = 1000)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private InventoryDisposalRequestStatus status;

    // 자동 요청이면 시스템이 만들기 때문에 요청 사용자는 없을 수 있다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "requested_by")
    private User requestedBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "decided_by")
    private User decidedBy;

    @Column(name = "rejection_reason", length = 1000)
    private String rejectionReason;

    @Column(name = "requested_at", nullable = false)
    private LocalDateTime requestedAt;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Version
    @Column(nullable = false)
    private Long version;

    private InventoryDisposalRequest(
            InventoryBalance inventoryBalance,
            InventoryDisposalRequestSource source,
            String requestKey,
            int requestedQuantity,
            String reason,
            User requestedBy,
            LocalDateTime requestedAt
    ) {
        this.inventoryBalance = inventoryBalance;
        this.organization = inventoryBalance.getInventoryLot()
                .getProduct()
                .getOrganization();
        this.source = source;
        this.requestKey = requestKey;
        this.requestedQuantity = requestedQuantity;
        this.disposedQuantity = 0;
        this.reason = reason;
        this.status = InventoryDisposalRequestStatus.PENDING_APPROVAL;
        this.requestedBy = requestedBy;
        this.requestedAt = requestedAt;
    }

    public static InventoryDisposalRequest create(
            InventoryBalance inventoryBalance,
            InventoryDisposalRequestSource source,
            String requestKey,
            int requestedQuantity,
            String reason,
            User requestedBy,
            LocalDateTime requestedAt
    ) {
        if (inventoryBalance == null || source == null || requestedAt == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "폐기 요청 정보는 필수입니다");
        }
        if (requestedQuantity <= 0) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "폐기 요청 수량은 1 이상이어야 합니다");
        }
        if (reason == null || reason.isBlank()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "폐기 사유는 필수입니다");
        }
        if (source == InventoryDisposalRequestSource.MANUAL && requestedBy == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "수동 요청자는 필수입니다");
        }
        if (requestKey == null || requestKey.isBlank() || requestKey.length() > 100) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "요청 키는 1~100자여야 합니다");
        }

        return new InventoryDisposalRequest(
                inventoryBalance,
                source,
                requestKey,
                requestedQuantity,
                reason,
                requestedBy,
                requestedAt
        );
    }

    public void approve(User approver, LocalDateTime decidedAt) {
        if (status != InventoryDisposalRequestStatus.PENDING_APPROVAL) {
            throw new ApiException(ErrorCode.INVALID_STATE, "승인 대기 중인 요청만 승인할 수 있습니다");
        }
        if (approver == null || decidedAt == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "승인자와 승인 시각은 필수입니다");
        }

        this.status = InventoryDisposalRequestStatus.APPROVED;
        this.decidedBy = approver;
        this.decidedAt = decidedAt;
    }

    public void reject(User approver, String rejectionReason, LocalDateTime decidedAt) {
        if (status != InventoryDisposalRequestStatus.PENDING_APPROVAL) {
            throw new ApiException(ErrorCode.INVALID_STATE, "승인 대기 중인 요청만 반려할 수 있습니다");
        }
        if (approver == null || decidedAt == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "처리자와 처리 시각은 필수입니다");
        }
        if (rejectionReason == null || rejectionReason.isBlank()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "반려 사유는 필수입니다");
        }

        this.status = InventoryDisposalRequestStatus.REJECTED;
        this.decidedBy = approver;
        this.rejectionReason = rejectionReason;
        this.decidedAt = decidedAt;
    }

    public void recordDisposal(int quantity, LocalDateTime disposedAt) {
        if (status != InventoryDisposalRequestStatus.APPROVED
                && status != InventoryDisposalRequestStatus.IN_PROGRESS) {
            throw new ApiException(ErrorCode.INVALID_STATE, "승인된 폐기 요청만 처리할 수 있습니다");
        }
        if (quantity <= 0 || disposedAt == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "폐기 수량과 처리 시각을 확인해 주세요");
        }
        if (disposedQuantity + quantity > requestedQuantity) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "요청 수량을 초과해 폐기할 수 없습니다");
        }

        this.disposedQuantity += quantity;
        if (disposedQuantity == requestedQuantity) {
            this.status = InventoryDisposalRequestStatus.COMPLETED;
            this.completedAt = disposedAt;
        } else {
            this.status = InventoryDisposalRequestStatus.IN_PROGRESS;
        }
    }
}