package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import dev.ryoku.hub.Pc

@Composable
internal fun Desk(s: HubState, a: Actions) {
    val pc = s.selected?.id ?: return DeskSurface(s,a) {}
    key(pc) {
        val desk = a.desk
        var pack by remember { mutableStateOf(desk.load(pc)) }
        fun save(next: DeskPack) {
            pack = next
            desk.save(pc, next)
        }
        val look = if (pack.style == null && pack.dark == null) s else
            s.copy(follow = false, design = pack.style ?: s.look, dark = pack.dark ?: s.night)
        HubTheme(look, pack.accent ?: s.synced?.accent) {
            Launcher(s, a, pc, pack, ::save)
        }
    }
}

private enum class DeskShelf {
    Pins, Desktop, Phone, Tools, Packs;
    val label get() = when (this) {
        Pins -> tr("Pinned")
        Desktop -> tr("PC")
        Phone -> tr("Phone")
        Tools -> tr("Tools")
        Packs -> tr("Packs")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Launcher(s: HubState, a: Actions, pc: String, pack: DeskPack, save: (DeskPack) -> Unit) {
    val desk = a.desk
    val scope = rememberCoroutineScope()
    var shelf by remember { mutableStateOf<DeskShelf?>(null) }
    var apps by remember { mutableStateOf(emptyList<DeskItem>()) }
    var local by remember { mutableStateOf(emptyList<DeskItem>()) }
    var refresh by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var active by remember { mutableStateOf<String?>(null) }
    var waiting by remember { mutableStateOf(false) }
    var compose by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf<DeskItem?>(null) }
    var preview by remember { mutableStateOf<DeskPack?>(null) }
    val controls = s.desktop?.let { it.controls && !it.locked } == true
    val index = remember(apps,local) { (apps + local + deskTools).associateBy { it.key } }
    val pinned = remember(index,pack) { pack.pins.mapNotNull { index[it] } }

    fun run(block: suspend () -> Unit) {
        scope.launch {
            feedback = null
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { feedback = e.message?.take(160) ?: tr("Couldn’t open this shortcut.") }
        }
    }
    LaunchedEffect(controls, refresh) {
        if (!controls) { apps = emptyList(); return@LaunchedEffect }
        failure = null
        loading = true
        try { apps = desk.apps(pc) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { failure = e.message ?: tr("Couldn’t load desktop apps.") }
        finally { loading = false }
    }
    LaunchedEffect(refresh) {
        try { local = desk.phone() }
        catch (e: Exception) { if (e is CancellationException) throw e else feedback = tr("Couldn’t load phone apps.") }
    }
    LaunchedEffect(feedback) { delay(4100); feedback = null }

    fun pin(key: String) {
        when {
            key in pack.pins -> save(pack.copy(pins = pack.pins - key))
            pack.pins.size >= 32 -> feedback = tr("Unpin a shortcut first. Desk holds 32.")
            else -> save(pack.copy(pins = pack.pins + key))
        }
    }
    DeskSurface(s,a,{ shelf = DeskShelf.Pins }) {
        Dock(desk,pinned,active,{ shelf = DeskShelf.Desktop }) { entry ->
            if (entry.page != null) a.open(entry.page)
            else if (active == null) run {
                active = entry.key
                try {
                    desk.launch(pc, entry)
                    if (entry.kind != "phone") feedback = trf("Started %s",entry.name)
                } finally { active = null }
            }
        }
        AnimatedVisibility(feedback != null && shelf == null) {
            Text(feedback.orEmpty(), color = Ivory, style = type.bodyMedium)
        }
    }
    if (shelf != null) ModalBottomSheet(onDismissRequest = { shelf = null },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        val page = shelf ?: return@ModalBottomSheet
        var search by remember(page) { mutableStateOf("") }
        Column(Modifier.fillMaxWidth().fillMaxHeight(.86f).imePadding().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Desk shortcuts"),Modifier.weight(1f),style = type.headlineSmall)
                if (page == DeskShelf.Desktop || page == DeskShelf.Phone) Glyph(icons.Refresh,tr("Refresh apps")) { refresh++ }
                Glyph(icons.Done,tr("Done")) { shelf = null }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(DeskShelf.entries.toList()) { p -> FilterChip(page == p, { shelf = p }, { Text(p.label) }) }
            }
            feedback?.let { Text(it, color = colors.primary, style = type.bodyMedium) }
            if (page == DeskShelf.Packs) {
                Packs(pack,s,{ save(it) },{ run { preview = desk.importPack() } },
                    { run { if (desk.exportPack(it)) feedback = tr("Desk pack exported") } },{ run { desk.submit() } })
            } else {
                if (page == DeskShelf.Desktop || page == DeskShelf.Phone) {
                    OutlinedTextField(search,{ search = it },Modifier.fillMaxWidth(),singleLine = true,
                        leadingIcon = { Icon(icons.Search,null) },placeholder = { Text(tr("Find an app")) },shape = form.panel)
                }
                if (page == DeskShelf.Desktop) {
                    if (controls) {
                        TextButton({ compose = true }, enabled = !waiting && pack.pins.size < 32) {
                            Icon(icons.Add,null)
                            Text(tr(" New command"))
                        }
                        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                        failure?.let { Text(it, color = colors.error) }
                    } else Text(trf("Turn on %s to open PC apps.",Pc.controls))
                }
                val entries = remember(page,search,index,pack) {
                    when (page) {
                        DeskShelf.Pins -> pack.pins.map { index[it] ?: DeskItem(it,trf("Unavailable · %s",it.substringBefore(':'))) }
                        DeskShelf.Tools -> deskTools
                        else -> (if (page == DeskShelf.Phone) local else apps)
                            .filter { it.name.contains(search,true) }.sortedBy { it.name.lowercase() }
                    }
                }
                LazyColumn(Modifier.weight(1f)) {
                    if (entries.isEmpty() && !loading) item {
                        Text(if (page == DeskShelf.Pins) tr("Pin an app or tool to add it here.") else tr("No matching apps"),
                            Modifier.padding(vertical = 16.dp),color = colors.onSurfaceVariant)
                    }
                    items(entries,key = { it.key }) { item ->
                        val isPinned = item.key in pack.pins
                        Row(Modifier.animateItem().fillMaxWidth().clickable { pin(item.key) }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            DeskIcon(desk,item,32)
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = type.titleMedium)
                                Text(item.origin, style = type.labelMedium,color = colors.onSurfaceVariant)
                            }
                            if (page == DeskShelf.Pins && pack.pins.firstOrNull() != item.key)
                                Glyph(icons.VerticalAlignTop,tr("Move to first")) { save(pack.copy(pins = listOf(item.key) + (pack.pins - item.key))) }
                            if (item.kind == "cmd" && page == DeskShelf.Desktop) Glyph(icons.Delete,tr("Delete command")) { remove = item }
                            IconToggleButton(isPinned,{ pin(item.key) }) {
                                Icon(if (isPinned) icons.CheckCircle else icons.AddCircleOutline,if (isPinned) tr("Unpin") else tr("Pin"))
                            }
                        }
                    }
                }
            }
        }
    }
    if (compose) CommandDialog(waiting,feedback,{ compose = false }) { name, command ->
        run {
            waiting = true
            try {
                val created = desk.create(pc,name,command)
                apps = (apps + created).distinctBy { it.key }
                pin(created.key)
                compose = false
                shelf = DeskShelf.Pins
            } finally { waiting = false }
        }
    }
    remove?.let { item ->
        AlertDialog({ remove = null },title = { Text(trf("Delete %s?",item.name)) },
            text = { Text(tr("This removes this phone’s saved command from the PC.")) },
            confirmButton = { TextButton({ remove = null; run {
                desk.remove(pc,item)
                apps = apps - item
                save(pack.copy(pins = pack.pins - item.key))
            } }) { Text(tr("Delete")) } },dismissButton = { TextButton({ remove = null }) { Text(tr("Cancel")) } })
    }
    preview?.let { next ->
        val available = next.pins.mapNotNull { index[it] }
        AlertDialog({ preview = null },title = { Text(next.name) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(tr("Replace your current layout? No app will open."))
                Text(listOfNotNull(next.style?.name,next.accent,next.dark?.let { if (it) tr("Dark") else tr("Light") }).joinToString(" · "),
                    color = colors.primary, modifier = Modifier.padding(vertical = 10.dp))
                available.forEach { Text(it.name) }
                if (next.pins.size != available.size) Text(tr("Unavailable apps stay hidden until installed."))
            } },confirmButton = { TextButton({ save(next); preview = null; shelf = null }) { Text(tr("Apply pack")) } },
            dismissButton = { TextButton({ preview = null }) { Text(tr("Cancel")) } })
    }
}

