package com.github.tvbox.osc.mobile.data.pan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PanLinkCheckTest {

    @Test fun parsesQuarkWithPassword() {
        val link = PanLinkCheck.parse("https://pan.quark.cn/s/abc123XYZ?pwd=7f3k")
        assertEquals(PanProvider.QUARK, link?.provider)
        assertEquals("abc123XYZ", link?.shareId)
        assertEquals("7f3k", link?.password)
    }

    @Test fun parsesAliAnd123NewDomain() {
        assertEquals(PanProvider.ALI, PanLinkCheck.parse("https://www.alipan.com/s/8stgXuDFsLy")?.provider)
        val link = PanLinkCheck.parse("https://uid.share.123pan.cn/123pan/AbCdEf")
        assertEquals(PanProvider.PAN123, link?.provider)
        assertEquals("AbCdEf", link?.shareId)
    }

    @Test fun parsesBaiduAndTianyi() {
        assertEquals("xyzABC", PanLinkCheck.parse("https://pan.baidu.com/s/1xyzABC?pwd=ab12")?.shareId)
        val ty = PanLinkCheck.parse("https://cloud.189.cn/web/share?code=qI3aMjqYRrqa")
        assertEquals(PanProvider.TIANYI, ty?.provider)
        assertEquals("", ty?.password)
    }

    @Test fun hashPasswordAndNonPan() {
        assertEquals("9k2m", PanLinkCheck.parse("https://drive.uc.cn/s/abcDEF#9k2m")?.password)
        assertNull(PanLinkCheck.parse("https://example.com/video/index.m3u8"))
        assertNull(PanLinkCheck.parse(""))
        assertNull(PanLinkCheck.parse(null))
    }

    @Test fun baiduStatusMapping() {
        assertEquals(PanLinkStatus.Invalid, PanLinkCheck.baiduStatus("<title>页面不存在</title>", ""))
        assertEquals(PanLinkStatus.NeedPassword, PanLinkCheck.baiduStatus("请输入提取码", ""))
        assertEquals(PanLinkStatus.Valid, PanLinkCheck.baiduStatus("var yunData = {share_uk: 1}", ""))
        assertEquals(PanLinkStatus.Unknown, PanLinkCheck.baiduStatus("<html>hi</html>", ""))
    }

    @Test fun quarkStatusMapping() {
        assertEquals(PanLinkStatus.Valid, PanLinkCheck.quarkStatus(0))
        assertEquals(PanLinkStatus.NeedPassword, PanLinkCheck.quarkStatus(41008))
        assertEquals(PanLinkStatus.Invalid, PanLinkCheck.quarkStatus(41006))
        assertEquals(PanLinkStatus.Unknown, PanLinkCheck.quarkStatus(99999))
    }

    @Test fun parsesPushPrefixAndTvboxDelimiters() {
        val push = PanLinkCheck.parse("push://https://pan.quark.cn/s/abc123XYZ?pwd=7f3k|电影.mkv")
        assertEquals(PanProvider.QUARK, push?.provider)
        assertEquals("abc123XYZ", push?.shareId)
        assertEquals("7f3k", push?.password)

        val ali = PanLinkCheck.parse("1\$https://www.alipan.com/s/8stgXuDFsLy|4K原盘")
        assertEquals(PanProvider.ALI, ali?.provider)
        assertEquals("8stgXuDFsLy", ali?.shareId)
    }
}
