package dev.ryoku.hub.ryoni

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.ryoku.hub.binder.cardBytes
import dev.ryoku.hub.binder.cardLimit
import dev.ryoku.hub.binder.picture
import dev.ryoku.hub.externalContent
import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.link.safeName
import dev.ryoku.hub.link.uploadInfo
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.util.Base64

internal data class Attachment(val name:String, val mime:String, val data:String, val preview:ImageBitmap?, val text:String="")
internal class MediaTools(val photo:()->Unit, val file:()->Unit, val dictate:(()->Unit)?, val loading:Boolean)
private const val imageLimit = 2_000_000
internal const val imageCount = 2
private const val textLimit = 12_000
private val textError get() = tr("Attach up to 12,000 characters of text.")
internal val photoError get() = tr("Attach up to two images per message.")
private val documents = arrayOf("text/*","application/json","application/xml","application/yaml",
    "application/javascript","application/x-sh","application/octet-stream","image/*")

internal fun List<Attachment>.withAttachments(text:String) = buildString {
    append(text)
    for (file in this@withAttachments) {
        if (file.text.isEmpty()) continue
        if (isNotEmpty()) append("\n\n")
        append("[").append(file.name).append("]\n").append(file.text)
    }
}

internal fun List<Attachment>.adding(file:Attachment):List<Attachment> {
    if (file.data.isNotEmpty() && count { it.data.isNotEmpty() }>=imageCount) throw LinkException(photoError)
    if (sumOf { it.text.length }+file.text.length>textLimit) throw LinkException(textError)
    if (any { it.data==file.data && it.text==file.text && it.name==file.name }) throw LinkException(tr("Already attached."))
    return this+file
}

internal fun attachmentName(name:String) = safeName(name).take(60).trimEnd { it.isHighSurrogate() || it.isWhitespace() }

internal fun InputStream.readAttachmentText():String {
    val reader=InputStreamReader(this,Charsets.UTF_8.newDecoder())
    val chars=CharArray(textLimit+2)
    var used=0
    while (used<chars.size) {
        val n=reader.read(chars,used,chars.size-used)
        if (n<0) break
        used+=n
    }
    val text=String(chars,0,used).removePrefix("\uFEFF")
    if (text.length>textLimit) throw LinkException(textError)
    if (text.isBlank() || text.any { it.isISOControl() && it !in "\t\n\r" }) throw LinkException(tr("Choose a plain text file."))
    return text
}

private fun attachImage(name:String, raw:ByteArray):Attachment {
    var animated=false
    var mime=""
    val bitmap=ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(raw))) { decoder,info,_ ->
        val w=info.size.width
        val h=info.size.height
        if (w !in 1..32768 || h !in 1..32768 || w.toLong()*h>64_000_000L) throw LinkException(tr("Choose a smaller image."))
        animated=info.isAnimated
        mime=info.mimeType
        decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
        val edge=maxOf(w,h)
        if (edge>1800) decoder.setTargetSize((w*1800/edge).coerceAtLeast(1),(h*1800/edge).coerceAtLeast(1))
    }
    val bytes=try {
        if (animated) {
            if (raw.size>imageLimit || mime !in listOf("image/gif","image/webp","image/png"))
                throw LinkException(tr("Choose a GIF or WebP animation under 2 MB."))
            raw
        } else {
            val out=ByteArrayOutputStream()
            fun encode(format:Bitmap.CompressFormat,quality:Int,type:String):Boolean {
                out.reset()
                if (!bitmap.compress(format,quality,out)) throw LinkException(tr("Couldn’t prepare this image."))
                mime=type
                return out.size()<=imageLimit
            }
            if (mime!="image/png" || !encode(Bitmap.CompressFormat.PNG,100,"image/png")) {
                val alpha=bitmap.hasAlpha()
                @Suppress("DEPRECATION")
                val format=if (alpha) Bitmap.CompressFormat.WEBP else Bitmap.CompressFormat.JPEG
                val type=if (alpha) "image/webp" else "image/jpeg"
                for (quality in listOf(92,80,65)) if (encode(format,quality,type)) break
            }
            if (out.size()>imageLimit) throw LinkException(tr("Choose a smaller image."))
            out.toByteArray()
        }
    } finally { bitmap.recycle() }
    val ext=if (mime=="image/jpeg") "jpg" else mime.substringAfter('/')
    return Attachment(name.substringBeforeLast('.')+"."+ext,mime,Base64.getEncoder().encodeToString(bytes),picture(bytes,512))
}