private val DeskItem.origin get() = when (kind) {
    "cmd" -> tr("PC command")
    "phone" -> tr("On phone")
    "tool" -> "Hub"
    else -> tr("On PC")
}

@Composable
private fun DeskIcon(desk: DeskActions, item: DeskItem, size: Int) {
    val image by produceState<ImageBitmap?>(null,item.key) { if (item.kind == "phone" || item.kind == "app") value = desk.icon(item) }
    val graphic: ImageVector = when (item.page) {
        Page.Trackpad -> icons.TouchApp
        Page.Mirror -> icons.ScreenShare
        Page.Files -> icons.Folder
        Page.Kit -> icons.Construction
        Page.RyoTunes -> icons.GraphicEq
        Page.Ryoni -> icons.Forum
        Page.Binder -> icons.Badge
        else -> if (item.kind == "cmd") icons.Terminal else icons.Apps
    }
    when {
        image != null -> Image(image!!,null,Modifier.size(size.dp))
        item.kind == "app" -> Text(item.name.take(2).uppercase(),style = type.titleMedium,color = colors.primary)
        else -> Icon(graphic,null,Modifier.size(size.dp),tint = colors.primary)
    }
}

@Composable
private fun Dock(desk: DeskActions, entries: List<DeskItem>, active: String?, add: () -> Unit, launch: (DeskItem) -> Unit) {
    val pages = rememberPagerState { (entries.size / 4) + 1 }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalPager(pages,Modifier.fillMaxWidth()) { page ->
            Row(Modifier.fillMaxWidth()) {
                repeat(4) { column ->
                    val i = page * 4 + column
                    val item = entries.getOrNull(i)
                    if (i > entries.size) Spacer(Modifier.weight(1f))
                    else Column(Modifier.weight(1f).clip(form.panel).clickable { if (item == null) add() else launch(item) }
                        .padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Surface(color = colors.surface.copy(.94f),shape = form.shape(if (form.style == Design.Material) 19 else form.tile)) {
                            Box(Modifier.size(51.dp),contentAlignment = Alignment.Center) {
                                when {
                                    item == null -> Icon(icons.Add,tr("Edit shortcuts"), tint = colors.primary)
                                    active == item.key -> CircularProgressIndicator(Modifier.size(22.dp),strokeWidth = 2.dp)
                                    else -> DeskIcon(desk,item,28)
                                }
                            }
                        }
                        Text(item?.name ?: tr("Add"),color = Ivory, style = type.labelMedium,maxLines = 1,overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (pages.pageCount > 1) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(pages.pageCount) { i -> Box(Modifier.height(4.dp).width(if (pages.currentPage == i) 15.dp else 4.dp)
                .background(Ivory.copy(if (pages.currentPage == i) 1f else .44f),form.action)) }
        }
    }
}

@Composable
private fun CommandDialog(waiting: Boolean, message: String?, close: () -> Unit, submit: (String,String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var command by remember { mutableStateOf("") }
    AlertDialog({ if (!waiting) close() },title = { Text(tr("New PC command")) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (waiting) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(tr("Approve this shortcut on your PC within a minute."))
            } else {
                Text(tr("Approve once on your PC. Tapping the shortcut runs it while the PC is unlocked."))
                OutlinedTextField(name,{ if (it.encodeToByteArray().size <= 96) name = it },singleLine = true,label = { Text(tr("Name")) })
                OutlinedTextField(command,{ if (it.encodeToByteArray().size <= 512) command = it },label = { Text(tr("Shell command")) },
                    minLines = 2,textStyle = type.bodyMedium.copy(fontFamily = FontFamily.Monospace))
                message?.let { Text(it,color = colors.error) }
            }
        } },
        confirmButton = { TextButton({ submit(name.trim(),command.trim()) },
            enabled = !waiting && name.isNotBlank() && command.isNotBlank() && command.none { it.isISOControl() }) { Text(tr("Request approval")) } },
        dismissButton = { if (!waiting) TextButton(close) { Text(tr("Cancel")) } })
}

@Composable
private fun Packs(pack: DeskPack, state: HubState, save: (DeskPack) -> Unit, load: () -> Unit,
                  export: (DeskPack) -> Unit, submit: () -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Text(tr("Desk appearance"),style = type.titleMedium,modifier = Modifier.padding(top = 14.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(Design.entries.toList()) { style ->
                FilterChip(pack.style == style,{ save(pack.copy(style = style)) },{ Text(style.name) })
            }
        }
        Toggle(icons.DarkMode,tr("Dark theme"),tr("Desk only"),pack.dark ?: state.night) { save(pack.copy(dark = it)) }
        TextButton({ save(pack.copy(style = null,accent = null,dark = null)) }) { Text(tr("Use Hub appearance")) }
        HorizontalDivider()
        Item(icons.FileOpen,tr("Import pack"),tr("Preview a theme and its shortcuts"),load)
        Item(icons.IosShare,tr("Export pack"),tr("Excludes commands and phone apps"),{
            export(pack.copy(style = pack.style ?: state.look, dark = pack.dark ?: state.night,
                accent = pack.accent ?: state.synced?.accent?.takeIf { it.matches(Regex("#[0-9a-fA-F]{6}")) }))
        })
        Item(icons.Extension,tr("Submit a pack"),tr("Share your layout on GitHub"),submit)
    }
}
