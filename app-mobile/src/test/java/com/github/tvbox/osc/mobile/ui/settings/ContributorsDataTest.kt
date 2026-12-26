package com.github.tvbox.osc.mobile.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContributorsDataTest {

    @Test fun parsesMergedCommunityPullsAndFiltersOwnerAndUnmerged() {
        val raw = """
            [
              {
                "number": 16,
                "title": "feat(ui): 优化详情页动画",
                "merged_at": "2026-12-27T08:00:00Z",
                "html_url": "https://github.com/ingriddaleusag-dotcom/Koreplay/pull/16",
                "user": {
                  "login": "newdev",
                  "type": "User",
                  "avatar_url": "https://avatars.githubusercontent.com/u/123?v=4",
                  "html_url": "https://github.com/newdev"
                }
              },
              {
                "number": 17,
                "title": "draft unmerged",
                "merged_at": null,
                "user": { "login": "unmerged", "type": "User" }
              },
              {
                "number": 18,
                "title": "owner pr",
                "merged_at": "2026-12-27T09:00:00Z",
                "user": { "login": "ingriddaleusag-dotcom", "type": "User" }
              },
              {
                "number": 19,
                "title": "bot pr",
                "merged_at": "2026-12-27T09:00:00Z",
                "user": { "login": "dependabot[bot]", "type": "Bot" }
              }
            ]
        """.trimIndent()
        val parsed = parseGithubPullsJson(raw)
        assertEquals(1, parsed.size)
        assertEquals(16, parsed[0].number)
        assertEquals("优化详情页动画", parsed[0].title)
        assertEquals("2026-12-27", parsed[0].mergedDate)
        assertEquals("newdev", parsed[0].login)
    }

    @Test fun mergesRemotePullsWithoutDuplicatingBuiltinEntries() {
        val merged = mergeContributors(
            builtin = ContributorsRepository.builtin,
            remote = listOf(
                RemoteMergedPr(15, "Feat pan link check", "2026-12-26", "u1", "shcqiu", "a1", "p1"),
                RemoteMergedPr(20, "新增倍速记忆快捷键", "2026-12-28", "u2", "shcqiu", "a1", "p1"),
                RemoteMergedPr(21, "修复平板布局边距", "2026-12-29", "u3", "alice", "a2", "p2"),
            ),
        )
        val shcqiu = merged.first { it.login == "shcqiu" }
        assertEquals(listOf(20, 15), shcqiu.prs.map { it.number })
        // Builtin PR #15 keeps curated Chinese title
        assertEquals("网盘分享链接检测", shcqiu.prs.first { it.number == 15 }.title)
        assertTrue(shcqiu.localAssetPath == "contributors/shcqiu.jpg")
        assertTrue(merged.any { it.login == "alice" && it.prs.single().number == 21 && it.localAssetPath == null })
    }
}
