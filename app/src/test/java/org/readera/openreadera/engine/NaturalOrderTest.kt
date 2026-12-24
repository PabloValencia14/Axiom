package org.readera.openreadera.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class NaturalOrderTest {
    @Test fun comparesEveryNumberByValue() {
        val expected = listOf(
            "Batman 001 - 01.jpg", "Batman 001 - 2.jpg", "Batman 001 - 10.jpg",
            "Batman 002 - 01.jpg", "cap 2/01.jpg", "Cap 10/01.jpg"
        )
        assertEquals(expected, expected.reversed().sortedWith(NaturalOrder))
    }

    @Test fun longNumbersDoNotOverflow() {
        val expected = listOf("99999999999999999998.png", "99999999999999999999.png", "100000000000000000000.png")
        assertEquals(expected, expected.reversed().sortedWith(NaturalOrder))
    }
}
