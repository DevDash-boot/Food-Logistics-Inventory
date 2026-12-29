package com.foodlogistics.inbound.inbound_order;

import com.foodlogistics.inventory.domain.product.Product;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;


public interface InboundRepository extends JpaRepository<InboundOrder , Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        select p from Product p
        where p.id in (:productIds) and p.organization.id = :orgId
        order by p.id
""")
   List<Product> findProductsByProductIds(@Param("productIds") List<Long> productIds , @Param("orgId") Long orgId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<InboundOrder> findWithLockByIdAndOrganizationId(Long id , Long organizationId);

    // 입고 등록서 목록 조회 (status , supplierId는 직원의 검색조건에 따라)
    // DTO projection
    @Query(value = """
        select new com.foodlogistics.inbound.inbound_order.InboundOrderRes$InboundListRes(
        o.id , s.name , o.status , o.expectedDate , o.createdAt , count(l.id)
        )  
        from InboundOrder o join o.supplier s left join InboundLine l on l.inboundOrder = o
        where o.organization.id = :orgId 
            and (:status is null or o.status = :status)
            and (:supplierId is null or s.id = :supplierId)
        group by o.id , s.name , o.status , o.expectedDate , o.createdAt
""" ,
    countQuery = """
            select count(o.id) from InboundOrder o 
            where o.organization.id = :orgId
            and (:status is null or o.status = :status)
            and (:supplierId is null or o.supplier.id = :supplierId)
            """)
    Page<InboundOrderRes.InboundListRes> findInboundOrders(@Param("orgId") Long orgId , @Param("supplierId") Long supplierId ,
                                                           @Param("status") InboundStatus status , Pageable pageable);

    // 입고 상세 조회
    @Query("""
    select o from InboundOrder o join fetch o.supplier s  
    where o.organization.id = :orgId and o.id = :id
""")
    Optional<InboundOrder> findAllInboundLinesByIdAndOrgId(@Param("id") Long id , @Param("orgId") Long orgId);
}

