package dev.ryoku.hub.ryoni

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class SnoozeTimesTest {
    private val zone=ZoneId.of("Europe/Berlin")
    private fun at(day:Int,hour:Int,minute:Int=0) = ZonedDateTime.of(2026,12,day,hour,minute,0,0,zone)
    private fun untils(now:ZonedDateTime,version:Int=dedupVersion) = snoozeChoices(version,now).map { it.until }
    private fun ms(time:ZonedDateTime) = time.toInstant().toEpochMilli()

    // 16 December 2026 is a Wednesday.
    @Test fun aMorningOffersEveryTime() {
        assertEquals(listOf(0L,ms(at(16,18)),ms(at(17,9)),ms(at(21,9))),untils(at(16,8)))
    }

    @Test fun aTimeThatPassedIsNotOffered() {
        assertEquals(listOf(0L,ms(at(17,9)),ms(at(21,9))),untils(at(16,18)))
    }

    @Test fun aSundayNamesMondayMorningOnce() {
        assertEquals(listOf(0L,ms(at(21,9))),untils(at(20,19)))
    }

    @Test fun anOlderDesktopOnlyCountsTheHour() {
        assertEquals(listOf(0L),untils(at(16,8),1))
    }
}
