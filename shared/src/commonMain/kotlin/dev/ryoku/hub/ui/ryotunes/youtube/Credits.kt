package dev.ryoku.hub.ui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private val channelSuffix = Regex("(?i)(?: - Topic|VEVO)$")
private val videoSuffix = Regex("""(?i)\s*[\[(](?:official\s+)?(?:music video|video|audio|lyric(?:s| video)?|visuali[sz]er|hd|4k)[\])]""")
private fun String.key() = lowercase().filter(Char::isLetterOrDigit)
private fun RyoTrack.channel() = artist.replace(channelSuffix, "").trim()
private fun RyoTrack.name() = title.replace(videoSuffix,"").trim().let {
    if (" - " in it && it.substringBefore(" - ").key() == channel().key()) it.substringAfter(" - ") else it
}

internal fun RyoTrack.sameRecording(other: RyoTrack) = name().key().isNotEmpty() && channel().key().isNotEmpty() &&
    name().key() == other.name().key() && channel().key() == other.channel().key()

internal fun RyoTrack.withCredits(sources: List<RyoTrack>): RyoTrack {
    val source = sources.find { it.youtubeId == youtubeId && youtubeId != null }
        ?: sources.find { sameRecording(it) } ?: return this
    val newArt = source.art.takeIf { it.contains("googleusercontent.com/") || it.contains("yt3.ggpht.com/") }
    return copy(artist = artist.ifBlank { source.artist },artistId = artistId.ifBlank { source.artistId },
        album = album.ifBlank { source.album },albumId = albumId.ifBlank { source.albumId },
        art = if (art.isBlank() || art.contains("ytimg.com/")) newArt ?: art else art)
}

internal suspend fun RyoSession.recordings(song: RyoTrack) =
    youtube(YouTubeSection.Songs,"${song.name()} ${song.channel()}".trim()).songs

internal suspend fun RyoSession.refreshCredits(song: RyoTrack) {
    val id = song.youtubeId ?: return
    if (song.id in sheets.credits ||
        (song.album.isNotBlank() && song.albumId.isNotBlank() && song.artistId.isNotBlank() && song.art.isNotBlank() && !song.art.contains("ytimg.com/"))) return
    delay(420)
    val updated = try {
        val candidate = if (song.album.isBlank() && song.albumId.isNotBlank()) song
            else song.withCredits(recordings(song))
        if (candidate.album.isBlank() && candidate.albumId.isNotBlank()) {
            val release = youtube(YouTubeSection.Collection,candidate.albumId)
            candidate.withCredits(release.songs).let { it.copy(album = it.album.ifBlank { release.heading }) }
        } else if (candidate.album.isBlank() && !candidate.video) {
            candidate.withCredits(youtube(YouTubeSection.Radio,id).songs.take(1))
        } else candidate
    } catch (e: CancellationException) { throw e }
    catch (_: Exception) { return }
    if (updated == song) return
    if (sheets.credits.size >= 50) sheets.credits.remove(sheets.credits.keys.first())
    sheets.credits[song.id] = updated
}

fun RyoTrack.matchingVideo(candidates: List<RyoTrack>): RyoTrack? =
    candidates.firstOrNull { it.video && it.youtubeId != null && it.durationMs in 1..1_800_000L &&
        sameRecording(it) && (durationMs == 0L || kotlin.math.abs(durationMs - it.durationMs) <= 60_000L) }
