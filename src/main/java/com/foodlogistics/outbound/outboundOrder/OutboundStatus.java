package com.foodlogistics.outbound.outboundOrder;

public enum OutboundStatus {
    REQUESTED,  // 출고 요청 등록됨
    WAITING_STOCK,  // 출고 대기
    ALLOCATED,  // FEFO로 LOT 재고 할당
    PICKING,    // 할당된 LOT 위치에서 피킹 중
    INSPECTING, // 피킹한 상품의 출고 검수 중
    SHIPPED,    // 출고 확정
    CANCELLED;  // 출고 요청 취소

    // 요청 수량 수정, 추가, 취소가 가능한 상태인지
    public boolean isModifiable() {
        return switch (this) {
            case REQUESTED, WAITING_STOCK -> true;
            case ALLOCATED, PICKING, INSPECTING, SHIPPED, CANCELLED -> false;
        };
    }
}
