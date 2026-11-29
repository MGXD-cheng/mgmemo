package com.mgmemo.app

import com.mgmemo.app.data.UpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * GitHub 更新逻辑的纯 JVM 测试。
 * 只覆盖解析 / 版本比较 / 下载地址选择这些纯函数 —— 网络部分靠真机验证。
 */
class UpdateCheckerTest {

    private val sampleJson = """
        {
          "tag_name": "v2.4",
          "name": "MGMemo v2.4 · 测试版",
          "body": "### 新增\n- 星标与置顶",
          "html_url": "https://github.com/MGXD-cheng/mgmemo/releases/tag/v2.4",
          "assets": [
            {
              "name": "MGMemo-v2.4-debug.apk",
              "size": 16352018,
              "browser_download_url": "https://github.com/MGXD-cheng/mgmemo/releases/download/v2.4/MGMemo-v2.4-debug.apk"
            }
          ]
        }
    """.trimIndent()

    @Test
    fun `解析 Release JSON 得到版本与 APK 地址`() {
        val info = UpdateChecker.parseRelease(sampleJson)
        assertTrue("应能解析", info != null)
        info!!
        assertEquals("2.4", info.versionName)
        assertEquals("v2.4", info.tagName)
        assertEquals("MGMemo v2.4 · 测试版", info.title)
        assertTrue(info.notes.contains("星标"))
        assertEquals(16352018L, info.sizeBytes)
        assertTrue(info.apkName.endsWith(".apk"))
    }

    @Test
    fun `没有 APK 附件时返回 null`() {
        val json = """
            {"tag_name":"v2.4","assets":[{"name":"source.zip","browser_download_url":"x"}]}
        """.trimIndent()
        assertNull(UpdateChecker.parseRelease(json))
        assertNull(UpdateChecker.parseRelease(""))
        assertNull(UpdateChecker.parseRelease("这不是 JSON"))
    }

    @Test
    fun `版本号比较遵循数字大小而非字典序`() {
        assertTrue(UpdateChecker.isNewer("2.3", "2.2"))
        assertTrue(UpdateChecker.isNewer("2.10", "2.9"))
        assertFalse(UpdateChecker.isNewer("2.2", "2.2"))
        assertFalse(UpdateChecker.isNewer("1.9", "2.2"))
        assertTrue("缺段按 0 处理", UpdateChecker.compareVersions("2.3", "2.3.0") == 0)
        assertTrue("带 v 前缀不影响比较", UpdateChecker.isNewer("v3.0", "2.99"))
        assertEquals("2.3", UpdateChecker.normalize(" v2.3 "))
    }

    @Test
    fun `下载地址优先走镜像并有直连兜底`() {
        val urls = UpdateChecker.downloadUrls(
            "https://github.com/MGXD-cheng/mgmemo/releases/download/v2.4/MGMemo-v2.4-debug.apk"
        )
        assertEquals(2, urls.size)
        assertTrue(urls[0].startsWith("https://gh-proxy.com/https://github.com/"))
        assertTrue(urls[1].startsWith("https://github.com/"))
        assertTrue(UpdateChecker.downloadUrls("").isEmpty())
    }

    @Test
    fun `无效 APK 不会被当成下载成功`() {
        val tmp = File.createTempFile("fake", ".apk")
        try {
            tmp.writeText("404 Not Found")
            assertFalse(UpdateChecker.looksLikeApk(tmp))
        } finally {
            tmp.delete()
        }
        assertFalse("不存在的文件", UpdateChecker.looksLikeApk(File("/tmp/definitely-not-here.apk")))
    }
}