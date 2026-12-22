package com.foodlogistics.outbound.picking;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface PickingWaveRepository extends JpaRepository<PickingWave, Long> {

    // 묶음 조회
    Optional<PickingWave> findByIdAndOrganizationId(Long id, Long organizationId);

    // 묶음 잠금 조회
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select pw from PickingWave pw
            where pw.id = :id
            and pw.organization.id = :organizationId
            """)
    Optional<PickingWave> findForUpdate(@Param("id") Long id, @Param("organizationId") Long organizationId);
}
