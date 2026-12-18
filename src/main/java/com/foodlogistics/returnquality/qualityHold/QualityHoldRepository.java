package com.foodlogistics.returnquality.qualityHold;

import org.springframework.data.jpa.repository.JpaRepository;

public interface QualityHoldRepository extends JpaRepository<QualityHold , Long> {

    boolean existsByInboundOrder_IdAndInventoryLot_Id(Long orderId , Long lotId);

}
