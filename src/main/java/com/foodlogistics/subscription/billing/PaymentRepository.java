package com.foodlogistics.subscription.billing;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {
    Page<Payment> findAllBySubscription_Organization_IdOrderByIdDesc(
            Long organizationId,
            Pageable pageable
    );

    Optional<Payment> findByPaymentId(String paymentId);
    Optional<Payment> findFirstBySubscription_IdOrderByIdDesc(Long subscriptionId);
}
