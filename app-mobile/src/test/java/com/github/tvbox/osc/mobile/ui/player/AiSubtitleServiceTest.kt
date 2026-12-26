package com.github.tvbox.osc.mobile.ui.player

import com.github.tvbox.osc.subtitle.model.Subtitle
import org.junit.Assert.assertEquals
import org.junit.Test

class AiSubtitleServiceTest {
    @Test
    fun normalizesOpenAiCompatibleEndpoints() {
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            AiSubtitleService.normalizedEndpoint("https://api.openai.com/v1"),
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            AiSubtitleService.normalizedEndpoint("https://api.openai.com/v1/"),
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            AiSubtitleService.normalizedEndpoint("https://api.openai.com/v1/chat/completions"),
        )
        assertEquals(
            "http://localhost:11434/chat/completions",
            AiSubtitleService.normalizedEndpoint("http://localhost:11434/chat/completions"),
        )
    }

    @Test
    fun parsesTranslationArraysByIndex() {
        val result = AiSubtitleService.parseTranslations(
            """
            ```json
            [{"id":1,"text":"第二句"},{"id":0,"text":"第一句"}]
            ```
            """.trimIndent(),
            2,
        )
        assertEquals(listOf("第一句", "第二句"), result)
    }

    @Test
    fun parsesWrappedTranslationArrayAndPlainSingleText() {
        val wrapped = AiSubtitleService.parseTranslations(
            """{"translations":[{"id":0,"text":"你好"}]}""",
            1,
        )
        assertEquals(listOf("你好"), wrapped)
        assertEquals(
            listOf("纯文本译文"),
            AiSubtitleService.parseTranslations("纯文本译文", 1),
        )
    }

    @Test
    fun removesAssAndHtmlMarkupFromSubtitleText() {
        val subtitle = Subtitle().apply {
            content = "{\\an8}<i>Hello</i>\\Nworld"
        }
        assertEquals("Hello\nworld", AiSubtitleService.plainSubtitleText(subtitle))
    }
}
