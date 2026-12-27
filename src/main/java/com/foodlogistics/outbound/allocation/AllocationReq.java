package com.foodlogistics.outbound.allocation;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public class AllocationReq {

    // 일괄 할당 요청
    public record BatchDto(
            @NotEmpty(message = "할당할 출고 요청을 1건 이상 선택해야 합니다")
            @Size(max = 50, message = "한 번에 50건까지 할당할 수 있습니다")
            List<@NotNull(message = "출고 요청 id는 비어 있을 수 없습니다") Long> outboundOrderIds) {
    }
}
