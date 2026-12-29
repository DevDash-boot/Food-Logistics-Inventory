package com.foodlogistics.outbound.allocation;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;

// 출고 할당이 재고에 필요로 하는 기능
public interface AllocationStockPort {
    // 후보 재고와 상품의 출고 기준 일수
    record StockCandidates(int minShippableDays, List<FefoAllocator.Candidate> candidates) { }

    // 재고가 놓인 창고 이름과 위치 코드
    record StockLocation(String warehouseName, String locationCode) { }

    // 상품의 할당 후보 재고를 잠그며 조회한다.
    StockCandidates getCandidatesForUpdate(Long organizationId, Long productId);

    // 가용 수량을 할당 수량으로 옮기고 거래 이력을 남긴다.
    void allocate(Long organizationId, Long userId, Long outboundOrderId, Long inventoryBalanceId, int quantity);

    // 할당 수량을 가용 수량으로 되돌리고 거래 이력을 남긴다.
    void release(Long organizationId, Long userId, Long outboundOrderId, Long inventoryBalanceId, int quantity);

    // 피킹 목록에 보여 줄 창고와 위치를 재고 id별로 조회한다.
    Map<Long, StockLocation> getLocations(Long organizationId, Collection<Long> inventoryBalanceIds);

    // 저장된 할당의 LOT 유통기한을 조회
    Map<Long, LocalDate> getLotExpirations(Long organizationId, Collection<Long> inventoryLotIds);

    // 저장된 할당의 LOT 번호를 조회
    Map<Long, String> getLotNumbers(Long organizationId, Collection<Long> inventoryLotIds);

    // 상품의 할당 후보 재고를 잠그지 않고 조회한다.
    StockCandidates getCandidates(Long organizationId, Long productId);
}
