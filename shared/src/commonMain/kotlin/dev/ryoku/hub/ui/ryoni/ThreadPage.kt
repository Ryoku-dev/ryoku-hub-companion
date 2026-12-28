package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ThreadPage(entry:ThreadItem,project:String,chat:Transcript?,editor:ThreadEditor,list:LazyListState,
               back:()->Unit,sidebar:()->Unit,older:()->Unit,retry:()->Unit,error:String?,
               requests:List<Review>,why:String,reply:(Review,Reply)->Unit,
               saved:String="",notice:String="",empty:String="",
               pendingTurns:List<PendingTurn> = emptyList(),pendingAction:(PendingTurn,String)->Unit={_,_->},
               browse:(()->Unit)?=null,changes:ChangesEntry?=null,
               snoozes:()->List<SnoozeChoice> = {emptyList()},
               attachments:@Composable ()->Unit) {
    val scope=rememberCoroutineScope()
    val focus=remember { FocusRequester() }
    val searchFocus=remember { FocusRequester() }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var match by remember { mutableIntStateOf(0) }
    val progress=chat?.progress ?: ProgressInfo()
    val messages=remember(chat?.turns) { chat?.turns.orEmpty().transcriptRows() }
    // A turn the computer took is the one being answered, so it stays above the answer; what the phone
    // still holds stands at the very end.
    val (sent,held)=pendingTurns.partition { it.state==PendingState.Sent }
    val newest=held.lastOrNull { it.state==PendingState.Waiting }?.id
    // The waiting turns are the person's own words, so finding in the chat runs over them too.
    val seeking=remember(messages,pendingTurns) {
        messages+(sent+held).map { Turn("pending/"+it.id,true,it.text,"") }
    }
    val matches=remember(seeking,query) {
        if (query.isBlank()) emptyList() else seeking.asReversed().filter { it.text.contains(query,true) }.map {it.id}
    }
    val highlight=matches.getOrNull(match)
    val busy=chat?.busy==true
    val pending=editor.pending
    val pinned by remember(list) { derivedStateOf {list.firstVisibleItemIndex==0 && list.firstVisibleItemScrollOffset<48} }
    var follow by remember(list) { mutableStateOf(pinned) }
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress }.collect { scrolling ->
            if (!scrolling) follow=list.firstVisibleItemIndex==0 && list.firstVisibleItemScrollOffset<48
        }
    }
    val hasWork=progress.tools.isNotEmpty() || progress.plan.isNotEmpty() || busy || progress.error.isNotEmpty()
    val extra=(if (hasWork) 1 else 0)+(if (requests.isNotEmpty()) 1 else 0)+(if (chat?.stream?.isNotBlank()==true) 1 else 0)
    fun insert(text:String) {
        editor.edit(text)
        searching=false
        query=""
        focus.requestFocus()
    }
    fun closeSearch() { searching=false;query="" }
    BackHandler(searching,{ closeSearch() })
    val design=form
    val arrival=remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        arrival.animateTo(1f,tween(design.duration,easing=design.curve))
    }
    Column(Modifier.fillMaxSize().graphicsLayer {
        alpha=arrival.value
        translationX=(1f-arrival.value)*(if (design.style==Design.Material) 30.dp else 14.dp).toPx()
    }) {
        ThreadBar(entry,project,editor,if (searching) ::closeSearch else back,sidebar,refresh=retry,search={
            searching=!searching; query=""; match=0
        },info=progress,browse=browse,changes=changes,
            moves=ThreadMoves(editor.version,why.isEmpty(),snoozes),busy=busy,asked=requests.isNotEmpty())
        if (searching) {
            LaunchedEffect(Unit) { searchFocus.requestFocus() }
            OutlinedTextField(query,{query=it;match=0},Modifier.fillMaxWidth().padding(horizontal=12.dp)
                .focusRequester(searchFocus),placeholder={Text(tr("Find in this chat"))},singleLine=true,shape=form.panel,
                trailingIcon={
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        if (query.isNotBlank()) Text(if (matches.isEmpty()) "0" else "${match+1}/${matches.size}",style=type.labelMedium)
                        if (matches.size>1) {
                            IconButton({match=(match+1)%matches.size}) {Icon(icons.ExpandLess,tr("Earlier match"))}
                            IconButton({match=(match+matches.lastIndex)%matches.size}) {Icon(icons.ExpandMore,tr("Later match"))}
                        }
                        IconButton(::closeSearch) {Icon(icons.Close,tr("Close search"))}
                    }
                })
            LaunchedEffect(highlight,extra) {
                if (matches.isNotEmpty() && match>matches.lastIndex) match=matches.lastIndex
                if (highlight!=null) {
                    val up=seeking.lastIndex-seeking.indexOfFirst { it.id==highlight }
                    list.animateScrollToItem(if (up<held.size) up else extra+up)
                }
            }
        }
        if (error!=null) WorkFailure(error,retry)
        val narrow=cramped()
        if (!narrow && (saved.isNotBlank() || notice.isNotBlank())) Surface(
            Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=6.dp),shape=form.panel,color=colors.surfaceContainer) {
            Column(Modifier.padding(horizontal=12.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                if (notice.isNotBlank()) Text(notice,style=type.bodyMedium)
                if (saved.isNotBlank()) Text(saved,style=type.labelMedium,color=colors.onSurfaceVariant)
            }
        }
        if (pending || (chat==null && error==null && empty.isBlank())) LinearProgressIndicator(Modifier.fillMaxWidth())
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (chat==null && empty.isNotBlank() && pendingTurns.isEmpty()) RyoniIntro(empty) {
                Action(tr("Back"),Icons.AutoMirrored.Outlined.ArrowBack,onClick=back)
            } else if (chat!=null && messages.isEmpty() && pendingTurns.isEmpty() && extra==0 && !searching) {
                RyoniIntro(tr("What are we working on?")) {
                    if (editor.draft.isBlank() && editor.media.count==0 && !editor.pending)
                        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            for ((title,prompt,icon) in listOf(
                                Triple(tr("Review"),"Review the latest changes",icons.RateReview),
                                Triple(tr("Debug"),"Help me trace a bug",icons.BugReport),
                                Triple(tr("Plan"),"Plan a new feature",icons.Checklist)
                            )) OutlinedButton({ insert("$prompt ") },shape=form.action,
                                contentPadding=PaddingValues(horizontal=12.dp)) {
                                Icon(icon,null,Modifier.size(18.dp))
                                Text(title,Modifier.padding(start=5.dp))
                            }
                        }
                }
            } else LazyColumn(Modifier.fillMaxSize(),state=list,reverseLayout=true,contentPadding=PaddingValues(horizontal=18.dp,vertical=14.dp),
                verticalArrangement=Arrangement.spacedBy(14.dp,Alignment.Top)) {
                // With several waiting turns only the newest one says it all; the rest keep a clock.
                fun rows(turns:List<PendingTurn>) = items(turns.asReversed(),key={"pending/"+it.id}) { turn ->
                    PendingRow(turn,busy && requests.isEmpty(),turn.state!=PendingState.Waiting||turn.id==newest,pendingAction)
                }
                rows(held)
                if (requests.isNotEmpty()) item("requests") {
                    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        for (item in requests) ReviewCard(item,why,!pending && error==null,reply,computer=editor.name)
                        RequestsNote(why)
                    }
                }
                // Gone as soon as something waits to go: a second tap would send the same words twice.
                val broken=chat?.again()?.takeIf { pendingTurns.isEmpty() && requests.isEmpty() }
                if (hasWork) item("work") { ProgressLine(progress,chat?.status.orEmpty(),busy,asked=requests.isNotEmpty(),
                    again=broken?.let { words -> ({ follow=true; list.requestScrollToItem(0); editor.action(ThreadAction("again",words)) }) },
                    enabled=!pending) }
                if (chat?.stream?.isNotBlank()==true) item("stream") {
                    Column {
                        Author("")
                        SelectionContainer { RyoniText(chat.stream) }
                    }
                }
                rows(sent)
                items(messages.asReversed(),key={it.id}) { turn ->
                    TurnRow(turn,highlight==turn.id,editor,::insert)
                }
                if (chat?.more==true) item("earlier") {
                    WhyOff(editor.whyNot("older"),tr("Earlier messages")) {
                        TextButton(older,enabled=!pending && editor.allows("older"),modifier=Modifier.fillMaxWidth()) {Text(tr("Earlier messages"))}
                    }
                }
            }
            androidx.compose.animation.AnimatedVisibility(!pinned && messages.isNotEmpty(),Modifier.align(Alignment.BottomEnd).padding(10.dp)) {
                SmallFloatingActionButton({scope.launch {list.animateScrollToItem(0)}},shape=form.action,
                    containerColor=colors.surfaceContainerHighest) { Icon(icons.ArrowDownward,tr("Jump to latest")) }
            }
        }
        LaunchedEffect(messages.lastOrNull()?.id,extra,chat?.stream?.length) {
            if (follow && !searching && !list.isScrollInProgress && messages.isNotEmpty()) list.scrollToItem(0)
        }
        if (!narrow) changes?.let { ChangesStrip(it) }
        Composer(entry,chat,editor.copy(action={ request ->
            if (request.name in listOf("send","queue","steer")) {
                follow=true
                searching=false
                query=""
                list.requestScrollToItem(0)
            }
            editor.action(request)
        }),focus,attachments)
    }
}

