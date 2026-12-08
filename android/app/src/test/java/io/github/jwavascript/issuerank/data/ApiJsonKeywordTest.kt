package io.github.jwavascript.issuerank.data

import io.github.jwavascript.issuerank.data.TestFiles.fixture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 키워드 응답 해석(O16 검증표 줄 1 · AC-15-7): `GET /api/keyword-pool` · `GET /api/timeline` · `GET /api/keywords`를
 * openapi 0.8.0 계약대로 읽고, 계약과 다른 모양은 [BadResponseException](= ErrorKind.BAD_RESPONSE)으로 거절한다.
 * 계약에 없는 칸(`key` · `collectedOn` · `fingerprints`)은 웹처럼 읽지 않고 버린다.
 */
class ApiJsonKeywordTest {
    @Test
    fun keywordPool_readsTheContract_andDropsUnknownSections() {
        val pool = ApiJson.keywordPool(fixture("keyword-pool.json"))
        assertEquals(30, pool.days)
        assertEquals("2026-11-08" to "2026-12-07", pool.from to pool.to)
        assertEquals(3, pool.total)
        assertEquals(420, pool.events)
        assertEquals(311, pool.taggedEvents)
        assertEquals("2026-10-07", pool.firstDate)
        assertEquals("2026-12-07", pool.lastDate)
        assertEquals("2026-12-07T04:31:27.000Z", pool.updatedAt)
        assertEquals(listOf("반도체 수출", "국회 본회의", "집중호우"), pool.items.map { it.name }) // 서버 순서 그대로
        val first = pool.items.first()
        assertEquals(listOf("반도체 수출", "반도체수출"), first.variants)
        assertEquals(listOf(7, 11, 184), listOf(first.days, first.events, first.maxArticleCount))
        assertEquals(listOf(SectionKey.ECO, SectionKey.IT), first.sections)
        assertEquals("2026-11-12" to "2026-12-06", first.firstDate to first.lastDate)
        // 모르는 섹션 키는 버린다(랭킹과 같은 규칙 — 섹션 이름 문구가 고정이라 그릴 수 없음)
        assertEquals(listOf(SectionKey.SOC), pool.items.last().sections)
    }

    @Test
    fun keywordPool_emptyAndNullShapesAreAllowed() {
        val empty = ApiJson.keywordPool(
            """{"days":7,"from":"2026-12-01","to":"2026-12-07","total":0,"items":[],"events":0,"taggedEvents":0,
               "firstDate":null,"lastDate":null,"updatedAt":null}""",
        )
        assertEquals(emptyList<PoolKeyword>(), empty.items)
        assertNull(empty.firstDate)
        assertNull(empty.lastDate)
        assertNull(empty.updatedAt)
    }

    @Test
    fun keywordPool_rejectsShapesOutsideTheContract() {
        val base = fixture("keyword-pool.json")
        val bad = listOf(
            base.replace("\"days\": 30,", "\"days\": 0,"), //                     집계 기간 0
            base.replace("\"total\": 3,", "\"total\": -1,"),
            base.replace("\"events\": 420,", "\"events\": -1,"),
            base.replace("\"taggedEvents\": 311,", "\"taggedEvents\": \"311\","),
            base.replace("\"from\": \"2026-11-08\",", "\"from\": \"2026-13-08\","), // 달력에 없는 날
            base.replace("\"to\": \"2026-12-07\",", "\"to\": \"어제\","),
            base.replace("\"updatedAt\": \"2026-12-07T04:31:27.000Z\",", "\"updatedAt\": \"2026-12-07\","), // 날짜만 = 시각 아님
            base.replace("\"events\": 420,", ""), //                              있어야 하는 칸 빠짐(널 수 있는 firstDate · updatedAt은 없어도 null — 웹 data.firstDate와 같음)
            base.replace("\"name\": \"반도체 수출\",", "\"name\": null,"),
            base.replace("\"days\": 7,", "\"days\": 0,"), //                       항목의 날수 · 사건 수는 1 이상(0은 셈이 깨진 것)
            // 서버는 '하루만 오른 키워드'를 빼지만(openapi minimum 2) 그 업무 규칙까지 해석에서 막지는 않는다 —
            // 규칙이 B단계에서 느슨해지면 앱이 목록 전체를 거절하는 쪽이 더 나쁘다(랭킹 articleCount와 같은 결).
            base.replace("\"events\": 11,", "\"events\": 0,"),
            base.replace("\"variants\": [\"반도체 수출\", \"반도체수출\"],", "\"variants\": \"반도체 수출\","),
            base.replace("\"sections\": [\"eco\", \"it\"],", "\"sections\": [1],"),
            base.replace("\"maxArticleCount\": 184,", "\"maxArticleCount\": -1,"),
        )
        for (text in bad) assertThrows(text.take(40), BadResponseException::class.java) { ApiJson.keywordPool(text) }
    }

