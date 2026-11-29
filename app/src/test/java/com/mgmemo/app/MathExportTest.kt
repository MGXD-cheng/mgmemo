package com.mgmemo.app

import com.mgmemo.app.data.DocBlock
import com.mgmemo.app.data.DocExportMedia
import com.mgmemo.app.data.DocParser
import com.mgmemo.app.data.ExportUtils
import com.mgmemo.app.data.HtmlRenderer
import com.mgmemo.app.data.MarkdownWriter
import com.mgmemo.app.data.OffscreenRenderer
import com.mgmemo.app.data.WordWriter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

/**
 * 公式 / Mermaid 进入导出链路的测试。
 *
 * 真正「拍照」那一步需要 WebView，只能在真机上验；
 * 这里覆盖所有能在 JVM 上钉住的契约：解析、DOM 拼装、块替换、失败回退、Word 产物结构。
 */
class MathExportTest {

    private val fakePng = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUg=="

    /** 两个美元符：Kotlin 字符串里直接写 $$ 会被当成模板起始，这里绕开 */
    private val D = "$" + "$"

    // ==================== 解析 ====================

    @Test
    fun `多行与单行公式都被解析成 Math 块`() {
        val multi = DocParser.parse("${D}\n\\int_0^1 x dx\n${D}")
        assertEquals(1, multi.size)
        val m = multi[0] as DocBlock.Math
        assertTrue(m.display)
        assertEquals("\\int_0^1 x dx", m.tex)

        val single = DocParser.parse("${D}E = mc^2${D}")
        assertEquals(1, single.size)
        assertEquals("E = mc^2", (single[0] as DocBlock.Math).tex)
    }

    @Test
    fun `未闭合的 $$ 退化成段落且不丢内容`() {
        val blocks = DocParser.parse("${D}\nE = mc^2\n后面的正文")
        assertTrue("不应解析成公式", blocks.none { it is DocBlock.Math })
        val text = blocks.joinToString("") { b ->
            when (b) {
                is DocBlock.Paragraph -> b.runs.joinToString("") { it.text }
                else -> ""
            }
        }
        assertTrue("内容不能丢：$text", text.contains("E = mc^2"))
        assertTrue(text.contains("后面的正文"))
    }

    @Test
    fun `公式块前后的正文顺序不变`() {
        val blocks = DocParser.parse("前文\n\n${D}\na^2+b^2=c^2\n${D}\n\n后文")
        assertEquals(3, blocks.size)
        assertTrue(blocks[0] is DocBlock.Paragraph)
        assertTrue(blocks[1] is DocBlock.Math)
        assertTrue(blocks[2] is DocBlock.Paragraph)
    }

    // ==================== 预览 / 回写 ====================

    @Test
    fun `公式在预览 HTML 里以 KaTeX 能识别的定界符输出`() {
        val html = HtmlRenderer.renderBody("${D}\nE = mc^2\n${D}")
        assertTrue("应含 math-block 容器：$html", html.contains("class=\"math-block\""))
        assertTrue("应保留双美元定界符：$html", html.contains("E = mc^2"))
        val d = "$" + "$"
        assertTrue(html.contains(d + "E = mc^2" + d))
    }

    @Test
    fun `所见即所得回写保留公式而不是压成纯文字`() {
        val md = MarkdownWriter.fromHtml("<div class=\"math-block\">" + "$" + "$" + "E=mc^2" + "$" + "$" + "</div>")
        assertTrue("回写应保留定界符：$md", md.contains("E=mc^2"))
        val d = "$" + "$"
        assertTrue(md.contains(d))
    }

    @Test
    fun `纯文本导出里公式内容是可读的 tex`() {
        val plain = ExportUtils.markdownToPlainText("${D}\nx^2\n${D}")
        assertTrue(plain.contains("x^2"))
        assertFalse("不应带定界符", plain.contains(D))
    }

    // ==================== 离屏渲染的 DOM 拼装 ====================

