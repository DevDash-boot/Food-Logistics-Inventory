package com.foodlogistics.outbound.outboundOrder;

public enum OutboundStatus {
    REQUESTED,
    WAITING_STOCK,
    ALLOCATED,
    PICKING,
    INSPECTING,
    SHIPPED,
    CANCELLED

}
