package com.foodlogistics.outbound;

import com.foodlogistics.outbound.picking.PickingReq;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionReq;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionResult;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

// DB 컬럼(255자)을 넘는 사유는 저장 전에 400으로 거른다.
class OutboundInputLengthTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void 검수_사유는_255자까지다() {
        assertThat(validator.validate(new ShippingInspectionReq.CreateDto(
                ShippingInspectionResult.FAILED, "가".repeat(255), false))).isEmpty();
        assertThat(validator.validate(new ShippingInspectionReq.CreateDto(
                ShippingInspectionResult.FAILED, "가".repeat(256), false))).hasSize(1);
    }

    @Test
    void 피킹_부족_사유는_255자까지다() {
        assertThat(validator.validate(new PickingReq.LineDto(1L, 1, "가".repeat(255)))).isEmpty();
        assertThat(validator.validate(new PickingReq.LineDto(1L, 1, "가".repeat(256)))).hasSize(1);
    }
}
