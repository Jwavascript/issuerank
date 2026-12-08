package io.github.jwavascript.issuerank.data

import io.github.jwavascript.issuerank.data.TestFiles.fixture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 키워드 순수 규칙(O16 검증표 줄 2 · AC-15-7) = 웹 `ex12/public/keywords.js`의 판정 그대로:
 * 고르기 검증(2~40자 · 제어문자 · 정규화 중복 · 최대 3개) · 기간 프리셋 날짜 셈 · 질의 꼴 · 결과 합치기 ·
 * 출처 걸러내기 · **빈 이유 4종**(AC-17-4) · 상태 글. 글자는 strings_web.xml에서 읽어 웹 문구와 맞댄다.
 */
class KeywordRulesTest {
    private val s = XmlStrings
    private val today = "2026-12-07"
    private fun text(parts: List<Msg>) = parts.joinToString(" ") { it.text(s) }

    @Test
    fun addJudgesLikeTheWeb_lengthThenDuplicateThenLimit() {
        // 웹 add(): 다듬은 뒤 2자 미만 · 40자 초과 · 제어문자 = "키워드는 2~40자로 입력해 주세요"
        assertEquals(AddKeyword.Ok("반도체"), KeywordRules.add(emptyList(), "  반도체 "))
        assertEquals(AddKeyword.BadName, KeywordRules.add(emptyList(), " 가 "))
        assertEquals(AddKeyword.BadName, KeywordRules.add(emptyList(), ""))
        assertEquals(AddKeyword.Ok("가나"), KeywordRules.add(emptyList(), "가나"))
        assertEquals(AddKeyword.Ok("가".repeat(40)), KeywordRules.add(emptyList(), "가".repeat(40)))
        assertEquals(AddKeyword.BadName, KeywordRules.add(emptyList(), "가".repeat(41)))
        assertEquals(AddKeyword.BadName, KeywordRules.add(emptyList(), "반도\u0007체")) // \p{Cc}
        assertEquals(AddKeyword.BadName, KeywordRules.add(emptyList(), "반도​체")) // \p{Cf}(zero width)
        // 중복은 정규화해서(NFKC + 소문자 + 공백 하나) — 오류가 아니라 보통 글
        assertEquals(AddKeyword.Duplicate, KeywordRules.add(listOf("반도체 수출"), "반도체  수출"))
        assertEquals(AddKeyword.Duplicate, KeywordRules.add(listOf("AI"), "ai"))
        assertEquals(AddKeyword.Duplicate, KeywordRules.add(listOf("ＡＩ"), "AI")) // 전각 → NFKC
        // 길이 → 중복 → 상한 순서(웹과 같은 순서): 3개가 차 있어도 길이가 먼저
        val three = listOf("가나", "다라", "마바")
        assertEquals(AddKeyword.BadName, KeywordRules.add(three, "가"))
        assertEquals(AddKeyword.Duplicate, KeywordRules.add(three, "다라"))
        assertEquals(AddKeyword.Full, KeywordRules.add(three, "사아"))
        // 문구(웹 글자 그대로) · 성공은 글 없음
        assertNull(AddKeyword.Ok("x").message)
        assertEquals("키워드는 2~40자로 입력해 주세요", s[AddKeyword.BadName.message!!])
        assertEquals("이미 선택한 키워드입니다", s[AddKeyword.Duplicate.message!!])
        assertEquals("키워드는 최대 3개까지 함께 볼 수 있습니다", s[AddKeyword.Full.message!!])
    }

    @Test
    fun normalizeMatchesTheWebNorm() {
        assertEquals("반도체 수출", KeywordRules.normalize(" 반도체 　수출 "))
        assertEquals("ai 반도제", KeywordRules.normalize("ＡＩ	반도제"))
        assertEquals("ai", KeywordRules.normalize("Ａｉ"))
        assertEquals("a b", KeywordRules.normalize("a b"))
        assertEquals("", KeywordRules.normalize("﻿  "))
        // 고르기 · 빼기 · 색 찾기 모두 같은 정규화
        assertTrue(KeywordRules.isSelected(listOf("반도체  수출"), "반도체 수출"))
        assertFalse(KeywordRules.isSelected(listOf("반도체"), "반도체 수출"))
        assertEquals(listOf("국회"), KeywordRules.remove(listOf("국회", "반도체 수출"), "반도체  수출"))
        val saved = ApiJson.savedKeywords(fixture("keywords.json"))
        assertEquals(0, KeywordRules.colorOf(saved, "반도체  수출"))
        assertEquals(1, KeywordRules.colorOf(saved, "국회 본회의"))
        assertNull(KeywordRules.colorOf(saved, "집중호우")) // 저장하지 않은 키워드 = 색 없음
    }

