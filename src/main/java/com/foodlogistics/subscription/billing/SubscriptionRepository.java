package com.foodlogistics.subscription.billing;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface SubscriptionRepository extends JpaRepository<Subscription, Long> {

    Optional<Subscription> findFirstByOrganization_IdAndStatusInOrderByIdDesc(
            Long organizationId, List<SubscriptionStatus> statuses
    );

    Optional<Subscription> findFirstByOrganization_IdOrderByIdDesc(Long organizationId);

    boolean existsByOrganization_IdAndStatusIn(
            Long organizationId, List<SubscriptionStatus> statuses
    );

    Page<Subscription> findAllByStatusInAndNextBillingAtLessThanEqualOrderByNextBillingAtAscIdAsc(
            List<SubscriptionStatus> statuses,
            LocalDateTime now,
            Pageable pageable
    );

    Page<Subscription> findAllByStatusAndCurrentPeriodEndLessThanEqualOrderByCurrentPeriodEndAscIdAsc(
            SubscriptionStatus status,
            LocalDateTime now,
            Pageable pageable
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Subscription s where s.id = :subscriptionId")
    Optional<Subscription> findByIdForUpdate(
            @Param("subscriptionId") Long subscriptionId
    );

    // 조직의 최신 구독을 잠가 환불과 업무 변경을 직렬화한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Subscription> findTopByOrganization_IdOrderByIdDesc(
            Long organizationId
    );
}