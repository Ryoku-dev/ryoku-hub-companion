package dev.ryoku.hub.ryoni

import dev.ryoku.hub.link.Bridge
import dev.ryoku.hub.link.json
import dev.ryoku.hub.link.validId
import dev.ryoku.hub.ui.ForgeComment
import dev.ryoku.hub.ui.ForgeDetail
import dev.ryoku.hub.ui.ForgeFilter
import dev.ryoku.hub.ui.ForgeItem
import dev.ryoku.hub.ui.ForgeList
import org.json.JSONObject
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle

internal fun ForgeFilter.path(project: String, page: Int, number: Int?,repo:String="",tab:String="conversation"): String {
    require(validId.matches(project))
    val base = "ryoni/projects/$project/" + if (pulls) "pulls" else "issues"
    if (number != null) {
        require(number > 0 && page in 1..100)
        val path="$base/$number?page=$page"
        if (repo.isEmpty() && tab=="conversation") return path
        require(repositoryName.matches(repo))
        require(tab=="conversation" || (pulls && tab in listOf("files","commits","checks")))
        return path+"&repo="+URLEncoder.encode(repo,"UTF-8")+"&tab="+tab
    }
    require(page in 1..34 && state in states && validQuery)
    return "$base?page=$page&state=$state&q=" + URLEncoder.encode(query.trim(),"UTF-8")
}

internal suspend fun Bridge.forge(path: String) = request(path,"GET",
    write = { connection,_ -> connection.readTimeout = 80_000 }) { input,_ -> input.json() }

private fun displayDate(iso: String): String = try {
    Instant.parse(iso).atZone(ZoneId.systemDefault()).toLocalDate()
        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
} catch (_: DateTimeParseException) { "" }

private val repositoryName = Regex("""[A-Za-z0-9_-][A-Za-z0-9._-]{0,99}/[A-Za-z0-9_-][A-Za-z0-9._-]{0,99}""")

private fun JSONObject.forgeItem(repo: String, pulls: Boolean): ForgeItem {
    val labels = optJSONArray("labels")
    val number = getInt("number").also { require(it > 0) }
    val expected = "https://github.com/$repo/" + (if (pulls) "pull" else "issues") + "/$number"
    val url = optString("url").takeIf { it == expected && repositoryName.matches(repo) }.orEmpty()
    return ForgeItem(number,getString("title"),optString("state").lowercase(),
        optString("author"),displayDate(optString("updated")),optInt("comments").coerceAtLeast(0),
        if (labels == null) emptyList() else List(labels.length()) { labels.getString(it) },optBoolean("draft"),url,
        optString("checks"),optInt("checkCount"),optString("review"),optString("merge"),
        optString("head"),optString("base"),optInt("additions"),optInt("deletions"),optInt("changedFiles"))
}

internal fun ForgeList.withPage(data: JSONObject, page: Int, pulls: Boolean): ForgeList {
    val repo = data.getString("repository")
    require(page == 1 || (page == this.page + 1 && repo == repository))
    val rows = data.getJSONArray("items")
    val entries = List(rows.length()) { rows.getJSONObject(it).forgeItem(repo,pulls) }
    val merged = if (page == 1) entries else items + entries
    return ForgeList(repo,merged.distinctBy { it.number },page,page < 34 && data.optBoolean("more"),
        data.optInt("total",-1))
}

internal fun ForgeDetail.withPage(data: JSONObject, page: Int, repo: String, pulls: Boolean): ForgeDetail {
    require(data.getString("repository") == repo)
    val raw = data.getJSONObject("item")
    val fresh = raw.forgeItem(repo,pulls)
    require(fresh.number == item.number && (page == 1 || page == this.page + 1))
    val failure = data.optString("commentsError").takeIf { it.isNotBlank() }
    val rows = data.getJSONArray("comments")
    val entries = List(rows.length()) { index ->
        val row = rows.getJSONObject(index)
        val at = row.optString("at")
        ForgeComment(row.getString("id").also { require(it.isNotEmpty()) },row.optString("author"),
            row.getString("body"),at,if(tab=="files") at else displayDate(at))
    }
    val merged = if (page == 1 && failure == null) entries else comments + entries
    val unique=merged.distinctBy {it.id}
    return ForgeDetail(fresh,data.optString("body"),if(tab=="conversation") unique.sortedBy { it.at } else unique,
        if (failure == null) page else this.page,page < 100 && data.optBoolean("more"),failure,tab)
}
