package com.mgmemo.app

import com.mgmemo.app.data.DocBlock
import com.mgmemo.app.data.DocParser
import com.mgmemo.app.data.ExportUtils
import com.mgmemo.app.data.HtmlRenderer
import com.mgmemo.app.data.MarkdownWriter
import com.mgmemo.app.data.TaskList
import com.mgmemo.app.data.WordWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

/**
 * v2.6：嵌套列表缩进接线 + 任务列表可勾选。
 *
 * 这里的重点不是「能渲染」，而是「编辑一次不会变形」：
 * 列表缩进和勾选状态都要能在 Markdown ↔ HTML ↔ Markdown 之间稳定往返。
 */
class ListAndTaskTest {

    // ==================== 嵌套列表 ====================

    @Test
    fun `两个空格一层缩进被记录`() {
        val blocks = DocParser.parse("- 一级\n  - 二级\n    - 三级")
        val indents = blocks.filterIsInstance<DocBlock.Paragraph>().map { it.indent }
        assertEquals(listOf(0, 1, 2), indents)
        assertTrue(blocks.all { (it as DocBlock.Paragraph).bullet })
    }

    @Test
    fun `Tab 算两层且最多三级`() {
        val blocks = DocParser.parse("\t- A\n\t\t\t\t- B")
        val indents = blocks.filterIsInstance<DocBlock.Paragraph>().map { it.indent }
        assertEquals(1, indents[0])
        assertEquals("再深也只到 3", 3, indents[1])
    }

    @Test
    fun `有序列表同样带缩进`() {
        val blocks = DocParser.parse("1. 甲\n   1. 乙")
        val ps = blocks.filterIsInstance<DocBlock.Paragraph>()
        assertEquals(1, ps[0].ordered)
        assertEquals(0, ps[0].indent)
        assertEquals(1, ps[1].indent)
    }

    @Test
    fun `预览 HTML 用 margin-left 表达层级`() {
        val html = HtmlRenderer.renderBody("- 一级\n  - 二级")
        assertTrue("应存在缩进样式：$html", html.contains("margin-left:"))
    }

    @Test
    fun `回写保持缩进，不会被压平`() {
        val md = MarkdownWriter.fromHtml(HtmlRenderer.renderBody("- 一级\n  - 二级"))
        assertTrue("二级应保留前导空格：$md", md.lines().any { it.startsWith("  - ") })
        assertTrue(md.contains("- 一级"))
    }

    // ==================== 任务列表 ====================

    @Test
    fun `任务项记录状态而不是拼 Unicode 符号`() {
        val blocks = DocParser.parse("- [ ] 未做\n- [x] 已做")
        val ps = blocks.filterIsInstance<DocBlock.Paragraph>()
        assertEquals(false, ps[0].task)
        assertEquals(true, ps[1].task)
        assertFalse("runs 里不应再塞 ☐ 符号", ps[0].runs.joinToString("") { it.text }.contains("☐"))
    }

    @Test
    fun `预览渲染成可点复选框且序号连续`() {
        val html = HtmlRenderer.renderBody("- [ ] A\n- [x] B")
        assertTrue(html.contains("class=\"task-box\" data-task=\"0\""))
        assertTrue(html.contains("class=\"task-box\" data-task=\"1\""))
        assertTrue("已完成应显示对勾：$html", html.contains("☑"))
        assertTrue(html.contains("☐"))
    }

    @Test
    fun `任务项也支持缩进`() {
        val blocks = DocParser.parse("- [ ] 父\n  - [ ] 子")
        val ps = blocks.filterIsInstance<DocBlock.Paragraph>()
        assertEquals(0, ps[0].indent)
        assertEquals(1, ps[1].indent)
    }

    @Test
    fun `回写保留复选框语法`() {
        val md = MarkdownWriter.fromHtml(
            HtmlRenderer.renderBody("- [ ] A\n- [x] B\n  - [ ] C")
        )
        assertTrue(md.contains("- [ ] A"))
        assertTrue(md.contains("- [x] B"))
        assertTrue("子任务应带缩进：$md", md.lines().any { it.trimStart().startsWith("- [ ] C") && it.startsWith(" ") })
    }

    @Test
    fun `纯文本导出补回符号与缩进`() {
        val plain = ExportUtils.markdownToPlainText("- [x] 做完了\n  - [ ] 还没")
        assertTrue(plain.contains("☑ 做完了"))
        assertTrue(plain.contains("☐ 还没"))
        assertTrue("子项应有缩进：$plain", plain.contains("  ☐"))
    }

    @Test
    fun `Word 导出不崩且带勾选符号`() {
        val blocks = DocParser.parse("# 待办\n\n- [x] 甲\n  - [ ] 乙")
        val out = ByteArrayOutputStream()
        WordWriter.build(out, blocks)
        val dump = zipDump(out.toByteArray())
        assertTrue(dump.contains("word/document.xml"))
        assertTrue("应含已完成符号", dump.contains("☑"))
        assertTrue("应含未完成符号", dump.contains("☐"))
    }

    // ==================== 勾选写回源码 ====================

    @Test
    fun `翻转第 N 个任务行不影响其它内容`() {
        val md = "- [ ] A\n正文\n- [x] B\n  - [ ] C"
        val once = TaskList.toggleNth(md, 0)!!
        assertTrue(once.startsWith("- [x] A"))
        assertTrue("其它行必须原样保留", once.contains("正文"))
        assertTrue(once.contains("- [x] B"))
        assertTrue(once.contains("  - [ ] C"))

        val back = TaskList.toggleNth(once, 0)!!
        assertEquals(md, back)
    }

    @Test
    fun `可以翻转嵌套子任务且保留缩进与序号符号`() {
        val md = "- [ ] A\n  - [ ] B"
        val out = TaskList.toggleNth(md, 1)!!
        assertTrue("缩进要保留：$out", out.contains("  - [x] B"))

        val ordered = TaskList.toggleNth("1. [ ] 第一步", 0)!!
        assertTrue("有序任务列表符号要保留：$ordered", ordered.startsWith("1. [x]"))
    }

    @Test
    fun `越界序号返回 null 不改内容`() {
        val md = "- [ ] A"
        assertNull(TaskList.toggleNth(md, 5))
        assertNull(TaskList.toggleNth(md, -1))
        assertEquals(1, TaskList.count(md))
    }

    @Test
    fun `序号计数与预览编号一致`() {
        // 预览按 AST 里的任务块顺序编号，源码按任务行顺序计数，两者必须一致
        val md = "- [ ] 一\n- 普通项\n- [x] 二\n  - [ ] 三"
        assertEquals(3, TaskList.count(md))
        val blocks = DocParser.parse(md)
        assertEquals(3, blocks.filterIsInstance<DocBlock.Paragraph>().count { it.task != null })
    }

    /** 解压 docx 关键条目，检查 WordprocessingML 结构 */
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