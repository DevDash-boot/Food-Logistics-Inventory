package com.foodlogistics.returnquality.returnorder;

import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThat;

class ReturnOrderReqTest {

    @Test
    void null_반품_라인은_검증에서_거절한다() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var request = new ReturnOrderReq(1L, "파손", Collections.singletonList(null));

            assertThat(factory.getValidator().validate(request)).isNotEmpty();
        }
    }
}
