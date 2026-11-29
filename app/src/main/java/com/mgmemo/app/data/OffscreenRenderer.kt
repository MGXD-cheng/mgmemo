package com.mgmemo.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.util.Base64
import android.util.Log
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream

/**
 * 离屏渲染器：把「只有浏览器能画」的东西（KaTeX 公式、Mermaid 图表）拍成 PNG。
 *
 * 为什么需要它：预览走 WebView，导出走 Kotlin，两条管线天然会分叉。
 * 与其在 Canvas 里重新实现数学排版 / 图布局（工作量大且必然不一致），
 * 不如复用已经打包进 APK 的本地 KaTeX / Mermaid —— 渲染一次、截图、当图片用。
 *
 * 约定：**任何失败都返回 null**，由调用方回退成源码文本；
 * 这里绝不允许抛异常、更不允许卡住导出（全流程有超时兜底）。
 */
object OffscreenRenderer {

    /** 离屏画布宽度（px）。固定值，保证同一条公式每次导出的比例一致 */
    private const val WIDTH_PX = 900
    private const val PAGE_LOAD_TIMEOUT_MS = 2500L
    private const val RENDER_TIMEOUT_MS = 4000L
    private const val POLL_MS = 80L
    private const val MAX_HEIGHT_PX = 4000

    /** 渲染单个块，返回 `data:image/png;base64,...`；不是媒体块或失败都返回 null */
    suspend fun renderToDataUrl(
        context: Context,
        block: DocBlock,
        themeMode: String
    ): String? {
        val kind = kindOf(block) ?: return null
        val body = bodyHtmlOf(block) ?: return null
        return withContext(Dispatchers.Main) {
            try {
                renderInternal(context, body, kind, themeMode)
            } catch (e: Exception) {
                Log.e("MGMemo", "离屏渲染异常", e)
                null
            }
        }
    }

    /** math / mermaid，其它返回 null */
    fun kindOf(block: DocBlock): String? = when {
        block is DocBlock.Math -> "math"
        block is DocBlock.Code && block.lang.equals("mermaid", ignoreCase = true) -> "mermaid"
        else -> null
    }

    /** 拼成预览页里同样的 DOM，这样截出来的图与用户看到的一致 */
    fun bodyHtmlOf(block: DocBlock): String? = when (block) {
        is DocBlock.Math -> {
            val d = "$" + "$"
            "<div class=\"math-block\">" + d + escapeHtml(block.tex) + d + "</div>"
        }

        is DocBlock.Code -> if (block.lang.equals("mermaid", ignoreCase = true)) {
            "<div class=\"mermaid\">" + escapeHtml(block.lines.joinToString("\n")) + "</div>"
        } else {
            // 普通代码块不走离屏截图，直接由 writers 自己画
            null
        }

        else -> null
    }

    private fun escapeHtml(s: String): String = s
        .replace("&", "&" + "amp;")
        .replace("<", "&" + "lt;")
        // 注意：">" 不转义，否则 Mermaid 的 "-->" 会读不到原文（浏览器会自动还原实体，
        // 但保守起见这里只转义真正有歧义的两个字符）
        .replace("\"", "&" + "quot;")

    private suspend fun renderInternal(
        context: Context,
        body: String,
        kind: String,
        themeMode: String
    ): String? {
        val web = WebView(context)
        try {
            web.settings.javaScriptEnabled = true
            web.settings.loadWithOverviewMode = false
            web.settings.useWideViewPort = false
            web.setBackgroundColor(bgColor(themeMode))
            // 关键：WebView 没有 attach 到窗口时，硬件加速层往往 draw 出未空白
            // 强制软件层渲染，draw(canvas) 才能同步拿到像素
            web.setLayerType(View.LAYER_TYPE_SOFTWARE, null)

            val loaded = CompletableDeferred<Boolean>()
            web.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    loaded.complete(true)
                }
            }
            web.loadDataWithBaseURL(
                "file:///android_asset/web/",
                HtmlRenderer.document(body, themeMode),
                "text/html",
                "utf-8",
                null
            )
            if (withTimeoutOrNull(PAGE_LOAD_TIMEOUT_MS) { loaded.await() } != true) {
                Log.w("MGMemo", "离屏渲染：页面加载超时")
                return null
            }

            // 先给一个宽松高度，让页面完成首屏排版（JS 才能量到尺寸）
            var h = 1200
            web.measure(
                View.MeasureSpec.makeMeasureSpec(WIDTH_PX, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.AT_MOST)
            )
            web.layout(0, 0, WIDTH_PX, maxOf(web.measuredHeight, h))

            // 触发 KaTeX / Mermaid 的渐进增强，然后轮询就绪标志
            evalJs(web, "renderMediaNow()")
            var ready = false
            val deadline = System.currentTimeMillis() + RENDER_TIMEOUT_MS
            while (System.currentTimeMillis() < deadline) {
                val flag = evalJs(web, "mediaReady('$kind')")
                if (flag != null && flag.contains("1")) {
                    ready = true
                    break
                }
                delay(POLL_MS)
            }
            if (!ready) {
                Log.w("MGMemo", "离屏渲染：$kind 在 ${RENDER_TIMEOUT_MS}ms 内没渲染出来")
                return null
            }

            val rawH = evalJs(web, "contentHeight()")?.trim('"')?.toFloatOrNull()?.toInt() ?: 0
            if (rawH <= 0) return null
            h = (rawH + 8).coerceIn(40, MAX_HEIGHT_PX)

            web.measure(
                View.MeasureSpec.makeMeasureSpec(WIDTH_PX, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
            )
            web.layout(0, 0, WIDTH_PX, h)
            delay(60) // 留一帧给重排/重绘

            val bg = bgColor(themeMode)
            val bitmap = Bitmap.createBitmap(WIDTH_PX, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(bg)
            web.draw(canvas)
            if (!hasVisibleContent(bitmap, bg)) {
                Log.w("MGMemo", "离屏渲染：截图为空白，回退源码")
                bitmap.recycle()
                return null
            }
            return bitmap.toPngDataUrl()
        } finally {
            try {
                web.stopLoading()
                web.destroy()
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun evalJs(web: WebView, js: String): String? {
        val deferred = CompletableDeferred<String?>()
        web.evaluateJavascript(js) { value -> deferred.complete(value) }
        return withTimeoutOrNull(1200) { deferred.await() }
    }

    private fun Bitmap.toPngDataUrl(): String? = try {
        val bos = ByteArrayOutputStream()
        compress(Bitmap.CompressFormat.PNG, 100, bos)
        "data:image/png;base64," + Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
    } catch (e: Exception) {
        Log.e("MGMemo", "PNG 编码失败", e)
        null
    } finally {
        recycle()
    }

    /**
     * 粗略判断截图上有没有内容：按网格采样，发现足够多的非背景色即认为渲染成功。
     * 这是“截图方案”的最后一道保险 —— 宁可回退文本，也不交一张空白图。
     */
    private fun hasVisibleContent(bitmap: Bitmap, bg: Int): Boolean {
        val stepX = maxOf(1, bitmap.width / 60)
        val stepY = maxOf(1, bitmap.height / 60)
        var distinct = 0
        var last = bg
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val c = bitmap.getPixel(x, y)
                if (c != bg && c != last) {
                    distinct++
                    last = c
                    if (distinct > 24) return true
                }
                x += stepX
            }
            y += stepY
        }
        return false
    }

    private fun bgColor(themeMode: String): Int = when (themeMode) {
        "dark" -> Color.parseColor("#0d1117")
        "green" -> Color.parseColor("#c7edcc")
        else -> Color.WHITE
    }
}