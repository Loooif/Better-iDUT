package com.dlut.idut

import com.dlut.idut.data.Des3
import org.junit.Test
import org.junit.Assert.assertEquals

class Des3Test {
    @Test
    fun matchesOfficialDesJs() {
        // 期望值由官方 /cas/comm/js/des.js 的 strEnc 实际运行得出
        assertEquals("3C491C03C7F34DC7", Des3.strEnc("A", "1", "2", "3"))
        assertEquals("854F2FB55ACDE644", Des3.strEnc("AB", "1", "2", "3"))
        assertEquals("50D0FE100D95D3F8", Des3.strEnc("ABCD", "1", "2", "3"))
        assertEquals(
            "50D0FE100D95D3F872DB9989FEDAA014",
            Des3.strEnc("ABCDEFGH", "1", "2", "3")
        )
        assertEquals(
            "675A2C95C6B79BFBF34607A24F5C7595EE217EAC4B466571",
            Des3.strEnc("20251062004", "1", "2", "3")
        )
    }
}
