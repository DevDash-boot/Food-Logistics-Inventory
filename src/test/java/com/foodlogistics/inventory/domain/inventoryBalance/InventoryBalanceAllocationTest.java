package com.foodlogistics.inventory.domain.inventoryBalance;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 할당·해제 수량 이동 규칙
class InventoryBalanceAllocationTest {

    private InventoryBalance balanceWithAvailable(int quantity) {
        InventoryBalance balance = InventoryBalance.builder().build();
        balance.increaseAvailable(quantity);
        return balance;
    }

    @Test
    void 할당하면_가용이_줄고_할당이_는다() {
        InventoryBalance balance = balanceWithAvailable(10);

        balance.allocate(7);

        assertThat(balance.getAvailableQuantity()).isEqualTo(3);
        assertThat(balance.getAllocatedQuantity()).isEqualTo(7);
    }

    @Test
    void 가용_수량을_넘겨_할당하면_수량이_바뀌지_않고_예외가_난다() {
        InventoryBalance balance = balanceWithAvailable(5);

        assertThatThrownBy(() -> balance.allocate(6))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_STATE));

        assertThat(balance.getAvailableQuantity()).isEqualTo(5);
        assertThat(balance.getAllocatedQuantity()).isZero();
    }

    @Test
    void 가용_수량과_같은_수량은_전부_할당할_수_있다() {
        InventoryBalance balance = balanceWithAvailable(5);

        balance.allocate(5);

        assertThat(balance.getAvailableQuantity()).isZero();
        assertThat(balance.getAllocatedQuantity()).isEqualTo(5);
    }

    @Test
    void 할당과_해제_수량이_0_이하면_거부한다() {
        InventoryBalance balance = balanceWithAvailable(5);
        balance.allocate(2);

        for (int quantity : new int[]{0, -1}) {
            assertThatThrownBy(() -> balance.allocate(quantity))
                    .isInstanceOfSatisfying(ApiException.class,
                            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_REQUEST));
            assertThatThrownBy(() -> balance.releaseAllocation(quantity))
                    .isInstanceOfSatisfying(ApiException.class,
                            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_REQUEST));
        }

        assertThat(balance.getAvailableQuantity()).isEqualTo(3);
        assertThat(balance.getAllocatedQuantity()).isEqualTo(2);
    }

    @Test
    void 해제하면_할당이_줄고_가용이_는다() {
        InventoryBalance balance = balanceWithAvailable(10);
        balance.allocate(7);

        balance.releaseAllocation(4);

        assertThat(balance.getAvailableQuantity()).isEqualTo(7);
        assertThat(balance.getAllocatedQuantity()).isEqualTo(3);
    }

    @Test
    void 할당한_수량보다_많이_해제하면_수량이_바뀌지_않고_예외가_난다() {
        InventoryBalance balance = balanceWithAvailable(10);
        balance.allocate(3);

        assertThatThrownBy(() -> balance.releaseAllocation(4))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_STATE));

        assertThat(balance.getAvailableQuantity()).isEqualTo(7);
        assertThat(balance.getAllocatedQuantity()).isEqualTo(3);
    }

    @Test
    void 할당과_해제를_반복해도_가용과_할당의_합은_변하지_않는다() {
        InventoryBalance balance = balanceWithAvailable(20);

        balance.allocate(8);
        balance.allocate(5);
        balance.releaseAllocation(6);

        assertThat(balance.getAvailableQuantity() + balance.getAllocatedQuantity()).isEqualTo(20);
    }

    @Test
    void 할당_수량이_넘치면_한쪽만_바뀌지_않는다() {
        InventoryBalance balance = balanceWithAvailable(Integer.MAX_VALUE);
        balance.allocate(Integer.MAX_VALUE);
        balance.increaseAvailable(1);

        assertThatThrownBy(() -> balance.allocate(1)).isInstanceOf(ArithmeticException.class);

        assertThat(balance.getAvailableQuantity()).isEqualTo(1);
        assertThat(balance.getAllocatedQuantity()).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    void 출고하면_할당이_줄고_가용은_그대로다() {
        InventoryBalance balance = balanceWithAvailable(10);
        balance.allocate(7);

        balance.ship(7, 7);

        assertThat(balance.getAllocatedQuantity()).isZero();
        assertThat(balance.getAvailableQuantity()).isEqualTo(3);
    }

    @Test
    void 덜_나간_수량은_가용으로_되돌아온다() {
        InventoryBalance balance = balanceWithAvailable(10);
        balance.allocate(7);

        balance.ship(7, 5);

        assertThat(balance.getAllocatedQuantity()).isZero();
        assertThat(balance.getAvailableQuantity()).isEqualTo(5);
    }

    @Test
    void 하나도_나가지_않으면_할당_전부가_가용으로_되돌아온다() {
        InventoryBalance balance = balanceWithAvailable(10);
        balance.allocate(7);

        balance.ship(7, 0);

        assertThat(balance.getAllocatedQuantity()).isZero();
        assertThat(balance.getAvailableQuantity()).isEqualTo(10);
    }

    @Test
    void 잘못된_출고_수량은_수량이_바뀌지_않고_예외가_난다() {
        InventoryBalance balance = balanceWithAvailable(10);
        balance.allocate(7);

        // 할당보다 많이 나가거나 음수이거나 할당이 없는 수량
        assertThatThrownBy(() -> balance.ship(7, 8)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> balance.ship(7, -1)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> balance.ship(8, 8))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_STATE));
        assertThatThrownBy(() -> balance.ship(0, 0)).isInstanceOf(ApiException.class);

        assertThat(balance.getAllocatedQuantity()).isEqualTo(7);
        assertThat(balance.getAvailableQuantity()).isEqualTo(3);
    }
}
