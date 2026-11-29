package com.mgmemo.app.data

/**
 * 任务列表勾选：直接改 Markdown 源码，而不是改 AST 再序列化。
 *
 * 理由：预览里的任务是「第 N 个任务行」，用户在浏览器里点的就是这个序号。
 * 直接在源码上定位第 N 个 `- [ ]` 行翻转，不会因为 AST 往返丢掉任何其它格式
 * （比如同时存在的行内代码、链接、缩进），改动面最小、最容易验证。
 */
object TaskList {

    private val TASK_LINE = Regex("""^(\s*)([-*+]|\d+[.)])\s+\[([ xX])\]\s?(.*)$""")

    /** 源码里一共有多少个任务行（预览渲染时也是按这个顺序编号的） */
    fun count(markdown: String): Int =
        markdown.lines().count { TASK_LINE.matches(it) }

    /**
     * 翻转第 [index] 个任务行（0 起）。
     * 序号越界、或该行不是任务行时返回 null —— 调用方据此不动内容。
     */
    fun toggleNth(markdown: String, index: Int): String? {
        if (index < 0) return null
        val lines = markdown.lines().toMutableList()
        var seen = 0
        lines.forEachIndexed { i, line ->
            val m = TASK_LINE.matchEntire(line) ?: return@forEachIndexed
            if (seen == index) {
                val indent = m.groupValues[1]
                val bullet = m.groupValues[2]
                val checked = m.groupValues[3]
                val text = m.groupValues[4]
                val newBox = if (checked == " ") "x" else " "
                lines[i] = "${indent}${bullet} [$newBox] ${text}".trimEnd()
                return lines.joinToString("\n")
            }
            seen++
        }
        return null
    }
}