package com.mgmemo.app.data

/**
 * 导出前的「媒体块替换」层。
 *
 * 思路：**不给 PDF / Word 各自加一套公式与图表绘制逻辑**，
 * 而是在导出前把 [DocBlock.Math] 与 mermaid 代码块换成 [DocBlock.Image]
 * （内容是 PNG 的 data URL）。这样：
 * - PdfWriter 走现有的 `image()`（Bitmap 绘制 + 等比缩放 + 分页）
 * - WordWriter 走现有的 `image()`（rels + media 嵌入，完全不用碰 OOXML 关系表）
 *
 * 渲染函数以参数注入，既方便单测（传假实现），也让渲染失败时能干净地回退到源码文本。
 */
object DocExportMedia {

    /** 是不是需要「拍照」的块 */
    fun isMediaBlock(block: DocBlock): Boolean = when {
        block is DocBlock.Math -> true
        block is DocBlock.Code && block.lang.equals("mermaid", ignoreCase = true) -> true
        else -> false
    }

    /**
     * 把媒体块替换成图片块。
     * @param render 返回 `data:image/png;base64,...`；返回 null 表示渲染失败 → 保留原块（导出时回退成文本）
     */
    suspend fun inflate(
        blocks: List<DocBlock>,
        render: suspend (DocBlock) -> String?
    ): List<DocBlock> {
        if (blocks.none { isMediaBlock(it) }) return blocks
        // 同一条公式/同一张图在文里出现多次时只渲染一次
        val cache = HashMap<String, String?>()
        return blocks.map { block ->
            if (!isMediaBlock(block)) return@map block
            val key = keyOf(block)
            val dataUrl = if (cache.containsKey(key)) {
                cache[key]
            } else {
                render(block).also { cache[key] = it }
            }
            if (dataUrl.isNullOrBlank()) block else DocBlock.Image(dataUrl, altOf(block))
        }
    }

    /** 去重键 */
    fun keyOf(block: DocBlock): String = when (block) {
        is DocBlock.Math -> "math:" + block.tex
        is DocBlock.Code -> "mermaid:" + block.lines.joinToString("\n")
        else -> ""
    }

    private fun altOf(block: DocBlock): String = when (block) {
        is DocBlock.Math -> "公式"
        else -> "图表"
    }
}