package com.foodlogistics.returnquality.returnorder;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ReturnProcessingRequestRepository extends JpaRepository<ReturnProcessingRequest, Long> {

    boolean existsByReturnOrder_IdAndRequestKey(Long returnOrderId, String requestKey);
}
