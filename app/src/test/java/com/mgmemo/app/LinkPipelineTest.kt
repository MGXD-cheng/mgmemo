package com.mgmemo.app

import com.mgmemo.app.data.DocParser
import com.mgmemo.app.data.HtmlRenderer
import com.mgmemo.app.data.MarkdownWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 链接链路回归测试。
 *
 * v2.2 的老 bug 是「链接只剩文字」，根因是三条链路各自丢一次：
 *   ① Markdown → AST   ② AST → HTML   ③ HTML → Markdown（WYSIWYG 回写）
 * 三条都必须过，否则会出现「修完看着好了，编辑一次又没了」。
 */
class LinkPipelineTest {

    // ==================== ① Markdown → AST ====================

    @Test
    fun `Markdown 链接保留文字与地址`() {
        val runs = DocParser.parseInline("看这个 [GitHub](https://github.com) 挺不错")
        val link = runs.firstOrNull { it.href != null }
        assertTrue("应解析出带 href 的片段", link != null)
        assertEquals("GitHub", link!!.text)
        assertEquals("https://github.com", link.href)
        // 链接前后的文字不受影响
        assertEquals("看这个 ", runs.first().text)
        assertTrue(runs.last().text.startsWith(" 挺不错"))
    }

    @Test
    fun `链接文字内的粗体保留且仍带 href`() {
        val runs = DocParser.parseInline("[**重点**](https://example.com)")
        val boldLink = runs.firstOrNull { it.bold && it.href != null }
        assertTrue("粗体 + 链接应同时成立", boldLink != null)
        assertEquals("重点", boldLink!!.text)
    }

    @Test
    fun `危险协议的链接只保留文字`() {
        listOf(
            "[点我](javascript:alert(1))",
            "[点我](data:text/html;base64,PHNjcmlwdD4=)",
            "[点我](intent://evil#Intent;end)",
            "[点我](file:///etc/passwd)"
        ).forEach { md ->
            val runs = DocParser.parseInline(md)
            assertTrue("$md 不应产生 href", runs.none { it.href != null })
            // 注：`javascript:alert(1))` 这种双右括号的写法，多出来那个 ")" 属于正文，
            // 所以只断言"以点我开头"，不要求整串相等
            assertTrue("文字应保留：$md", runs.joinToString("") { it.text }.startsWith("点我"))
        }
        assertNull(DocParser.sanitizeHref("javascript:alert(1)"))
        assertEquals("https://a.com", DocParser.sanitizeHref("  https://a.com  "))
        assertEquals("https://www.a.com", DocParser.sanitizeHref("www.a.com"))
        assertEquals("mailto:a@b.com", DocParser.sanitizeHref("mailto:a@b.com"))
    }

    // ==================== ② AST → HTML ====================

    @Test
    fun `HTML 输出可点击的 a 标签并转义属性`() {
        val html = HtmlRenderer.renderBody("[GitHub](https://github.com)")
        assertTrue(html.contains("<a href=\"https://github.com\""))
        assertTrue(html.contains(">GitHub</a>"))

        val tricky = HtmlRenderer.renderBody("[x](https://a.com/?q=\"onmouseover=1)")
        assertTrue("引号必须被转义：$tricky", tricky.contains("quot;"))
    }

    @Test
    fun `HTML 里的 a 标签能被解析回来`() {
        val runs = DocParser.parseInline("""<a href="https://kotlinlang.org">Kotlin</a>""")
        val link = runs.firstOrNull { it.href != null }
        assertTrue(link != null)
        assertEquals("Kotlin", link!!.text)
        assertEquals("https://kotlinlang.org", link.href)
    }

    // ==================== ③ HTML → Markdown（回写） ====================

    @Test
    fun `所见即所得回写不会把链接弄丢`() {
        val html = """<p>看看 <a href="https://github.com">GitHub</a> 上的项目</p>"""
        val md = MarkdownWriter.fromHtml(html)
        assertTrue("回写结果应含链接语法：$md", md.contains("[GitHub](https://github.com)"))

        // 再走一遍完整往返，内容应稳定
        val again = MarkdownWriter.fromHtml(HtmlRenderer.renderBody(md))
        assertTrue("二次往返仍应保留链接：$again", again.contains("[GitHub](https://github.com)"))
    }

    @Test
    fun `三向往返稳定且不丢文字`() {
        val md = "# 标题\n\n段落 [A](https://a.com) 和 [B](https://b.com) 结束。"
        val html = HtmlRenderer.renderBody(md)
        val back = MarkdownWriter.fromHtml(html)
        assertTrue(back.contains("[A](https://a.com)"))
        assertTrue(back.contains("[B](https://b.com)"))
        assertTrue(back.contains("# 标题"))
        // 纯文本剥离也要正常
        val plain = com.mgmemo.app.data.ExportUtils.markdownToPlainText(md)
        assertTrue(plain.contains("段落 A 和 B 结束。"))
    }

    // ==================== 预览页安全 ====================

    @Test
    fun `首屏文档仍然是零网络并且 mermaid 使用 strict`() {
        val doc = HtmlRenderer.document("<p>x</p>", "light")
        assertFalse("不应出现任何 http(s) 资源", doc.contains("src=\"http"))
        assertTrue("mermaid 必须是 strict", doc.contains("securityLevel:'strict'"))
        assertFalse("不允许 loose", doc.contains("securityLevel:'loose'"))
    }
}