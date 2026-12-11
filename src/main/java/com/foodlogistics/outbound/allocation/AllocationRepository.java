package com.foodlogistics.outbound.allocation;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.List;

public interface AllocationRepository extends JpaRepository<Allocation, Long> {

    // 출고 요청의 할당 목록 조회
    List<Allocation> findByOutboundOrderIdAndOutboundOrderOrganizationId(Long outboundOrderId, Long organizationId);

    // 출고 요청의 상태별 할당 조회
    List<Allocation> findByOutboundOrderIdAndAllocationStatus(Long outboundOrderId, AllocationStatus status);

    // 중복 할당 여부 확인
    boolean existsByOutboundOrderIdAndAllocationStatus(Long outboundOrderId, AllocationStatus status);

    // 해제 시 동시 수정 방지용 잠금 조회
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<Allocation> findForUpdateByOutboundOrderIdAndAllocationStatus(Long outboundOrderId, AllocationStatus status);
}

