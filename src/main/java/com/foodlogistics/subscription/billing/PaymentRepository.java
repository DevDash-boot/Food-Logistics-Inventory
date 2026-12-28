package com.foodlogistics.subscription.billing;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    Page<Payment> findAllBySubscription_Organization_IdOrderByIdDesc(
            Long organizationId,
            Pageable pageable
    );

    Optional<Payment> findByPaymentId(String paymentId);

    Optional<Payment> findFirstBySubscription_IdOrderByIdDesc(
            Long subscriptionId
    );

    Optional<Payment> findFirstBySubscription_IdOrderByIdAsc(
            Long subscriptionId
    );

    // 해당 구독에 처리 중인 환불이 있는지 확인한다.
    boolean existsBySubscription_IdAndStatus(
            Long subscriptionId,
            PaymentStatus status
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.paymentId = :paymentId")
    Optional<Payment> findByPaymentIdForUpdate(
            @Param("paymentId") String paymentId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.id = :paymentId")
    Optional<Payment> findByIdForUpdate(
            @Param("paymentId") Long paymentId
    );
}