    @Test
    fun timeline_readsTheContract_andKeepsNullSummary() {
        val result = ApiJson.timeline(fixture("timeline.json"))
        assertEquals(listOf("ev-1", "ev-2"), result.items.map { it.id })
        assertEquals("2026-12-01T05:10:00.000Z|ev-2", result.nextCursor)
        assertEquals(24, result.total)
        assertEquals(31, result.relatedCount)
        assertEquals("2026-10-07" to "2026-12-07", result.firstDate to result.lastDate)
        assertEquals("2026-12-07T04:31:27.000Z", result.updatedAt)
        assertEquals(listOf("2026-11-19"), result.failedCollections)
        val first = result.items.first()
        assertEquals("반도체 수출 11월에도 최대치", first.title)
        assertEquals(2, first.summary!!.size)
        assertEquals("2026-12-06T21:40:00.000Z", first.publishedAt)
        assertEquals("2026-12-07", first.date)
        assertEquals(listOf("반도체 수출", "수출"), first.keywords)
        assertEquals(listOf("랭킹 1위", "연관기사 184건"), first.reasons)
        assertEquals(listOf("연합뉴스", "메모"), first.sources.map { it.name }) // 걸러내기는 화면 규칙(KeywordRules.sources)
        assertNull(result.items.last().summary) //                                요약 없음 = null(카드와 같은 규칙)
        assertEquals(emptyList<String>(), result.items.last().reasons)
    }

    @Test
    fun timeline_rejectsShapesOutsideTheContract() {
        val base = fixture("timeline.json")
        val bad = listOf(
            base.replace("\"summary\": null,", "\"summary\": \"한 줄\","), //       배열 또는 null만
            base.replace("\"total\": 24,", "\"total\": -1,"),
            base.replace("\"relatedCount\": 31,", "\"relatedCount\": null,"),
            base.replace("\"publishedAt\": \"2026-12-06T21:40:00.000Z\",", "\"publishedAt\": \"2026-12-06\","),
            base.replace("\"date\": \"2026-12-07\",\n      \"collectedOn\"", "\"date\": \"2026-12-00\",\n      \"collectedOn\""),
            base.replace("\"failedCollections\": [\"2026-11-19\"]", "\"failedCollections\": [\"어제\"]"),
            base.replace("\"keywords\": [\"국회 본회의\"],", ""),
            base.replace("\"url\": \"https://news.naver.com/b\"", "\"url\": null"),
            """{"items":{},"nextCursor":null,"total":0,"relatedCount":0,"firstDate":null,"lastDate":null,"updatedAt":null,"failedCollections":[]}""",
            """{"items":[1],"nextCursor":null,"total":0,"relatedCount":0,"firstDate":null,"lastDate":null,"updatedAt":null,"failedCollections":[]}""",
        )
        for (text in bad) assertThrows(text.take(40), BadResponseException::class.java) { ApiJson.timeline(text) }
        // 커서 없음(마지막 쪽)은 정상
        assertNull(ApiJson.timeline(base.replace("\"nextCursor\": \"2026-12-01T05:10:00.000Z|ev-2\"", "\"nextCursor\": null")).nextCursor)
    }

    @Test
    fun savedKeywords_readTheContract() {
        val list = ApiJson.savedKeywords(fixture("keywords.json"))
        assertEquals(2, list.size)
        assertEquals(
            SavedKeyword("0f0d9b1e-7b1a-4a0c-9c1a-2b3c4d5e6f70", "반도체 수출", 0, true, "2026-12-01T09:00:00.000Z"),
            list.first(),
        )
        assertTrue(list.first().alerts)
        assertEquals(1, list.last().color)
        // POST 201 · PATCH 200 = 한 개
        val one = ApiJson.savedKeyword("""{"id":"id-1","name":"반도체","color":4,"alerts":false,"createdAt":"2026-12-07T00:00:00.000Z"}""")
        assertEquals(4, one.color)
        assertEquals(false, one.alerts)
    }

    @Test
    fun savedKeywords_rejectShapesOutsideTheContract() {
        val bad = listOf(
            """[{"id":"i","name":"n","color":5,"alerts":false,"createdAt":"2026-12-07T00:00:00.000Z"}]""", // 색 슬롯은 0~4
            """[{"id":"i","name":"n","color":-1,"alerts":false,"createdAt":"2026-12-07T00:00:00.000Z"}]""",
            """[{"id":"i","name":"n","color":"0","alerts":false,"createdAt":"2026-12-07T00:00:00.000Z"}]""",
            """[{"id":"i","name":"n","color":0,"alerts":"true","createdAt":"2026-12-07T00:00:00.000Z"}]""", // Android optBoolean이면 조용히 false였을 곳
            """[{"id":"i","name":"n","color":0,"alerts":null,"createdAt":"2026-12-07T00:00:00.000Z"}]""",
            """[{"id":"i","name":"n","color":0,"alerts":false,"createdAt":"2026-12-07"}]""",
            """[{"id":"i","name":null,"color":0,"alerts":false,"createdAt":"2026-12-07T00:00:00.000Z"}]""",
            """{"id":"i","name":"n","color":0,"alerts":false,"createdAt":"2026-12-07T00:00:00.000Z"}""", //  목록은 배열
        )
        for (text in bad) assertThrows(text.take(40), BadResponseException::class.java) { ApiJson.savedKeywords(text) }
    }
}
