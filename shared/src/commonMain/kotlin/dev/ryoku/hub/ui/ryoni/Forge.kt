package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.CallMerge
import androidx.compose.material.icons.automirrored.outlined.CallSplit
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

data class ForgeFilter(val pulls: Boolean = false, val state: String = "open", val query: String = "") {
    val states get() = if (pulls) listOf("open","closed","merged","all") else listOf("open","closed","all")
    val validQuery get() = query.length <= 260 && query.none { it.isISOControl() } &&
        query.count { !it.isLowSurrogate() } <= 130
}

data class ForgeItem(val number: Int, val title: String, val state: String, val author: String, val updated: String,
                     val comments: Int, val labels: List<String>, val draft: Boolean, val url: String = "",
                     val checks:String="",val checkCount:Int=0,val review:String="",val merge:String="",
                     val head:String="",val base:String="",val additions:Int=0,val deletions:Int=0,val changedFiles:Int=0)
data class ForgeComment(val id: String, val author: String, val body: String, val at: String, val date: String)
data class ForgeList(val repository: String = "", val items: List<ForgeItem> = emptyList(), val page: Int = 0,
                     val more: Boolean = false, val total: Int = -1)
data class ForgeDetail(val item: ForgeItem, val body: String = "", val comments: List<ForgeComment> = emptyList(),
                       val page: Int = 0, val more: Boolean = false, val commentsError: String? = null,val tab:String="conversation")

@Composable
fun ForgeBrowser(
    filter: ForgeFilter, list: ForgeList, detail: ForgeDetail?, loading: Boolean, error: String?,
    change: (ForgeFilter) -> Unit, open: (ForgeItem) -> Unit, browser: (String) -> Unit,
    switchTab:(String)->Unit,discuss:(String)->Unit, back: () -> Unit, refresh: () -> Unit, retry: () -> Unit, more: () -> Unit
) {
    val scroll = rememberLazyListState()
    val focus = LocalFocusManager.current
    val style = form
    LaunchedEffect(filter) { scroll.scrollToItem(0) }
    AnimatedContent(detail,Modifier.fillMaxSize().padding(horizontal = 18.dp),contentKey = { it?.item?.number },
        transitionSpec = {
            val direction = if (targetState == null) -1 else 1
            (slideInHorizontally(tween(style.duration,easing = style.curve)) { direction * it / 10 } +
                fadeIn(tween(style.duration))) togetherWith fadeOut(tween(style.press))
        }) { selected ->
        if (selected == null) {
            LazyColumn(Modifier.fillMaxSize(),state = scroll,contentPadding = PaddingValues(bottom = 24.dp)) {
                item("filters") {
                    Sections(listOf(tr("Issues"),tr("Pull requests")),if (filter.pulls) 1 else 0) {
                        focus.clearFocus()
                        change(ForgeFilter(pulls = it == 1))
                    }
                    ForgeSearch(filter,list,change,refresh)
                }
                items(list.items,key = { it.number }) { row ->
                    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) {
                        focus.clearFocus()
                        open(row)
                    }.padding(vertical = 15.dp,horizontal = 2.dp),horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ForgeRow(row,filter.pulls,false)
                    }
                    HorizontalDivider(color = colors.outlineVariant)
                }
                if (list.items.isEmpty() && !loading && error == null) item {
                    Panel(Modifier.padding(top = 12.dp)) {
                        if (filter.query.isBlank()) Item(icons.Inbox,emptyList(filter),tr("Try a different state."))
                        else Item(icons.SearchOff,noMatches(filter),tr("Clear search"),{ change(filter.copy(query = "")) })
                    }
                }
                item { PageEnd(loading,error,list.more,if (filter.pulls) tr("More pull requests") else tr("More issues"),retry,more) }
            }
        } else {
            val row = selected.item
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp),verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Glyph(Icons.AutoMirrored.Outlined.ArrowBack,tr("Back to list"),back)
                    Text(if (filter.pulls) trf("Pull request #%d",row.number) else trf("Issue #%d",row.number),
                        Modifier.weight(1f),style = type.titleMedium)
                    if (row.url.isNotEmpty()) Glyph(Icons.AutoMirrored.Outlined.OpenInNew,tr("Open on GitHub")) { browser(row.url) }
                    Glyph(icons.Refresh,tr("Refresh discussion"),refresh)
                }
                if (filter.pulls) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        for ((tab,label) in listOf("conversation" to tr("Chat"),"files" to tr("Files"),"checks" to tr("Checks"),"commits" to tr("Commits"))) {
                            FilterChip(selected.tab==tab,{ if (selected.tab!=tab) switchTab(tab) },label={Text(label)},shape=form.action)
                        }
                    }
                }
                val detailScroll=remember(selected.tab) { LazyListState() }
                LazyColumn(Modifier.fillMaxWidth().weight(1f),state=detailScroll,contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        Row(Modifier.padding(top = 8.dp),horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            ForgeRow(row,filter.pulls,true)
                        }
                    }
                    if (selected.tab=="conversation") item {
                        FilledTonalButton({discuss(row.discussion(list.repository,filter.pulls))},shape=form.action) {
                            RyoniMark(colors.onSecondaryContainer,Modifier.size(18.dp))
                            Text(tr("Draft in Ryoni"),Modifier.padding(start=8.dp))
                        }
                    }
                    if (selected.tab=="conversation" && selected.body.isNotBlank()) item {
                        SelectionContainer { RyoniText(selected.body) }
                    }
                    if (selected.page > 0 || selected.comments.isNotEmpty()) item {
                        if (selected.comments.isEmpty() && !selected.more) Section(emptyTab(selected.tab))
                        else if (selected.tab=="conversation") Section(tr("Discussion"))
                    }
                    items(selected.comments,key = { selected.tab+"/"+it.id }) { comment ->
                        if (selected.tab=="files") PatchRow(comment)
                        else Panel(Modifier.animateItem()) {
                            Column(Modifier.padding(14.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(comment.author.ifBlank { tr("Unknown author") },Modifier.weight(1f),
                                        style = type.titleSmall,color = colors.primary)
                                    Text(comment.date,style = type.bodySmall,color = colors.onSurfaceVariant)
                                }
                                SelectionContainer {
                                    if (selected.tab=="conversation") RyoniText(comment.body)
                                    else Text(comment.body,style=type.bodyMedium)
                                }
                            }
                        }
                    }
                    item { PageEnd(loading,error,selected.more,moreTab(selected.tab),retry,more) }
                }
            }
        }
    }
}

