package com.foodlogistics.outbound.lotRecall;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class LotRecallReq {

    // 리콜 등록 요청
    @Schema(name = "LotRecallCreateDto")
    public record CreateDto(
            @NotNull(message = "LOT ID는 필수입니다.") Long lotId,
            @NotBlank(message = "리콜 사유는 필수입니다.")
            @Size(max = 255, message = "리콜 사유는 255자 이하여야 합니다.") String reason) { }
}