    @Test
    fun periodPresetsAndQueryAreTheWebParams() {
        assertEquals("2026-12-01" to today, KeywordRules.range(KeywordPeriod.WEEK, today)) // 웹 addDays(TODAY, 1 - 7)
        assertEquals("2026-11-08" to today, KeywordRules.range(KeywordPeriod.MONTH, today)) // addDays(TODAY, -29)
        assertEquals("2026-09-09" to today, KeywordRules.range(KeywordPeriod.QUARTER, today))
        val query = KeywordRules.query(listOf("반도체 수출", "국회"), KeywordPeriod.MONTH, KeywordOrder.DESC, KeywordMode.MAJOR, today)
        assertEquals(
            "q=%EB%B0%98%EB%8F%84%EC%B2%B4%20%EC%88%98%EC%B6%9C&q=%EA%B5%AD%ED%9A%8C" +
                "&from=2026-11-08&to=2026-12-07&order=desc&mode=major",
            query.search(),
        )
        // 더 보기 = 같은 조건 + 커서(웹 query.set('cursor', cursor))
        val more = KeywordRules.more(query, "2026-12-01T05:10:00.000Z|ev-2")
        assertEquals(query.search() + "&cursor=2026-12-01T05%3A10%3A00.000Z%7Cev-2", more.search())
        assertEquals("order=asc", KeywordOrder.ASC.let { "order=" + it.value })
        assertEquals(
            "mode=all",
            "mode=" + KeywordRules.query(listOf("가나"), KeywordPeriod.WEEK, KeywordOrder.ASC, KeywordMode.ALL, today).mode.value,
        )
        // 더 보기 단추 글(웹 kwMore.textContent)
        assertEquals("이전 보도 더 보기", s[KeywordOrder.DESC.moreLabel])
        assertEquals("다음 보도 더 보기", s[KeywordOrder.ASC.moreLabel])
    }

    @Test
    fun mergeKeepsFirstOrderAndLetsTheNewerIdWin() {
        val result = ApiJson.timeline(fixture("timeline.json"))
        val (first, second) = result.items
        val changed = second.copy(title = "제목이 바뀐 같은 사건")
        val third = first.copy(id = "ev-3", title = "셋째")
        // 웹 [...new Map([...items, ...data.items].map(e => [e.id, e])).values()]
        val merged = KeywordRules.merge(listOf(first, second), listOf(changed, third))
        assertEquals(listOf("ev-1", "ev-2", "ev-3"), merged.map { it.id })
        assertEquals("제목이 바뀐 같은 사건", merged[1].title)
        assertEquals(listOf(first, second), KeywordRules.merge(listOf(first, second), emptyList()))
    }

    @Test
    fun sourcesKeepOnlyHttpLinks_andReasonFallsBackToTheWebWord() {
        val result = ApiJson.timeline(fixture("timeline.json"))
        val first = result.items.first()
        assertEquals(2, first.sources.size)
        assertEquals(listOf("https://news.naver.com/a"), KeywordRules.sources(first).map { it.url }) // javascript: 제거
        assertEquals("랭킹 1위 · 연관기사 184건", KeywordRules.reasonText(first).text(s))
        assertEquals("관련 보도", KeywordRules.reasonText(result.items.last()).text(s))
        assertEquals("출처 · 원문 2건", s[Str.KW_SOURCES, first.sources.size])
        assertEquals("2026-12-07 보도", s[Str.KW_REPORTED, first.date])
    }

    @Test
    fun poolStatusTellsTheFourEmptyReasonsApart() {
        val pool = ApiJson.keywordPool(fixture("keyword-pool.json"))
        // ① 목록이 있으면 개수 + 마지막 갱신(UTC → KST)
        assertEquals(
            "최근 30일에 여러 날 랭킹에 오른 키워드 3개 · 마지막 갱신 12.7 오후 1:31",
            text(KeywordRules.poolStatus(pool, pool.updatedAt)),
        )
        assertEquals(
            "최근 30일에 여러 날 랭킹에 오른 키워드 3개",
            text(KeywordRules.poolStatus(pool, null)),
        )
        val empty = pool.copy(items = emptyList())
        // ② 저장된 뉴스 자체가 없음 ③ 그 기간에 이슈 없음 ④ 검색어가 아직 안 붙음 ⑤ 여러 날 오른 키워드 없음(웹 순서)
        assertEquals("아직 저장된 뉴스가 없습니다.", text(KeywordRules.poolStatus(empty.copy(firstDate = null), null)))
        assertEquals(
            "최근 30일에 저장된 이슈가 없습니다. 저장된 보도는 2026-10-07 ~ 2026-12-07입니다.",
            text(KeywordRules.poolStatus(empty.copy(events = 0), null)),
        )
        assertEquals(
            "최근 30일 이슈에는 아직 키워드가 붙어 있지 않습니다. 검색창으로 직접 찾아 주세요.",
            text(KeywordRules.poolStatus(empty.copy(taggedEvents = 0), null)),
        )
        assertEquals(
            "최근 30일에 여러 날 이어 랭킹에 오른 키워드가 없습니다. 기간을 넓히거나 직접 검색해 주세요.",
            text(KeywordRules.poolStatus(empty, null)),
        )
        // lastDate가 없으면 firstDate를 양쪽에(웹 data.lastDate가 같은 날)
        assertEquals(
            "최근 30일에 저장된 이슈가 없습니다. 저장된 보도는 2026-10-07 ~ 2026-10-07입니다.",
            text(KeywordRules.poolStatus(empty.copy(events = 0, lastDate = null), null)),
        )
        // 항목 아래 줄(섹션 이름은 화면이 넣는다)
        assertEquals("7일 랭킹 · 사건 11건 · 경제 · IT·과학", KeywordRules.poolMeta(pool.items.first(), "경제 · IT·과학").text(s))
    }

