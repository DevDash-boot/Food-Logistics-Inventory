package com.foodlogistics.common.audit;

import org.springframework.data.domain.Page;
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
}
