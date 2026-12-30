package com.foodlogistics.outbound.lotRecall;

import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface LotRecallRepository extends JpaRepository<LotRecall, Long> {

    // 이 LOT가 리콜 중인지
    @Query("""
            select count(r) > 0 from LotRecall r
            where r.organization.id = :organizationId
              and r.inventoryLot.id = :lotId
              and r.active = true
            """)
    boolean existsActive(@Param("organizationId") Long organizationId, @Param("lotId") Long lotId);

    // 동시 해제를 막는 리콜 1건 잠금
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<LotRecall> findForUpdateByIdAndOrganizationId(Long id, Long organizationId);

    // 우리 조직의 리콜 중인 목록, 최신순
    @Query("""
            select r from LotRecall r
            join fetch r.inventoryLot
            where r.organization.id = :organizationId
              and r.active = true
            order by r.createdAt desc, r.id desc
            """)
    List<LotRecall> findActive(@Param("organizationId") Long organizationId);

    // 이 LOT들 중 리콜 중인 것이 하나라도 있는지
    @Query("""
            select count(r) > 0 from LotRecall r
            where r.organization.id = :organizationId
              and r.inventoryLot.id in :lotIds
              and r.active = true
            """)
    boolean existsActiveIn(@Param("organizationId") Long organizationId, @Param("lotIds") Collection<Long> lotIds);

    // 이 LOT들 중 리콜 중인 LOT
    @Query("""
            select r.inventoryLot.id from LotRecall r
            where r.organization.id = :organizationId
              and r.inventoryLot.id in :lotIds
              and r.active = true
            """)
    Set<Long> findActiveLotIds(@Param("organizationId") Long organizationId, @Param("lotIds") Collection<Long> lotIds);

    // 리콜 등록과 출고 확정의 순서를 맞추는 LOT 잠금, id 오름차순
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from InventoryLot l where l.id in :lotIds order by l.id")
    List<InventoryLot> lockLots(@Param("lotIds") Collection<Long> lotIds);

    // 잠금을 기다리는 동안 커밋된 리콜까지 읽는 조회
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("""
            select r from LotRecall r
            where r.organization.id = :organizationId
              and r.inventoryLot.id in :lotIds
              and r.active = true
            """)
    List<LotRecall> findActiveForShare(@Param("organizationId") Long organizationId, @Param("lotIds") Collection<Long> lotIds);
}
