package com.foodlogistics.returnquality.returnorder;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.User;
import com.foodlogistics.subscription.billing.BillingKey;
import com.foodlogistics.subscription.billing.Payment;
import com.foodlogistics.subscription.billing.Subscription;
import com.foodlogistics.subscription.plan.SubscriptionPlan;
import jakarta.persistence.EntityManager;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

public final class ReturnSubscriptionFixture {

    private ReturnSubscriptionFixture() {
    }

    // 테스트 조직에 결제 완료된 활성 구독을 생성한다.
    public static void create(
            EntityManager em,
            Long organizationId,
            Long userId
    ) {
        String suffix = UUID.randomUUID().toString();
        BigDecimal amount = new BigDecimal("200000");
        LocalDateTime now = LocalDateTime.now();

        Organization organization =
                em.getReference(Organization.class, organizationId);
        User user = em.getReference(User.class, userId);

        SubscriptionPlan plan = SubscriptionPlan.create(
                "TEST-" + suffix,
                "반품 테스트 플랜",
                amount,
                "KRW"
        );
        em.persist(plan);

        BillingKey key = BillingKey.create(
                organization, "billing-" + suffix, "카드"
        );
        em.persist(key);

        Subscription subscription = Subscription.create(
                organization, plan, key
        );
        subscription.activate(now);
        em.persist(subscription);

        Payment payment = Payment.create(
                subscription, user, "payment-" + suffix, amount
        );
        payment.markPaid(amount, now);
        em.persist(payment);
    }
}