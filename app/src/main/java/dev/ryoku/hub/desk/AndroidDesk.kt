package dev.ryoku.hub.desk

import dev.ryoku.hub.tr
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import dev.ryoku.hub.HubModel
import dev.ryoku.hub.externalContent
import dev.ryoku.hub.ui.*
import kotlinx.coroutines.*
import org.json.JSONObject

internal class AndroidDesk(private val host: ComponentActivity, private val hub: HubModel) : DeskActions {
    private val prefs = host.getSharedPreferences("desk", 0)
    @Volatile private var desktopIcons = emptyMap<String,String>()
    private var pending: CompletableDeferred<Uri?>? = null
    private val read = host.registerForActivityResult(OpenDocument()) { pending?.complete(it) }
    private val write = host.registerForActivityResult(CreateDocument("application/json")) { pending?.complete(it) }

    override fun load(pc: String) = prefs.getString(pc,null)?.let {
        runCatching { decodePack(it, local = true) }.getOrNull()
    } ?: DeskPack()

    override fun save(pc: String, pack: DeskPack) {
        prefs.edit().putString(pc, pack.encode(local = true)).apply()
    }

    private fun peer(pc: String) = hub.peer?.takeIf { it.id == pc } ?: error(tr("Reconnect to this desktop."))
    private fun JSONObject.entry(): DeskItem {
        val kind = if (optBoolean("custom")) "cmd:" else "app:"
        return DeskItem(kind + getString("id"), getString("name"))
    }

    override suspend fun apps(pc: String) = hub.client.onDesktop(peer(pc)) {
        val apps = json("desk").getJSONArray("items")
        val rows = List(apps.length()) { apps.getJSONObject(it) }
        desktopIcons = rows.filter { it.has("icon") }.associate { it.getString("id") to it.getString("icon") }
        rows.map { it.entry() }.distinctBy { it.key }
    }

    private fun launchers() = host.packageManager
        .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)
        .filter { it.activityInfo.exported && it.activityInfo.packageName != host.packageName }
        .associateBy { ComponentName(it.activityInfo.packageName,it.activityInfo.name).flattenToString() }

    override suspend fun phone() = withContext(Dispatchers.IO) {
        launchers().map { (id, info) -> DeskItem("phone:" + id, info.loadLabel(host.packageManager).toString()) }
    }

    override suspend fun icon(item: DeskItem) = withContext(Dispatchers.IO) {
        if (item.kind == "app") return@withContext desktopIcons[item.id]?.let { encoded ->
            runCatching {
                val bytes = Base64.decode(encoded,Base64.DEFAULT)
                val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes,0,bytes.size,size)
                if (size.outWidth in 1..128 && size.outHeight in 1..128)
                    BitmapFactory.decodeByteArray(bytes,0,bytes.size)?.asImageBitmap() else null
            }.getOrNull()
        }
        if (item.kind != "phone") return@withContext null
        runCatching { host.packageManager.getActivityIcon(ComponentName.unflattenFromString(item.id)!!)
            .toBitmap(112,112).asImageBitmap() }.getOrNull()
    }

    override suspend fun launch(pc: String, item: DeskItem) {
        if (item.kind == "phone") {
            check(withContext(Dispatchers.IO) { item.id in launchers() }) { tr("That app is no longer installed.") }
            host.startActivity(Intent.makeMainActivity(ComponentName.unflattenFromString(item.id)))
        } else {
            require(item.kind == "app" || item.kind == "cmd")
            hub.client.onDesktop(peer(pc)) { json("desk/open", JSONObject().put("id",item.id)) }
        }
    }

    override suspend fun create(pc: String, name: String, command: String) = hub.client.onDesktop(peer(pc)) {
        json("desk/commands", JSONObject().put("name",name).put("command",command)).entry()
    }

    override suspend fun remove(pc: String, item: DeskItem) {
        require(item.kind == "cmd" && item.id.matches(Regex("[0-9a-f]{32}")))
        hub.client.onDesktop(peer(pc)) { json("desk/commands/" + item.id, method = "DELETE") }
    }

    private suspend fun choose(start: () -> Unit): Uri? {
        check(pending == null)
        val request = CompletableDeferred<Uri?>()
        pending = request
        return try {
            start()
            request.await()?.also { require(it.externalContent(host)) }
        } finally { pending = null }
    }

    override suspend fun importPack(): DeskPack? {
        val uri = choose { read.launch(arrayOf("application/json","text/plain")) } ?: return null
        return withContext(Dispatchers.IO) {
            try {
                checkNotNull(host.contentResolver.openInputStream(uri)).use { stream ->
                    val data = ByteArray(16385)
                    var size = 0
                    while (size < data.size) {
                        val n = stream.read(data, size, data.size - size)
                        if (n <= 0) break
                        size += n
                    }
                    require(size < data.size)
                    decodePack(data.decodeToString(0,size))
                }
            } catch (_: Exception) { error(tr("Choose a valid Ryoku Desk pack under 16 KB.")) }
        }
    }

    override suspend fun exportPack(pack: DeskPack): Boolean {
        val uri = choose { write.launch("desk.json") } ?: return false
        withContext(Dispatchers.IO) {
            checkNotNull(host.contentResolver.openOutputStream(uri,"wt")).use { it.write(pack.encode().toByteArray()) }
        }
        return true
    }

    override fun submit() {
        host.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/Ryoku-dev/ryoku-hub-companion/issues/new?template=desk-pack.yml")))
    }
}
