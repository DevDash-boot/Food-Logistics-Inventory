package com.foodlogistics.inventory.domain.inventoryBalance;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class InventoryBalanceTest {
    private final InventoryBalance balance = InventoryBalance.builder().build();

    @Test
    void 가용량을_누적하고_부분과_전량을_차감한다() {
        balance.increaseAvailable(7);
        balance.increaseAvailable(3);
        assertEquals(10, balance.getAvailableQuantity());
        balance.decreaseAvailable(4);
        assertEquals(6, balance.getAvailableQuantity());
        balance.decreaseAvailable(6);
        assertEquals(0, balance.getAvailableQuantity());
        assertEquals(0, balance.getAllocatedQuantity());
        assertEquals(0, balance.getQuarantinedQuantity());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
    void 양수가_아닌_증감은_거절하고_수량을_유지한다(int quantity) {
        balance.increaseAvailable(5);
        assertEquals(ErrorCode.INVALID_REQUEST,
                assertThrows(ApiException.class, () -> balance.increaseAvailable(quantity)).getErrorCode());
        assertEquals(5, balance.getAvailableQuantity());
        assertEquals(ErrorCode.INVALID_REQUEST,
                assertThrows(ApiException.class, () -> balance.decreaseAvailable(quantity)).getErrorCode());
        assertEquals(5, balance.getAvailableQuantity());
    }

    @Test
    void 가용량보다_하나_많은_차감은_거절한다() {
        balance.increaseAvailable(5);
        assertEquals(ErrorCode.INVALID_STATE,
                assertThrows(ApiException.class, () -> balance.decreaseAvailable(6)).getErrorCode());
        assertEquals(5, balance.getAvailableQuantity());
    }

    @Test
    void 최대값까지_증가하고_초과하면_기존값을_유지한다() {
        balance.increaseAvailable(Integer.MAX_VALUE - 1);
        balance.increaseAvailable(1);
        assertThrows(ArithmeticException.class, () -> balance.increaseAvailable(1));
        assertEquals(Integer.MAX_VALUE, balance.getAvailableQuantity());
    }
}
