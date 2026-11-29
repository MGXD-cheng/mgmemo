package com.mgmemo.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * 分享工具：把所有 Intent 拼装集中在一处，
 * 避免 UI 层到处写 ACTION_SEND / createChooser 出现漏 flag 的问题。
 */
object ShareUtils {

    /** 分享纯文本（微信、QQ、短信等都能直接接住） */
    fun shareText(context: Context, title: String, text: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startChooser(context, send, "分享笔记", title)
    }

    /** 分享文件（Markdown / PDF / Word 等），Uri 必须来自 FileProvider 或 MediaStore */
    fun shareFile(context: Context, uri: Uri, mime: String, chooserTitle: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startChooser(context, send, chooserTitle, chooserTitle)
    }

    private fun startChooser(
        context: Context,
        send: Intent,
        chooserTitle: String,
        subject: String
    ) {
        val chooser = Intent.createChooser(send, chooserTitle).apply {
            // 从非 Activity 上下文（如 Service）启动时需要一个独立任务栈
            if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(Intent.EXTRA_TITLE, subject)
        }
        try {
            context.startActivity(chooser)
        } catch (e: Exception) {
            android.util.Log.e("MGMemo", "分享失败", e)
        }
    }
}