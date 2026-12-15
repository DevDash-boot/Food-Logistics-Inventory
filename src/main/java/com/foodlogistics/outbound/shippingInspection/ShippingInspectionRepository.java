package com.foodlogistics.outbound.shippingInspection;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ShippingInspectionRepository extends JpaRepository<ShippingInspection, Long> {

    // 출고 요청의 최신 검수 조회
    Optional<ShippingInspection> findTopByOutboundOrderIdOrderByIdDesc(Long outboundOrderId);
}
