package com.tvcaster.app.proxy

import org.junit.Assert.assertEquals
import org.junit.Test

class RangeParserTest {

    @Test
    fun parsesExplicitOpenEndedAndSuffixByteRanges() {
        assertEquals(
            ParsedRange.Satisfiable(0L, 499L),
            RangeParser.parse("bytes=0-499", 1_000L)
        )
        assertEquals(
            ParsedRange.Satisfiable(500L, 999L),
            RangeParser.parse("bytes=500-", 1_000L)
        )
        assertEquals(
            ParsedRange.Satisfiable(800L, 999L),
            RangeParser.parse("bytes=-200", 1_000L)
        )
        assertEquals(
            ParsedRange.Satisfiable(900L, 999L),
            RangeParser.parse("bytes=900-5000", 1_000L)
        )
        assertEquals(ParsedRange.None, RangeParser.parse(null, 1_000L))
    }

    @Test
    fun rejectsInvalidOrUnsatisfiableRanges() {
        assertEquals(ParsedRange.Invalid, RangeParser.parse("bytes=1000-1200", 1_000L))
        assertEquals(ParsedRange.Invalid, RangeParser.parse("bytes=500-200", 1_000L))
        assertEquals(ParsedRange.Invalid, RangeParser.parse("bytes=0-10,20-30", 1_000L))
        assertEquals(ParsedRange.Invalid, RangeParser.parse("items=0-10", 1_000L))
        assertEquals(ParsedRange.Invalid, RangeParser.parse("bytes=-0", 1_000L))
    }

    @Test
    fun buildsValidContentRangeHeaders() {
        assertEquals("bytes 0-499/1000", RangeParser.buildContentRange(0L, 499L, 1_000L))
        assertEquals("bytes 0-499/*", RangeParser.buildContentRange(0L, 499L, null))
        assertEquals("bytes */1000", RangeParser.buildUnsatisfiableContentRange(1_000L))
    }
}
