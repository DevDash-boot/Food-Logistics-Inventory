package com.foodlogistics.subscription.billing;

import org.springframework.data.jpa.repository.JpaRepository;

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
}
