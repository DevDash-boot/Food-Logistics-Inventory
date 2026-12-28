package com.foodlogistics.common.audit;

import org.springframework.data.domain.Page;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import org.springframework.data.domain.Pageable;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    @Query(
            value = """
                    SELECT a FROM AuditLog a
                    WHERE a.organization.id = :organizationId
                    """,
            countQuery = """
                    SELECT count(a) FROM AuditLog a
                    WHERE a.organization.id = :organizationId
                    """
    )
    Page<AuditLog> searchByOrganization(@Param("organizationId") Long organizationId, Pageable pageable);

    // 대상 유형과 ID로 거른 조회
    @Query(
            value = """
                    SELECT a FROM AuditLog a
                    WHERE a.organization.id = :organizationId
                      AND (:targetType IS NULL OR a.targetType = :targetType)
                      AND (:targetId IS NULL OR a.targetId = :targetId)
                    """,
            countQuery = """
                    SELECT count(a) FROM AuditLog a
                    WHERE a.organization.id = :organizationId
                      AND (:targetType IS NULL OR a.targetType = :targetType)
                      AND (:targetId IS NULL OR a.targetId = :targetId)
                    """
    )
    Page<AuditLog> searchByTargetFilter(@Param("organizationId") Long organizationId,
                                        @Param("targetType") String targetType,
                                        @Param("targetId") Long targetId,
                                        Pageable pageable);

    // 대상 두 개의 이력을 시각순으로 조회
    @Query("""
            SELECT a FROM AuditLog a
            WHERE a.organization.id = :organizationId
              AND ((a.targetType = :firstType AND a.targetId = :firstId)
                OR (a.targetType = :secondType AND a.targetId = :secondId))
            ORDER BY a.createdAt, a.id
            """)
    List<AuditLog> findByTargets(@Param("organizationId") Long organizationId,
                                 @Param("firstType") String firstType, @Param("firstId") Long firstId,
                                 @Param("secondType") String secondType, @Param("secondId") Long secondId);
}
