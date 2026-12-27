package com.foodlogistics.account.organization;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;

public interface OrganizationRepository extends JpaRepository<Organization , Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Organization> findWithLockById(Long orgId);
}
