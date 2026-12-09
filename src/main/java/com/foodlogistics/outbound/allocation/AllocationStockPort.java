package com.foodlogistics.outbound.allocation;

import java.util.List;

/*
 * 할당이 재고에 필요로 하는 기능 (이슈 #6, C 담당 / 구현과 계약은 B와 확정)
 *
 * 역할
 * - C(출고)와 B(재고)의 경계다. C는 이 인터페이스만 호출하고, 구현은 B의 재고 코드가 맡는다.
 * - InventoryBalance의 가용·할당 수량 필드는 B가 소유한다. 수량 변경은 B와 합의한 메서드로만 한다.
 *
 * getCandidatesForUpdate: 후보 재고 조회(잠금)
 * - 상품의 minShippableDays와 LOT·위치 단위 후보(유통기한, 가용 수량)를 돌려준다.
 * - 격리 LOT는 B가 빼고 준다. 만료·잔여 일수 판정과 FEFO 정렬은 C(FefoAllocator)가 한다.
 * - shippableQty는 이미 할당된 수량을 뺀 값이다.
 * - 후보 행은 inventoryBalanceId 오름차순으로 잠근다. (데드락 방지)
 * allocate: 가용 수량 감소, 할당 수량 증가. 가용 수량보다 많으면 예외(INSUFFICIENT_STOCK)
 * release: 할당 수량 감소, 가용 수량 증가
 *
 * 지켜야 할 것
 * - 구현은 호출한 쪽(AllocationService)의 트랜잭션에 참여한다. 새 트랜잭션을 열면 롤백과 잠금이 깨진다.
 * - 수량이 바뀌는 allocate·release는 거래 이력(InventoryTransaction)을 남긴다. 기록 위치는 B가 점검한다.
 *
 * 미확정 (B·C 협의)
 * - 최소 잔여 비율을 추가할지, 정책값이 없는 상품의 기본 처리
 */
public interface AllocationStockPort {
    record StockCandidates(int minShippableDays, List<FefoAllocator.Candidate> candidates) { }
    StockCandidates getCandidatesForUpdate(Long organizationId, Long productId);
    void allocate(Long organizationId, Long userId, Long inventoryBalanceId, int quantity);
    void release(Long organizationId, Long userId, Long inventoryBalanceId, int quantity);
}