@Composable
private fun ForgeSearch(filter: ForgeFilter, list: ForgeList, change: (ForgeFilter) -> Unit, refresh: () -> Unit) {
    val focus = LocalFocusManager.current
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(filter.query,{
            val next = filter.copy(query = it)
            if (next != filter && next.validQuery) change(next)
        },Modifier.weight(1f),singleLine = true,shape = form.panel,
            leadingIcon = { Icon(icons.Search,null) },
            placeholder = { Text(if (filter.pulls) tr("Search pull requests") else tr("Search issues"),maxLines = 1) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            trailingIcon = {
                if (filter.query.isNotEmpty()) IconButton({ change(filter.copy(query = "")) }) {
                    Icon(icons.Close,tr("Clear search"))
                }
            })
        Glyph(icons.Refresh,tr("Refresh list"),refresh)
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box {
            TextButton({ menu = true },shape = form.action) {
                Text(stateLabel(filter.state))
                Icon(icons.ExpandMore,tr("Change state filter"))
            }
            DropdownMenu(menu,{ menu = false },shape = form.panel) {
                filter.states.forEach { state ->
                    DropdownMenuItem(text = { Text(stateLabel(state)) },
                        trailingIcon = { if (state == filter.state) Icon(icons.Check,tr("Selected")) },
                        onClick = {
                            menu = false
                            if (state != filter.state) change(filter.copy(state = state))
                        })
                }
            }
        }
        Text(list.repository,Modifier.weight(1f),maxLines = 1,overflow = TextOverflow.Ellipsis,
            style = type.labelLarge,color = colors.onSurfaceVariant)
        if (list.total >= 0) Text(list.total.toString(),style = type.labelLarge,color = colors.onSurfaceVariant)
    }
}

@Composable
private fun RowScope.ForgeRow(item: ForgeItem, pulls: Boolean, expanded: Boolean) {
    val state = if (item.draft && item.state == "open") tr("Draft") else stateLabel(item.state)
    val symbol: ImageVector = when {
        item.state == "merged" -> Icons.AutoMirrored.Outlined.CallMerge
        item.state == "closed" -> icons.CheckCircleOutline
        pulls -> Icons.AutoMirrored.Outlined.CallSplit
        else -> icons.Adjust
    }
    Icon(symbol,state,tint = if (item.draft || item.state == "closed") colors.onSurfaceVariant else colors.primary)
    Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(item.title,style = if (expanded) type.titleLarge else type.titleMedium,
            maxLines = if (expanded) Int.MAX_VALUE else 3,overflow = TextOverflow.Ellipsis)
        Text(listOf(if (expanded) "" else "#${item.number}",state,item.author,item.updated)
            .filter { it.isNotBlank() }.joinToString(" · "),style = type.bodySmall,color = colors.onSurfaceVariant)
        if (pulls) {
            val signals=listOf(if(item.checkCount>0) if (item.checkCount==1) trf("1 checks · %s",item.checks) else trf("%d checks · %s",item.checkCount,item.checks) else "",
                item.review,item.merge).filter {it.isNotBlank()}.joinToString("  ·  ").replace('_',' ')
            if (signals!="") Text(signals,style=type.labelMedium,color=if (item.checks=="failing") colors.error else colors.primary)
            if (expanded && item.base!="" && item.head!="") {
                Text(item.head+" → "+item.base,style=type.bodyMedium)
                Text(if (item.changedFiles==1) trf("1 files    +%d    −%d",item.additions,item.deletions) else trf("%d files    +%d    −%d",item.changedFiles,item.additions,item.deletions),style=type.labelLarge,color=colors.primary)
            }
        }
        if (item.labels.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (label in item.labels) Text(label,Modifier.background(colors.primaryContainer,form.panel)
                    .padding(horizontal = 9.dp,vertical = 4.dp),color = colors.onPrimaryContainer,style = type.labelSmall)
            }
        }
    }
    if (!expanded && item.comments > 0) {
        Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icons.ChatBubbleOutline,tr("Comments"),Modifier.size(16.dp),tint = colors.onSurfaceVariant)
            Text(item.comments.toString(),style = type.bodySmall,color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun PageEnd(loading: Boolean, error: String?, more: Boolean, label: String,
                    retry: () -> Unit, next: () -> Unit) {
    when {
        loading -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 14.dp))
        error != null -> Column(Modifier.padding(vertical = 12.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(error,style = type.bodyMedium,color = colors.onSurfaceVariant)
            Action(tr("Try again"),icons.Refresh,filled = false,onClick = retry)
        }
        more -> Action(label,filled = false,onClick = next)
    }
}