@Composable
private fun ThreadBar(entry:ThreadItem,project:String,editor:ThreadEditor,back:()->Unit,sidebar:()->Unit,
                      refresh:()->Unit,search:()->Unit,info:ProgressInfo,browse:(()->Unit)?,
                      changes:ChangesEntry?=null,moves:ThreadMoves=ThreadMoves(),busy:Boolean=false,asked:Boolean=false) {
    var menu by remember { mutableStateOf(false) }
    val pick=threadMovePicker({ moves }) { _,action -> editor.action(action) }
    val row=entry.asOpen(busy,asked)
    val permission=when (entry.permission) { "full"->tr("Full access"); "read-only"->tr("Read only"); "ask"->tr("Ask"); else->"" }
    Row(Modifier.fillMaxWidth().padding(horizontal=4.dp,vertical=1.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        IconButton(back) {Icon(Icons.AutoMirrored.Outlined.ArrowBack,tr("Back to workspace"))}
        Column(Modifier.weight(1f).padding(vertical=2.dp)) {
            Row(Modifier.clip(form.panel).clickable { sidebar() }.heightIn(min=40.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(entry.title,Modifier.weight(1f,fill=false),style=type.titleMedium,maxLines=1,
                    overflow=TextOverflow.Ellipsis)
                Icon(icons.ExpandMore,tr("Switch thread"),Modifier.size(18.dp),tint=colors.onSurfaceVariant)
            }
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                Icon(icons.FolderOpen,null,Modifier.size(14.dp),tint=colors.primary)
                Text(listOf(project,permission).filter(String::isNotBlank).joinToString("  ·  "),style=type.labelMedium,
                    modifier=Modifier.weight(1f,fill=false),color=colors.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
        }
        if (browse!=null) IconButton(browse) { Icon(icons.FolderOpen,tr("Project files")) }
        Box {
            IconButton({menu=true}) { Icon(icons.MoreHoriz,tr("Thread actions")) }
            DropdownMenu(menu,{menu=false},shape=form.panel) {
                if (info.limit>0) Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    Text(trf("%s / %s tokens",info.used,info.limit),style=type.bodySmall)
                    LinearProgressIndicator(progress={(info.used.toFloat()/info.limit).coerceIn(0f,1f)},modifier=Modifier.width(164.dp))
                }
                if (moves.version>=2 && info.filling()) MenuWhy(editor.whyNot("compact"),tr("Shorten the conversation"),{menu=false}) {
                    DropdownMenuItem({Text(tr("Shorten the conversation"))},{menu=false;editor.action(ThreadAction("compact"))},
                        enabled=!busy && !asked && editor.allows("compact") && !editor.pending,
                        leadingIcon={Icon(icons.Compress,null)})
                }
                DropdownMenuItem({Text(tr("Switch thread"))},{menu=false;sidebar()},leadingIcon={Icon(icons.Forum,null)})
                DropdownMenuItem({Text(tr("Find in chat"))},{menu=false;search()},leadingIcon={Icon(icons.Search,null)})
                if (changes!=null) MenuWhy(changes.reason,tr("Changes"),{menu=false}) {
                    DropdownMenuItem({Text(tr("Changes"))},{menu=false;changes.open()},
                        enabled=changes.enabled,leadingIcon={Icon(icons.Difference,null)})
                }
                DropdownMenuItem({Text(tr("Refresh"))},{menu=false;refresh()},leadingIcon={Icon(icons.Refresh,null)})
                HorizontalDivider()
                ThreadMoveItems(row,moves.version,{ !editor.pending },editor::whyNot,{ menu=false }) { menu=false; pick(row,it) }
            }
        }
    }
}

@Composable
private fun Author(time:String) {
    Row(Modifier.padding(bottom=8.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        RyoniMark(colors.primary,Modifier.size(18.dp))
        Text("Ryoni",style=type.labelLarge)
        if (time.isNotBlank()) Text(time,style=type.labelMedium,color=colors.onSurfaceVariant)
    }
}

@Composable
private fun TurnRow(turn:Turn,highlight:Boolean,editor:ThreadEditor,insert:(String)->Unit) {
    val mine=turn.mine
    var expanded by remember(turn.id) { mutableStateOf(false) }
    val long=mine && (turn.text.length>540 || turn.text.count {it=='\n'}>8)
    val shade=if (highlight) colors.primaryContainer else if (mine) colors.surfaceContainerHigh else Color.Transparent
    Column(Modifier.fillMaxWidth(),horizontalAlignment=if (mine) Alignment.End else Alignment.Start) {
        if (!mine && turn.text.isNotBlank()) Author(turn.time)
        if (turn.tools.isNotEmpty()) ActivitySteps(turn.tools,false)
        if (turn.stopped && turn.text.isBlank()) Text(tr("Stopped"),Modifier.padding(top=6.dp),
            style=type.labelMedium,color=colors.onSurfaceVariant)
        if (turn.text.isNotBlank()) {
            if (mine) BoxWithConstraints(Modifier.fillMaxWidth(),contentAlignment=Alignment.TopEnd) {
                Surface(shape=form.shape(form.dialog),color=shade,modifier=Modifier.widthIn(max=maxWidth*.90f)) {
                Column(Modifier.animateContentSize(tween(form.duration,easing=form.curve)).padding(horizontal=15.dp,vertical=11.dp)) {
                    SelectionContainer {
                        Text(turn.text,style=type.bodyLarge.copy(lineHeight=25.sp),maxLines=if (long && !expanded) 6 else Int.MAX_VALUE,
                            overflow=TextOverflow.Ellipsis)
                    }
                    if (long) TextButton({expanded=!expanded}) {Text(if(expanded) tr("Show less") else tr("Show more"))}
                }
                }
            } else Box(Modifier.fillMaxWidth().background(shade,form.panel)) {
                SelectionContainer { RyoniText(turn.text) }
            }
            Row(Modifier.padding(top=2.dp),verticalAlignment=Alignment.CenterVertically) {
                CompositionLocalProvider(LocalContentColor provides colors.onSurfaceVariant) {
                    val note=listOf(if (mine) turn.time else "",if (turn.stopped) tr("Stopped") else "")
                        .filter(String::isNotBlank).joinToString("  ·  ")
                    if (note.isNotEmpty()) Text(note,Modifier.padding(end=4.dp),style=type.labelMedium)
                    var copied by remember(turn.text) { mutableStateOf(false) }
                    if (copied) LaunchedEffect(Unit) { kotlinx.coroutines.delay(1600); copied=false }
                    IconButton({editor.copy(turn.text); copied=true},Modifier.size(48.dp)) {
                        Crossfade(copied,animationSpec=tween(form.press)) {
                            if (it) Icon(icons.Check,tr("Copied"),Modifier.size(18.dp),tint=colors.primary)
                            else Icon(icons.ContentCopy,tr("Copy message"),Modifier.size(18.dp))
                        }
                    }
                    if (mine) IconButton({insert(turn.text)},Modifier.size(48.dp),enabled=editor.draft.isEmpty() && !editor.pending) {
                        Icon(icons.Edit,tr("Reuse message"),Modifier.size(17.dp))
                    } else {
                        IconButton({insert(editor.draft.quoteInDraft(turn.text))},Modifier.size(48.dp),enabled=!editor.pending) {
                            Icon(Icons.AutoMirrored.Outlined.Reply,tr("Quote reply"),Modifier.size(19.dp))
                        }
                        IconButton({editor.share(turn.text)},Modifier.size(48.dp)) { Icon(icons.Share,tr("Share reply"),Modifier.size(17.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProgressLine(info:ProgressInfo,status:String,busy:Boolean,asked:Boolean,again:(()->Unit)?=null,
                         enabled:Boolean=true) {
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        if (busy && !asked) Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            CircularProgressIndicator(Modifier.size(15.dp),strokeWidth=2.dp)
            Text(status.ifBlank {tr("Working…")},style=type.labelLarge,color=colors.primary)
        }
        if (info.tools.isNotEmpty()) ActivitySteps(info.tools.held(asked),false)
        if (info.plan.isNotEmpty()) ActivitySteps(info.plan,true)
        if (info.error.isNotEmpty()) Text(info.error,style=type.bodyMedium,color=colors.error)
        if (again!=null) OutlinedButton(again,enabled=enabled,shape=form.action) {
            Icon(icons.Refresh,null,Modifier.size(18.dp))
            Text(tr("Try again"),Modifier.padding(start=6.dp))
        }
    }
}

// A turn the outbox still holds, shown as the person's own and a little quieter, because the computer
// has not answered for it yet. Tap opens what fits: send it now, take the words back, drop it.
@Composable
internal fun PendingRow(turn:PendingTurn,busy:Boolean,full:Boolean,action:(PendingTurn,String)->Unit) {
    var menu by remember(turn.id) { mutableStateOf(false) }
    val line=pendingLine(turn)
    val ink=if (turn.state==PendingState.Failed) colors.error else colors.onSurfaceVariant
    Column(Modifier.fillMaxWidth().alpha(.92f),horizontalAlignment=Alignment.End) {
        BoxWithConstraints(Modifier.fillMaxWidth(),contentAlignment=Alignment.TopEnd) {
            Surface(shape=form.shape(form.dialog),color=colors.surfaceContainerHigh,onClick={menu=true},
                modifier=Modifier.widthIn(max=maxWidth*.90f)) {
                Column(Modifier.padding(horizontal=15.dp,vertical=11.dp),
                    verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    if (turn.text.isBlank()) Row(horizontalArrangement=Arrangement.spacedBy(7.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        Icon(icons.Image,null,Modifier.size(17.dp),tint=colors.onSurfaceVariant)
                        Text(pendingFiles(turn),style=type.bodyLarge,color=colors.onSurfaceVariant)
                    } else SelectionContainer { Text(turn.text,style=type.bodyLarge.copy(lineHeight=25.sp)) }
                    if (!full) Row(verticalAlignment=Alignment.CenterVertically) {
                        Icon(icons.Schedule,line,Modifier.size(15.dp),tint=ink)
                        Icon(icons.ExpandMore,tr("Message options"),Modifier.size(18.dp),tint=ink)
                    } else Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        if (pendingRuns(turn.state,busy))
                            CircularProgressIndicator(Modifier.size(12.dp),strokeWidth=2.dp,color=ink)
                        else when (turn.state) {
                            PendingState.Sent -> Icon(icons.Check,null,Modifier.size(14.dp),tint=ink)
                            PendingState.Failed -> Icon(icons.ErrorOutline,null,Modifier.size(14.dp),tint=ink)
                            else -> Icon(icons.Schedule,null,Modifier.size(14.dp),tint=ink)
                        }
                        Text(line,Modifier.weight(1f,fill=false),style=type.labelMedium,color=ink)
                        if (turn.state!=PendingState.Sent)
                            Icon(icons.ExpandMore,tr("Message options"),Modifier.size(18.dp),tint=ink)
                    }
                }
            }
        }
        Box {
            DropdownMenu(menu,{menu=false},shape=form.panel) {
                if (turn.state==PendingState.Unsure) Text(pendingDoubt(turn),
                    Modifier.padding(horizontal=16.dp,vertical=8.dp).widthIn(max=280.dp),
                    style=type.bodySmall,color=colors.onSurfaceVariant)
                for (option in pendingOptions(turn)) DropdownMenuItem({Text(when(option) {
                    "send" -> tr("Send now")
                    "again" -> tr("Send again")
                    "edit" -> tr("Edit")
                    "copy" -> tr("Copy")
                    else -> tr("Remove")
                })},{menu=false;action(turn,option)},leadingIcon={Icon(when(option) {
                    "again" -> icons.Refresh
                    "edit" -> icons.Edit
                    "copy" -> icons.ContentCopy
                    "remove" -> icons.Delete
                    else -> icons.ArrowUpward
                },null)})
            }
        }
    }
}

@Composable
private fun ActivitySteps(items:List<WorkStep>,plan:Boolean) {
    var expanded by remember { mutableStateOf(false) }
    val failure=items.any { it.failed }
    val title=when {
        plan -> trf("Plan  %d / %d",items.count { it.done },items.size)
        items.size==1 -> items.first().name.replaceFirstChar { it.uppercase() }
        else -> trf("%d actions",items.size)
    }
    val summary=remember(items,plan) { if (plan) items.firstOrNull { it.active }?.name.orEmpty() else items.activitySummary() }
    val refused=items.any { it.denied }
    val tint=if (failure) colors.error else colors.onSurfaceVariant
    val angle by animateFloatAsState(if (expanded) 180f else 0f,tween(form.press,easing=form.curve))
    Column(Modifier.fillMaxWidth().clip(form.panel).background(colors.surfaceContainer)) {
        Row(Modifier.fillMaxWidth().clickable(role=Role.Button) {expanded=!expanded}
            .semantics { stateDescription=if (expanded) tr("Expanded") else tr("Collapsed") }
            .heightIn(min=if (form.style==Design.Material) 56.dp else 48.dp).padding(horizontal=12.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            Icon(when {failure->icons.ErrorOutline;refused->icons.Block;plan->icons.Checklist;else->icons.Terminal},null,Modifier.size(18.dp),tint=tint)
            Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Text(title,style=type.labelLarge,maxLines=1,overflow=TextOverflow.Ellipsis,
                    modifier=Modifier.weight(1f,fill=false))
                if (items.size>1 || failure || refused || items.first().active || items.first().waiting) Text(summary,Modifier.weight(1.4f),
                    style=type.bodySmall,color=tint,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            Icon(icons.ExpandMore,tr("Activity details"),Modifier.size(19.dp).graphicsLayer { rotationZ=angle },tint=tint)
        }
        val timing=tween<androidx.compose.ui.unit.IntSize>(if (form.style==Design.Lithic) 200 else form.duration,easing=form.curve)
        androidx.compose.animation.AnimatedVisibility(expanded,enter=expandVertically(timing),exit=shrinkVertically(timing)) {
            Column(Modifier.fillMaxWidth().padding(horizontal=12.dp).padding(bottom=12.dp),
                verticalArrangement=Arrangement.spacedBy(8.dp)) {
                HorizontalDivider(color=colors.outlineVariant)
                val rows=remember(items,plan) { if (plan) items.map { it to 1 } else items.stepRuns() }
                for ((item,count) in rows) {
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        Icon(when {
                            item.failed -> icons.ErrorOutline
                            item.denied -> icons.Block
                            item.done -> icons.Check
                            item.active -> icons.Timelapse
                            item.waiting -> icons.Schedule
                            else -> icons.RadioButtonUnchecked
                        },item.state.takeUnless { item.denied },Modifier.size(17.dp),tint=when {
                            item.failed -> colors.error
                            item.active || item.waiting -> colors.primary
                            else -> colors.onSurfaceVariant
                        })
                        Text(item.name,Modifier.weight(1f),style=type.bodyMedium)
                        if (item.denied) Text(tr("Refused"),style=type.labelMedium,color=colors.onSurfaceVariant)
                        if (count>1) Text("×$count",style=type.labelMedium,color=colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
