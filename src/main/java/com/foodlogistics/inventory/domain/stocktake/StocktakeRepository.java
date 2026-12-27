package com.foodlogistics.inventory.domain.stocktake;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;

public interface StocktakeRepository extends JpaRepository<Stocktake, Long> {

    // 조직별 실사 상세 조회
    @EntityGraph(attributePaths = {"warehouse"})
    Optional<Stocktake> findByIdAndOrganizationId(
            Long id,
            Long organizationId
    );

    // 실사 완료 및 조정 승인 시 동시 처리를 방지하기 위한 비관적 락
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Stocktake> findForUpdateByIdAndOrganizationId(
            Long id,
            Long organizationId
    );

    // 조직별 실사 목록 조회
    @EntityGraph(attributePaths = {"warehouse"})
    Page<Stocktake> findAllByOrganizationId(
            Long organizationId,
            Pageable pageable
    );
}
