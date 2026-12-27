package com.foodlogistics.returnquality.disposal;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DisposalRecordRepository extends JpaRepository<DisposalRecord, Long> {

    @Query("""
            SELECT COALESCE(SUM(d.quantity), 0)
            FROM DisposalRecord d
            WHERE d.returnOrder.id = :returnOrderId
            """)
    long sumQuantityByReturnOrderId(@Param("returnOrderId") Long returnOrderId);
}
