package dev.ryoku.hub.ryoni

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import dev.ryoku.hub.ui.SnoozeChoice
import java.time.DayOfWeek
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.TemporalAdjusters

// The times a thread can sleep until, counted on the phone's clock, only the ones still ahead. The
// hour carries no time of its own so the computer counts it, and an older desktop takes nothing else.
internal fun snoozeChoices(version:Int,now:ZonedDateTime=ZonedDateTime.now()):List<SnoozeChoice> {
    val hour=SnoozeChoice(tr("1 hour"),0L)
    if (version<dedupVersion) return listOf(hour)
    val day=now.toLocalDate()
    fun at(words:(String)->String,time:ZonedDateTime) =
        SnoozeChoice(words(time.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))),time.toInstant().toEpochMilli())
            .takeIf { time.isAfter(now) }
    val evening=at({ trf("This evening %s",it) },day.atTime(18,0).atZone(now.zone))
    val morning=at({ trf("Tomorrow %s",it) },day.plusDays(1).atTime(9,0).atZone(now.zone))
    val week=at({ trf("Next week, Monday %s",it) },
        day.with(TemporalAdjusters.next(DayOfWeek.MONDAY)).atTime(9,0).atZone(now.zone))
    // On a Sunday next week's Monday is tomorrow, which needs saying once.
    return listOfNotNull(hour,evening,morning,week).distinctBy { it.until }
}