@Composable
fun NoRepository() {
    Panel(Modifier.padding(18.dp)) {
        Item(icons.FolderOpen,tr("No projects yet"),tr("Open a GitHub repository in Ryoni on your computer."))
    }
}

internal fun ForgeItem.discussion(repo:String,pulls:Boolean):String {
    val target=url.ifBlank { "$repo#$number" }
    return if (pulls) "Review pull request $target and flag any risks."
        else "Investigate issue $target and propose a fix."
}

@Composable
private fun PatchRow(file:ForgeComment) {
    var expanded by remember(file.id) {mutableStateOf(false)}
    val added=colors.primary
    val removed=colors.error
    Panel {
        Row(Modifier.fillMaxWidth().clickable {expanded=!expanded}.padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
            Icon(if(expanded) icons.ExpandLess else icons.ExpandMore,tr("Toggle diff"))
            Column(Modifier.weight(1f).padding(start=8.dp)) {
                Text(file.author,style=type.titleSmall)
                Text(file.date,style=type.labelMedium,color=colors.onSurfaceVariant)
            }
        }
        if (expanded) {
            val patch=remember(file.body,added,removed) {
                buildAnnotatedString {
                    for (line in file.body.lineSequence()) {
                        when {
                            line.startsWith("+") -> withStyle(SpanStyle(color=added)) {appendLine(line)}
                            line.startsWith("-") -> withStyle(SpanStyle(color=removed)) {appendLine(line)}
                            else -> appendLine(line)
                        }
                    }
                }
            }
            SelectionContainer {
                if (file.body.isEmpty()) Text(tr("No text diff available"),Modifier.padding(14.dp))
                else Text(patch,Modifier.horizontalScroll(rememberScrollState()).padding(14.dp),
                    softWrap=false,style=type.bodySmall,fontFamily=FontFamily.Monospace)
            }
        }
    }
}

private fun stateLabel(state: String) = when (state) {
    "open" -> tr("Open\u0004state")
    "closed" -> tr("Closed\u0004state")
    "merged" -> tr("Merged")
    "all" -> tr("All")
    else -> state.replaceFirstChar { it.uppercaseChar() }
}

private fun emptyList(filter: ForgeFilter) = if (filter.pulls) when (filter.state) {
    "open" -> tr("No open pull requests")
    "closed" -> tr("No closed pull requests")
    "merged" -> tr("No merged pull requests")
    else -> tr("No pull requests")
} else when (filter.state) {
    "open" -> tr("No open issues")
    "closed" -> tr("No closed issues")
    else -> tr("No issues")
}

private fun noMatches(filter: ForgeFilter) = if (filter.pulls) when (filter.state) {
    "open" -> tr("No matches in open pull requests")
    "closed" -> tr("No matches in closed pull requests")
    "merged" -> tr("No matches in merged pull requests")
    else -> tr("No matches in pull requests")
} else when (filter.state) {
    "open" -> tr("No matches in open issues")
    "closed" -> tr("No matches in closed issues")
    else -> tr("No matches in issues")
}

private fun emptyTab(tab: String) = when (tab) {
    "conversation" -> tr("No comments yet")
    "files" -> tr("No files yet")
    "checks" -> tr("No checks yet")
    else -> tr("No commits yet")
}

private fun moreTab(tab: String) = when (tab) {
    "conversation" -> tr("More comments")
    "files" -> tr("More files")
    "checks" -> tr("More checks")
    else -> tr("More commits")
}
