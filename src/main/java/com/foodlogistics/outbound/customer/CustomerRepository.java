package com.foodlogistics.outbound.customer;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

    // 같은 조직 안 코드 중복 확인
    boolean existsByOrganizationIdAndCode(Long organizationId, String code);

    // 같은 조직의 출고처 단건 조회
    Optional<Customer> findByIdAndOrganizationId(Long id, Long organizationId);

    // 같은 조직의 출고처 목록 검색
    @Query("""
            select c from Customer c
            where c.organization.id = :organizationId
            and (:keyword is null or c.name like concat('%', replace(replace(replace(:keyword, '!', '!!'), '%', '!%'), '_', '!_'), '%') escape '!' 
            or c.code like concat('%', replace(replace(replace(:keyword, '!', '!!'), '%', '!%'), '_', '!_'), '%') escape '!') 
            and (:active is null or c.active = :active)
            """)
    Page<Customer> searchPage(@Param("organizationId") Long organizationId,
                              @Param("keyword") String keyword,
                              @Param("active") Boolean active, Pageable pageable);
}
