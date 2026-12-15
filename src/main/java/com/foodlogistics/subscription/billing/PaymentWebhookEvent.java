package com.foodlogistics.subscription.billing;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Getter
@Entity
@Table(name = "payment_webhook_event_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PaymentWebhookEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false, unique = true, length = 100)
    private String eventId;

    @Column(name = "event_type", nullable = false, length = 100)
    private String eventType;

    @Column(name = "payment_id", length = 100)
    private String paymentId;

    @Column(name = "processed_at", nullable = false)
    private LocalDateTime processedAt;

    private PaymentWebhookEvent(
            String eventId,
            String eventType,
            String paymentId,
            LocalDateTime processedAt
    ) {
        this.eventId = eventId;
        this.eventType = eventType;
        this.paymentId = paymentId;
        this.processedAt = processedAt;
    }

    public static PaymentWebhookEvent create(
            String eventId,
            String eventType,
            String paymentId,
            LocalDateTime processedAt
    ) {
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("웹훅 이벤트 ID는 필수입니다");
        }
        if (eventType == null || eventType.isBlank()) {
            throw new IllegalArgumentException("웹훅 이벤트 유형은 필수입니다");
        }
        if (processedAt == null) {
            throw new IllegalArgumentException("처리 시각은 필수입니다");
        }
        return new PaymentWebhookEvent(eventId, eventType, paymentId, processedAt);
    }
}
