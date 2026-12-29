package com.foodlogistics.subscription.billing;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface BillingKeyRepository extends JpaRepository<BillingKey, Long> {

    Optional<BillingKey> findByPortoneBillingKey(String portoneBillingKey);
}