package com.sszsj.plusone.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.sszsj.plusone.data.remote.HttpClients
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

/**
 * 极简图片加载器。
 *
 * 为什么不用 Coil：这个项目已经因为 AGP / Compose / Kotlin 版本互相牵制吃过几次亏，
 * 而这里的需求只有"下载 + 解码 + 内存缓存 + 磁盘缓存"，一百行就能写完，
 * 少一个依赖就少一处版本风险。
 *
 * 缓存两级：
 * - 内存 LRU（按条目数上限，图片都很小）；
 * - 磁盘 `cacheDir/img/<sha1(url)>`，断网/重进列表不用重新下载。
 */
object ImageStore {

    private val memory = object : LruCache<String, ImageBitmap>(32) {}

    fun peek(url: String): ImageBitmap? = runCatching { memory.get(url) }.getOrNull()

    suspend fun load(context: Context, url: String): ImageBitmap? {
        peek(url)?.let { return it }

        val file = cacheFile(context, url)
        val bytes = readDisk(file) ?: download(url)?.also { writeDisk(file, it) }
        if (bytes == null) return null

        val bitmap = withContext(Dispatchers.Default) {
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        } ?: return null

        val image = bitmap.asImageBitmap()
        memory.put(url, image)
        return image
    }

    private fun cacheFile(context: Context, url: String): File =
        File(File(context.cacheDir, "img").apply { mkdirs() }, sha1(url))

    private suspend fun readDisk(file: File): ByteArray? = withContext(Dispatchers.IO) {
        if (!file.exists()) null else runCatching { file.readBytes() }.getOrNull()
    }

    private suspend fun writeDisk(file: File, bytes: ByteArray) = withContext(Dispatchers.IO) {
        runCatching { file.writeBytes(bytes) }
        Unit
    }

    private suspend fun download(url: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            HttpClients.plain.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
                if (!response.isSuccessful) null else response.body?.bytes()
            }
        }.getOrNull()
    }

    private fun sha1(value: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(value.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }
}

/**
 * 远程封面。加载失败或没有 URL 时保持占位底色，不闪、不报错。
 */
@Composable
fun RemoteImage(
    url: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    placeholder: Color = Color(0x14000000),
) {
    val context = LocalContext.current
    val bitmap by produceState(
        initialValue = url?.let { ImageStore.peek(it) },
        key1 = url,
    ) {
        if (url.isNullOrBlank()) {
            value = null
            return@produceState
        }
        value = ImageStore.peek(url) ?: ImageStore.load(context, url)
    }

    Box(modifier.background(placeholder)) {
        bitmap?.let { image ->
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = contentScale,
            )
        }
    }
}