private suspend fun Context.readAttachment(uri:Uri, photo:Boolean, files:List<Attachment>) = withContext(Dispatchers.IO) {
    if (!uri.externalContent(this@readAttachment)) throw LinkException(tr("Choose a file from your phone."))
    val info=contentResolver.uploadInfo(uri)
    val name=attachmentName(info.name)
    val mime=contentResolver.getType(uri).orEmpty().substringBefore(';').lowercase()
    val image=photo || mime.startsWith("image/")
    if (image) {
        if (files.count { it.data.isNotEmpty() }>=imageCount) throw LinkException(photoError)
        if (info.size>cardLimit) throw LinkException(tr("Choose an image under 16 MB."))
    } else {
        if (mime.isNotBlank() && !mime.startsWith("text/") && mime !in documents) throw LinkException(tr("Choose an image or plain text file."))
        if (info.size>textLimit*3+3) throw LinkException(textError)
    }
    val input=contentResolver.openInputStream(uri) ?: throw LinkException(tr("Can’t read this attachment."))
    input.use {
        if (image) attachImage(name,it.cardBytes { ensureActive() })
        else Attachment(name,"text/plain","",null,it.readAttachmentText())
    }
}

@Composable
internal fun rememberMedia(thread:String,files:List<Attachment>,update:(List<Attachment>)->Unit,
                           insert:(String)->Unit,error:(String)->Unit):MediaTools = key(thread) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val current by rememberUpdatedState(files)
    val onFiles by rememberUpdatedState(update)
    var loading by remember { mutableStateOf(false) }
    fun pick(uri:Uri?,photo:Boolean) {
        if (uri==null || loading) return
        loading=true
        scope.launch {
            try {
                val file=context.readAttachment(uri,photo,current)
                onFiles(current.adding(file))
            } catch (e:CancellationException) { throw e }
            catch (e:LinkException) { error(e.message ?: tr("Can’t read this file.")) }
            catch (_:Exception) { error(tr("Choose a readable image or UTF-8 text file.")) }
            catch (_:OutOfMemoryError) { error(tr("Choose a smaller image.")) }
            finally { loading=false }
        }
    }
    val photos=rememberLauncherForActivityResult(PickVisualMedia()) { pick(it,true) }
    val docs=rememberLauncherForActivityResult(OpenDocument()) { pick(it,false) }
    val voice=rememberLauncherForActivityResult(StartActivityForResult()) { result ->
        if (result.resultCode==Activity.RESULT_OK) {
            val words=result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
            if (words.isNullOrBlank()) error(tr("Didn’t catch that. Try speaking again.")) else insert(words)
        }
    }
    val recognition=remember(context) {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1)
            .takeIf { it.resolveActivity(context.packageManager)!=null }
    }
    fun launch(block:()->Unit) {
        if (loading) return
        try { block() }
        catch (_:android.content.ActivityNotFoundException) { error(tr("This feature is unavailable on this phone.")) }
        catch (_:SecurityException) { error(tr("Android blocked access. Check your settings.")) }
    }
    MediaTools(
        photo={ if (current.count { it.data.isNotEmpty() }>=imageCount) error(photoError)
            else launch { photos.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) } },
        file={ launch { docs.launch(documents) } },
        dictate=recognition?.let { intent -> { launch { voice.launch(intent) } } },
        loading=loading
    )
}

@Composable
internal fun AttachmentStrip(files:List<Attachment>,remove:(Attachment)->Unit) {
    if (files.isEmpty()) return
    var selected by remember { mutableStateOf<Attachment?>(null) }
    val shape=MaterialTheme.shapes.medium
    val colors=MaterialTheme.colorScheme
    val type=MaterialTheme.typography
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (file in files) {
            Surface(shape = shape,color = colors.secondaryContainer) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.clickable { selected=file }.padding(6.dp),
                        verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        file.preview?.let { Image(it,null,Modifier.size(52.dp).clip(shape),contentScale = ContentScale.Crop) }
                        Column(Modifier.widthIn(max=140.dp).padding(start=4.dp)) {
                            Text(file.name,style = type.labelLarge,maxLines = 1,overflow = TextOverflow.Ellipsis)
                            Text(if (file.preview==null) file.text.trim().take(100) else tr("View image"),
                                style = type.bodySmall,maxLines = 2,overflow = TextOverflow.Ellipsis)
                        }
                    }
                    IconButton({remove(file)}) {
                        Text("×",Modifier.clearAndSetSemantics { contentDescription=trf("Remove %s",file.name) },style = type.headlineSmall)
                    }
                }
            }
        }
    }
    val file=selected?.takeIf { it in files } ?: return
    Dialog(onDismissRequest = { selected=null }) {
        Surface(shape = MaterialTheme.shapes.large,color = colors.surfaceContainerHigh) {
            Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(file.name,style = type.titleMedium,maxLines = 2,overflow = TextOverflow.Ellipsis)
                Box(Modifier.weight(1f,fill=false)) {
                    if (file.preview!=null) Image(file.preview,file.name,Modifier.fillMaxWidth(),contentScale = ContentScale.Fit)
                    else SelectionContainer { Text(file.text,Modifier.verticalScroll(rememberScrollState()),style = type.bodyMedium) }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton({selected=null;remove(file)}) { Text(tr("Remove")) }
                    Button({selected=null}) { Text(tr("Done")) }
                }
            }
        }
    }
}