    @Test
    fun coverageAndSearchStatusAreTheWebMessages() {
        val result = ApiJson.timeline(fixture("timeline.json"))
        assertEquals(
            "저장된 보도 2026-10-07 ~ 2026-12-07 · 마지막 갱신 12.7 오후 1:31",
            text(KeywordRules.coverage(result, result.updatedAt)),
        )
        assertEquals("아직 저장된 뉴스가 없습니다.", text(KeywordRules.coverage(result.copy(firstDate = null), null)))
        val major = KeywordRules.query(listOf("반도체 수출"), KeywordPeriod.MONTH, KeywordOrder.DESC, KeywordMode.MAJOR, today)
        val all = major.copy(mode = KeywordMode.ALL)
        // 건수 + 저장 시작일 이전 안내 + 수집 실패 안내(웹 message 조립 순서 그대로)
        assertEquals(
            "주요 기준에 따른 24건 중 2건 표시 기간 주변 수집 실패(2026-11-19)로 일부 뉴스가 빠질 수 있습니다.",
            text(KeywordRules.searchStatus(result, 2, major)),
        )
        assertEquals(
            "관련 보도 24건 중 2건 표시 기간 주변 수집 실패(2026-11-19)로 일부 뉴스가 빠질 수 있습니다.",
            text(KeywordRules.searchStatus(result, 2, all)),
        )
        val clean = result.copy(failedCollections = emptyList())
        assertEquals("주요 기준에 따른 24건 중 2건 표시", text(KeywordRules.searchStatus(clean, 2, major)))
        assertEquals(
            "주요 기준에 따른 24건 중 2건 표시 저장 시작일 이전의 뉴스는 포함되지 않습니다.",
            text(KeywordRules.searchStatus(clean, 2, major.copy(from = "2026-09-09"))),
        )
        // 0건: 관련 보도가 있으면 보기 바꾸기 안내, 없으면 결과 없음
        val none = clean.copy(total = 0)
        assertEquals(
            "관련 보도는 있지만 주요 보도 기준에 맞는 항목은 없습니다. 관련 보도 전체로 바꿔 보세요.",
            text(KeywordRules.searchStatus(none, 0, major)),
        )
        assertEquals("수집한 뉴스에서 일치하는 결과가 없습니다.", text(KeywordRules.searchStatus(none.copy(relatedCount = 0), 0, major)))
        assertEquals(
            "기간 주변 수집 실패(2026-11-19, 2026-11-20)로 일부 뉴스가 빠질 수 있습니다.",
            s[Str.KW_FAILED_COLLECTIONS, listOf("2026-11-19", "2026-11-20").joinToString(", ")],
        )
    }

    @Test
    fun limitsAreTheServerAndWebLimits() {
        assertEquals(2 to 40, KeywordRules.NAME_MIN to KeywordRules.NAME_MAX)
        assertEquals(3, KeywordRules.MAX_TERMS)
        assertEquals(5, KeywordRules.MAX_SAVED)
        assertEquals(listOf(7, 30), KeywordRules.POOL_DAYS)
        assertEquals(30, KeywordRules.DEFAULT_POOL_DAYS)
        assertEquals(listOf(7, 30, 90), KeywordPeriod.entries.map { it.days })
        assertEquals(listOf("desc", "asc"), KeywordOrder.entries.map { it.value })
        assertEquals(listOf("major", "all"), KeywordMode.entries.map { it.value })
        assertEquals(listOf("최근 7일", "최근 30일", "최근 90일"), KeywordPeriod.entries.map { s[it.label] })
        assertEquals(listOf("최신순", "오래된 순"), KeywordOrder.entries.map { s[it.label] })
        assertEquals(listOf("주요 보도", "관련 보도 전체"), KeywordMode.entries.map { s[it.label] })
    }
}
