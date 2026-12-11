package com.dlut.idut.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dlut.idut.data.CampusModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections

/**
 * 服务图标加载
 *
 * 学校下发的服务带真实图标地址（iconUrl），优先显示原图标；
 * 本地内置模块没有 iconUrl，回退到 Material 矢量图标。
 *
 * 用 LruCache 做内存缓存 + 失败集合避免重复请求，
 * 不引入第三方图片库。
 */
private val iconCache = LruCache<String, Bitmap>(64)
private val failed = Collections.synchronizedSet(HashSet<String>())

/**
 * @param forceLocal true 时忽略 iconUrl，只用矢量图标（用户选了「自主图标」）
 */
@Composable
fun RemoteServiceIcon(
    iconUrl: String?,
    fallback: ImageVector,
    size: Dp,
    tint: Color = MaterialTheme.colorScheme.primary,
    contentDescription: String? = null,
    cornerRadius: Dp = 12.dp,
    forceLocal: Boolean = false,
    modifier: Modifier = Modifier
) {
    val effectiveUrl = if (forceLocal) null else iconUrl
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = effectiveUrl) {
        value = effectiveUrl?.let { loadIcon(it) }
    }
    val bmp = bitmap
    if (bmp != null) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(cornerRadius))
        )
    } else {
        Icon(
            imageVector = fallback,
            contentDescription = contentDescription,
            tint = tint,
            modifier = modifier.size(size)
        )
    }
}

/** 模块图标：自动选择真实图标或回退矢量图标 */
@Composable
fun ModuleIcon(
    module: CampusModule,
    size: Dp,
    tint: Color = MaterialTheme.colorScheme.primary,
    cornerRadius: Dp = 12.dp,
    modifier: Modifier = Modifier
) {
    // 读用户偏好：选了「自主图标」就不加载学校位图
    // 注意不能 remember —— 缓存在这里会导致切换设置后图标不刷新
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val preferOfficial = com.dlut.idut.data.IconStyleStore.preferOfficial(ctx)

    RemoteServiceIcon(
        iconUrl = module.iconUrl,
        fallback = module.icon,
        size = size,
        tint = tint,
        contentDescription = module.name,
        cornerRadius = cornerRadius,
        forceLocal = !preferOfficial,
        modifier = modifier
    )
}

private suspend fun loadIcon(url: String): Bitmap? = withContext(Dispatchers.IO) {
    iconCache.get(url)?.let { return@withContext it }
    if (url in failed) return@withContext null
    var conn: HttpURLConnection? = null
    try {
        conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 10_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "iDUT-Android")
        }
        if (conn.responseCode !in 200..299) {
            failed.add(url)
            return@withContext null
        }
        val bmp = conn.inputStream.use { BitmapFactory.decodeStream(it) }
        if (bmp == null) {
            failed.add(url)
            return@withContext null
        }
        iconCache.put(url, bmp)
        bmp
    } catch (_: Exception) {
        failed.add(url)
        null
    } finally {
        conn?.disconnect()
    }
}
