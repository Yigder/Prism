package com.prism.music

import org.junit.Assert.assertEquals
import org.junit.Test

/** uishareda-B18: a number typed with Arabic or Persian digits is read as that number. */
class PlainDigitsTest {
    @Test fun arabicAndPersianDigitsAreReadAsNumbers() {
        assertEquals("123456", plainDigits("\u0661\u0662\u0663\u06F4\u06F5\u06F6"))
        assertEquals(1.5, plainDigits("\u0661\u066B\u0665").toDouble(), 0.0)
        assertEquals("-7,5 min", plainDigits("-7,5 min"))
    }
}
