package com.foodlogistics.subscription.plan;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Getter
@Entity
@Table(name = "subscription_plan_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SubscriptionPlan {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 50)
    private String code;

    @Column(nullable = false)
    private String name;

    @Column(name = "monthly_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal monthlyPrice;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SubscriptionPlanStatus status;

    private SubscriptionPlan(String code, String name, BigDecimal monthlyPrice, String currency) {
        this.code = code;
        this.name = name;
        this.monthlyPrice = monthlyPrice;
        this.currency = currency;
        this.status = SubscriptionPlanStatus.ACTIVE;
    }

    public static SubscriptionPlan create(String code, String name, BigDecimal monthlyPrice, String currency) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("플랜 코드는 필수입니다");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("플랜 이름은 필수입니다");
        }
        if (monthlyPrice == null || monthlyPrice.signum() <= 0) {
            throw new IllegalArgumentException("월 구독료는 0원보다 커야 합니다");
        }
        if (currency == null || currency.isBlank()) {
            throw new IllegalArgumentException("통화는 필수입니다");
        }
        return new SubscriptionPlan(code, name, monthlyPrice, currency);
    }
}
