package com.foodlogistics.subscription.billing;

import com.foodlogistics.account.user.User;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@Entity
@Table(name = "payment_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "subscription_id", nullable = false)
    private Subscription subscription;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "created_by_user_id", nullable = false)
    private User createdBy;

    @Column(name = "payment_id", nullable = false, unique = true, length = 100)
    private String paymentId;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(name = "refunded_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal refundedAmount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentStatus status;

    private String failureReason;

    private LocalDateTime paidAt;

    private LocalDateTime refundedAt;

    @Column(name = "refund_reason", length = 255)
    private String refundReason;

    @Column(name = "refund_requested_by")
    private Long refundRequestedBy;

    @Column(name = "refund_requested_at")
    private LocalDateTime refundRequestedAt;

    private Payment(Subscription subscription, User createdBy, String paymentId, BigDecimal amount) {
        this.subscription = subscription;
        this.createdBy = createdBy;
        this.paymentId = paymentId;
        this.amount = amount;
        this.refundedAmount = BigDecimal.ZERO;
        this.status = PaymentStatus.READY;
    }

    public static Payment create(Subscription subscription, User createdBy, String paymentId, BigDecimal amount) {
        if (subscription == null || createdBy == null) {
            throw new IllegalArgumentException("구독 정보와 결제 신청 사용자는 필수입니다");
        }
        if (paymentId == null || paymentId.isBlank()) {
            throw new IllegalArgumentException("결제 ID는 필수입니다");
        }
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("결제 금액은 0보다 커야 합니다");
        }
        return new Payment(subscription, createdBy, paymentId, amount);
    }

    public void markPaid(BigDecimal verifiedAmount, LocalDateTime paidAt) {
        if (status != PaymentStatus.READY) {
            throw new IllegalStateException("결제 대기 상태인 건만 결제 완료할 수 있습니다");
        }
        if (verifiedAmount == null || amount.compareTo(verifiedAmount) != 0) {
            throw new IllegalArgumentException("검증된 결제 금액이 요청 금액과 일치하지 않습니다");
        }
        if (paidAt == null) {
            throw new IllegalArgumentException("결제 시각은 필수입니다");
        }

        this.status = PaymentStatus.PAID;
        this.paidAt = paidAt;
    }

    public void markFailed(String failureReason) {
        if (status != PaymentStatus.READY) {
            throw new IllegalStateException("결제 대기 상태인 건만 실패 처리할 수 있습니다");
        }

        this.status = PaymentStatus.FAILED;
        this.failureReason = failureReason;
    }

    public void markRefundPending() {
        if (status != PaymentStatus.PAID) {
            throw new IllegalStateException("결제 완료 상태인 건만 환불 요청할 수 있습니다");
        }

        this.status = PaymentStatus.REFUND_PENDING;
    }

    // 환불 요청 정보를 저장해 외부 호출 실패 후에도 같은 요청을 확인한다.
    public void requestRefund(String reason, Long userId, LocalDateTime requestedAt) {
        if (reason == null || reason.isBlank() || reason.length() > 255
                || userId == null || requestedAt == null) {
            throw new IllegalArgumentException("환불 요청 정보가 올바르지 않습니다");
        }

        markRefundPending();
        this.refundReason = reason;
        this.refundRequestedBy = userId;
        this.refundRequestedAt = requestedAt;
    }

    // 취소 실패가 확정된 환불 요청의 철회
    public void revertRefundRequest() {
        if (status != PaymentStatus.REFUND_PENDING) {
            throw new IllegalStateException("환불 대기 상태인 건만 되돌릴 수 있습니다");
        }
        this.status = PaymentStatus.PAID;
        this.refundReason = null;
        this.refundRequestedBy = null;
        this.refundRequestedAt = null;
    }

    public void markRefunded(LocalDateTime refundedAt) {
        if (status != PaymentStatus.PAID && status != PaymentStatus.REFUND_PENDING) {
            throw new IllegalStateException("결제 완료 또는 환불 대기 상태인 건만 환불 완료할 수 있습니다");
        }
        if (refundedAt == null) {
            throw new IllegalArgumentException("환불 시각은 필수입니다");
        }

        this.refundedAmount = this.amount;
        this.refundedAt = refundedAt;
        this.status = PaymentStatus.REFUNDED;
    }
}
