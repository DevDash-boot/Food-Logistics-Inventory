package com.foodlogistics.inventory.domain.inventoryTransaction;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 할당·해제 거래 이력의 증감 방향과 참조
class InventoryTransactionAllocationTest {

    @Test
    void 할당_이력은_가용이_줄고_할당이_늘며_출고_요청을_참조한다() {
        InventoryTransaction tx = InventoryTransaction.allocation(null, 7, 55L, null);

        assertThat(tx.getType()).isEqualTo(InventoryTransactionType.ALLOCATION);
        assertThat(tx.getAvailableDelta()).isEqualTo(-7);
        assertThat(tx.getAllocatedDelta()).isEqualTo(7);
        assertThat(tx.getQuarantinedDelta()).isZero();
        assertThat(tx.getReferenceType()).isEqualTo("OUTBOUND_ORDER");
        assertThat(tx.getReferenceId()).isEqualTo(55L);
    }

    @Test
    void 해제_이력은_할당이_줄고_가용이_늘며_출고_요청을_참조한다() {
        InventoryTransaction tx = InventoryTransaction.release(null, 7, 55L, null);

        assertThat(tx.getType()).isEqualTo(InventoryTransactionType.RELEASE);
        assertThat(tx.getAvailableDelta()).isEqualTo(7);
        assertThat(tx.getAllocatedDelta()).isEqualTo(-7);
        assertThat(tx.getQuarantinedDelta()).isZero();
        assertThat(tx.getReferenceType()).isEqualTo("OUTBOUND_ORDER");
        assertThat(tx.getReferenceId()).isEqualTo(55L);
    }

    @Test
    void 수량이_0_이하면_이력을_만들지_않는다() {
        for (int quantity : new int[]{0, -3}) {
            assertThatThrownBy(() -> InventoryTransaction.allocation(null, quantity, 55L, null))
                    .isInstanceOfSatisfying(ApiException.class,
                            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_REQUEST));
            assertThatThrownBy(() -> InventoryTransaction.release(null, quantity, 55L, null))
                    .isInstanceOfSatisfying(ApiException.class,
                            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_REQUEST));
        }
    }
}
