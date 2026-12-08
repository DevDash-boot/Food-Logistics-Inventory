package com.foodlogistics.returnquality.returnorder;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ReturnLineTest {

    @Test
    void create_acceptsPositiveQuantity() {
        ReturnLine line = ReturnLine.create(101L, 2);

        assertEquals(101L, line.getProductId());
        assertEquals(2, line.getQuantity());
    }

    @Test
    void create_rejectsZeroOrNegativeQuantity() {
        assertThrows(IllegalArgumentException.class, () -> ReturnLine.create(101L, 0));
        assertThrows(IllegalArgumentException.class, () -> ReturnLine.create(101L, -1));
    }
}