    @Test
    fun `媒体块识别与 DOM 拼装正确`() {
        val math = DocBlock.Math("a<b")
        val mermaid = DocBlock.Code(listOf("graph TD", "A-->B"), "mermaid")
        val normalCode = DocBlock.Code(listOf("println(1)"), "kotlin")

        assertEquals("math", OffscreenRenderer.kindOf(math))
        assertEquals("mermaid", OffscreenRenderer.kindOf(mermaid))
        assertNull(OffscreenRenderer.kindOf(normalCode))
        assertNull(OffscreenRenderer.bodyHtmlOf(normalCode))

        val mathHtml = OffscreenRenderer.bodyHtmlOf(math)!!
        assertTrue("应转义 < 防止破坏 DOM：$mathHtml", mathHtml.contains("&" + "lt;"))
        val mermaidHtml = OffscreenRenderer.bodyHtmlOf(mermaid)!!
        assertTrue(mermaidHtml.contains("class=\"mermaid\""))
        assertTrue("箭头符号不能被吃掉：$mermaidHtml", mermaidHtml.contains("A-->B"))
    }

    // ==================== 块替换与回退 ====================

    @Test
    fun `渲染成功时公式与图表被替换成图片块`() = runBlocking {
        val blocks = DocParser.parse("${D}\nE=mc^2\n${D}\n\n```mermaid\ngraph TD; A-->B;\n```")
        var calls = 0
        val inflated = DocExportMedia.inflate(blocks) { calls++; fakePng }
        assertEquals(2, inflated.count { it is DocBlock.Image })
        assertEquals("两处媒体块各渲染一次", 2, calls)
    }

    @Test
    fun `渲染失败时保留原块以便回退成文本`() = runBlocking {
        val blocks = DocParser.parse("${D}\nE=mc^2\n${D}")
        val inflated = DocExportMedia.inflate(blocks) { null }
        assertEquals(1, inflated.size)
        assertTrue("失败应保留 Math 块", inflated[0] is DocBlock.Math)
    }

    @Test
    fun `相同公式只渲染一次`() = runBlocking {
        val blocks = DocParser.parse("${D}\nE=mc^2\n${D}\n\n正文\n\n${D}\nE=mc^2\n${D}")
        var calls = 0
        val inflated = DocExportMedia.inflate(blocks) { calls++; fakePng }
        assertEquals("去重后只渲染一次", 1, calls)
        assertEquals(2, inflated.count { it is DocBlock.Image })
    }

    @Test
    fun `普通笔记完全不受影响`() = runBlocking {
        val blocks = DocParser.parse("# 标题\n\n正文段落")
        var calls = 0
        val inflated = DocExportMedia.inflate(blocks) { calls++; fakePng }
        assertEquals(0, calls)
        assertTrue(inflated.none { it is DocBlock.Image })
    }

    // ==================== 导出产物 ====================

    @Test
    fun `Word 导出的回退公式不会破坏文档结构`() {
        val blocks = DocParser.parse("# 标题\n\n${D}\nE=mc^2\n${D}\n\n结尾")
        val out = ByteArrayOutputStream()
        WordWriter.build(out, blocks)
        val dump = runCatching { zipDump(out.toByteArray()) }.getOrDefault("")
        assertTrue("docx 应是合法 zip：${dump.take(200)}", dump.contains("word/document.xml"))
        assertTrue("公式文本应出现在正文里", dump.contains("E=mc^2"))
    }

    @Test
    fun `渲染结果会被塞进 Image 块且保留 data url`() = runBlocking {
        val blocks = DocParser.parse("${D}\nE=mc^2\n${D}")
        val inflated = DocExportMedia.inflate(blocks) { fakePng }
        val image = inflated[0] as DocBlock.Image
        assertEquals(fakePng, image.url)
        assertEquals("公式", image.alt)
    }

    /** 把 zip 的条目名和 word/document.xml 的内容都读出来（纯 JVM，够用） */
    private fun zipDump(bytes: ByteArray): String {
        val sb = StringBuilder()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var e = zip.nextEntry
            while (e != null) {
                sb.append(e.name).append('\n')
                if (e.name == "word/document.xml") {
                    sb.append(zip.readBytes().toString(Charsets.UTF_8)).append('\n')
                }
                e = zip.nextEntry
            }
        }
        return sb.toString()
    }
}