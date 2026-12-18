package com.foodlogistics.outbound.lotRecall;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface LotRecallRepository extends JpaRepository<LotRecall, Long> {

    // 이 LOT가 리콜 중인지
    @Query("""
            select count(r) > 0 from LotRecall r
            where r.organization.id = :organizationId
              and r.inventoryLot.id = :lotId
              and r.active = true
            """)
    boolean existsActive(@Param("organizationId") Long organizationId, @Param("lotId") Long lotId);

    // 우리 조직의 리콜 1건
    Optional<LotRecall> findByIdAndOrganizationId(Long id, Long organizationId);

    // 우리 조직의 리콜 중인 목록, 최신순
    @Query("""
            select r from LotRecall r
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
}
