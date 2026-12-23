package com.foodlogistics.inbound.putaway;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PutawayRepository extends JpaRepository<PutawayTask , Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        select pt from PutawayTask pt
        where pt.id = :taskId and pt.inboundOrder.organization.id = :orgId
""")
    Optional<PutawayTask> findWithLockByIdAndOrgId(@Param("taskId") Long taskId , @Param("orgId") Long orgId);

    @Query("""
    select pt.inboundOrder.id from PutawayTask pt
    where pt.id = :taskId and pt.inboundOrder.organization.id = :orgId
""")
    Optional<Long> findInboundOrderIdByTaskId(@Param("taskId") Long taskId , @Param("orgId") Long orgId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
       select pt from PutawayTask pt
       where pt.inboundOrder.id = :orderId and pt.inboundOrder.organization.id = :orgId
""")
    List<PutawayTask> findAllWithLockByInboundOrderId(@Param("orderId") Long orderId , @Param("orgId") Long orgId);


    @Query(value = """
    select new com.foodlogistics.inbound.putaway.PutawayRes$PutawayListRes(
    pt.id , o.id , p.id , p.name , l.lotNumber , p.storageType , pt.plannedQuantity , pt.plannedQuantity - pt.remainingQuantity ,
    pt.remainingQuantity , u.name , pt.status , pt.createdAt)
    from PutawayTask pt join pt.inboundOrder o join pt.lot l join l.product p left join pt.assignee u
    where o.organization.id = :orgId and (:status is null or pt.status = :status) and
    (:orderId is null or o.id = :orderId) and (:productId is null or p.id = :productId)
""" , countQuery = """
            select count(pt.id) from PutawayTask pt join pt.inboundOrder o join pt.lot l join l.product p
            where o.organization.id = :orgId and (:status is null or pt.status = :status) and
            (:orderId is null or o.id = :orderId) and (:productId is null or p.id = :productId)
   """)
    Page<PutawayRes.PutawayListRes> findPutawayTasks(@Param("orgId") Long orgId , @Param("status") PutawayStatus status ,
                                                     @Param("orderId") Long orderId , @Param("productId")Long productId ,
                                                     Pageable pageable);

    @Query("""
    select pt from PutawayTask pt join fetch pt.inboundOrder o join fetch pt.lot l join fetch l.product p
    left join fetch pt.assignee a left join fetch pt.heldStaff s
    where pt.id = :taskId and o.organization.id = :orgId
""")
    Optional<PutawayTask> findDetailByIdAndOrgId(@Param("taskId")Long taskId , @Param("orgId") Long orgId);
}
