package com.foodlogistics.returnquality.returnToSupplier;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReturnToSupplierRepository extends JpaRepository<ReturnToSupplier , Long> {

    @Query(value = """
        select new com.foodlogistics.returnquality.returnToSupplier.ReturnToSupplierRes$ReturnListRes (
        r.id , o.id , q.id , i.lotNumber , p.name , s.name , r.reason , u.name , r.returnQuantity , r.processedAt
        )
        from  ReturnToSupplier r
        join r.inboundOrder o join r.processor u join r.qualityHold q
        join q.inventoryLot i join i.product p join o.supplier s
        where o.organization.id = :orgId
""" , countQuery = """
            select count(r.id) from ReturnToSupplier r
            where r.inboundOrder.organization.id = :orgId
            """)
    Page<ReturnToSupplierRes.ReturnListRes> findReturnList(@Param("orgId") Long orgId , Pageable pageable);

}
