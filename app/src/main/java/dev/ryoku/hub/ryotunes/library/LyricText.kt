package dev.ryoku.hub.ryotunes.library

import dev.ryoku.hub.ui.RyoLine
import java.io.InputStream
import java.io.InputStreamReader

private const val maxText = 256 * 1024
private const val maxLines = 5000
private val stamp = Regex("""\[(\d{1,4}):([0-5]\d)(?:[.:](\d{1,3}))?]""")
private val offset = Regex("""(?im)^[ \t]*\[offset:[ \t]*([+-]?\d{1,9})][ \t]*$""")
private val tag = Regex("""(?i)\[(?:ar|al|ti|au|by|length|offset|re|ve|tool|la|id):.*]""")
private val word = Regex("""<\d{1,4}:[0-5]\d(?:\.\d{1,3})?>""")

internal fun InputStream.lyricText(limit: Int = maxText): String {
    val reader = InputStreamReader(this, Charsets.UTF_8.newDecoder())
    val chars = CharArray(limit + 1)
    var used = 0
    while (used < chars.size) {
        val count = reader.read(chars, used, chars.size - used)
        if (count < 0) break
        used += count
    }
    require(used <= limit)
    val text = String(chars, 0, used).removePrefix("\uFEFF")
    require(text.none { it.isISOControl() && it !in "\t\n\r" })
    return text
}

internal fun parseLyrics(text: String): List<RyoLine> {
    if (text.length > maxText) return emptyList()
    val adjust = offset.find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
    val lines = mutableListOf<RyoLine>()
    for (raw in text.removePrefix("\uFEFF").lineSequence()) {
        val line = raw.trim()
        if (line.isEmpty() || tag.matches(line)) continue
        if (lines.size >= maxLines) break
        if (!stamp.matchesAt(line, 0)) {
            lines.add(RyoLine(line))
            continue
        }
        val body = line.replace(stamp, "").replace(word, "").trim()
        if (body.isEmpty()) continue
        for (match in stamp.findAll(line)) {
            val (minute, second, fraction) = match.destructured
            val ms = minute.toLong() * 60000 + second.toLong() * 1000 + fraction.padEnd(3, '0').toLong()
            lines.add(RyoLine(body, (ms - adjust).coerceAtLeast(0)))
            if (lines.size >= maxLines) break
        }
    }
    return if (lines.any { it.timeMs != null }) lines.filter { it.timeMs != null }.sortedBy { it.timeMs }
        else lines
}

internal fun id3Lyrics(id: String, data: ByteArray): List<RyoLine> {
    val synced = id == "SYLT" || id == "SLT"
    if (!synced && id != "USLT" && id != "ULT") return emptyList()
    if (data.size !in 6..maxText || (synced && data[4].toInt() != 2)) return emptyList()
    var cursor = if (synced) 6 else 4
    val charset = when (data[0].toInt()) {
        0 -> Charsets.ISO_8859_1
        1 -> if (data.getOrNull(cursor)?.toInt() == -1) Charsets.UTF_16LE else Charsets.UTF_16
        2 -> Charsets.UTF_16BE
        3 -> Charsets.UTF_8
        else -> return emptyList()
    }
    val width = if (data[0].toInt() in 1..2) 2 else 1
    fun string(): String {
        val start = cursor
        while (cursor + width <= data.size) {
            if (data[cursor].toInt() == 0 && (width == 1 || data[cursor + 1].toInt() == 0)) break
            cursor += width
        }
        val value = String(data, start, cursor - start, charset).removePrefix("\uFEFF")
        cursor += width
        return value
    }
    string()
    if (cursor >= data.size) return emptyList()
    if (!synced) return parseLyrics(string())
    val lines = mutableListOf<RyoLine>()
    while (cursor < data.size && lines.size < maxLines) {
        val text = string().trim()
        if (cursor + 4 > data.size) break
        var time = 0L
        repeat(4) { time = (time shl 8) or (data[cursor++].toLong() and 255) }
        if (text.isNotEmpty()) lines.add(RyoLine(text, time))
    }
    return lines.sortedBy { it.timeMs }
}
