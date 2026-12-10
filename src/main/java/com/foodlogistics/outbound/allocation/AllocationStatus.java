package com.foodlogistics.outbound.allocation;

// 이슈 #6 범위의 상태 전이: ALLOCATED → RELEASED (할당 생성, 할당 해제)
// PICKED, SHIPPED로의 전이는 #9(피킹)·#10(출고 확정)에서 구현한다.
public enum AllocationStatus {
    ALLOCATED,  // 할당
    PICKED,     // 피킹 (#9)
    SHIPPED,    // 출고 (#10)
    RELEASED    // 할당 해제
}
