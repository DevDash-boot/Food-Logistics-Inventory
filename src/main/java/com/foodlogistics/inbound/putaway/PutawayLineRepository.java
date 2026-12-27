package com.foodlogistics.inbound.putaway;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface PutawayLineRepository extends JpaRepository<PutawayLine , Long> {

    @Query(value = """
    select new com.foodlogistics.inbound.putaway.PutawayRes$PutawayLineDetailRes(
    pl.id , l.id , w.name , l.code , pl.quantity , pl.remainingQuantity , u.name , pl.createdAt)
    from PutawayLine pl join pl.location l join pl.processor u join l.warehouse w join pl.task t
    where t.id = :taskId and t.inboundOrder.organization.id = :orgId
    order by pl.id asc
""")
    List<PutawayRes.PutawayLineDetailRes> findAllLineByIdAndOrgId(@Param("taskId") Long taskId , @Param("orgId") Long orgId);
}
