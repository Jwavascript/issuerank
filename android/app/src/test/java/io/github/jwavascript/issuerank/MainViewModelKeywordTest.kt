package io.github.jwavascript.issuerank

import androidx.lifecycle.SavedStateHandle
import io.github.jwavascript.issuerank.data.FakeTransport
import io.github.jwavascript.issuerank.data.HttpRequest
import io.github.jwavascript.issuerank.data.HttpResponse
import io.github.jwavascript.issuerank.data.HttpTransport
import io.github.jwavascript.issuerank.data.IssueRankApi
import io.github.jwavascript.issuerank.data.KeywordMode
import io.github.jwavascript.issuerank.data.KeywordOrder
import io.github.jwavascript.issuerank.data.KeywordPeriod
import io.github.jwavascript.issuerank.data.MemorySessionStorage
import io.github.jwavascript.issuerank.data.Messages
import io.github.jwavascript.issuerank.data.Msg
import io.github.jwavascript.issuerank.data.SessionCookies
import io.github.jwavascript.issuerank.data.Str
import io.github.jwavascript.issuerank.data.TestFiles
import io.github.jwavascript.issuerank.data.View
import io.github.jwavascript.issuerank.data.XmlStrings
import io.github.jwavascript.issuerank.data.bodyJson
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 키워드 화면 동작(O16 검증표 줄 3 · 4 · AC-15-7 · 8) = 웹 keywords.js의 횟수 · 순서:
 * 탭에 처음 들어올 때만 풀 조회 · 기간 단추 재조회 · 늦게 온 앞 응답 버림 · 검색 · 더 보기 커서 · 실패 글,
 * 그리고 개인 쓰기(저장 · 알림 · 삭제)의 `personal()` 규칙(401 = 로그아웃 + "로그인이 필요합니다" · 계정 바뀜 = 비움).
 * 가짜 전송이라 네트워크 0. 시계 = 2026-12-07 12:00 KST.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelKeywordTest {
    private val dispatcher = StandardTestDispatcher()
    private val clock = TestFiles.clock("2026-12-07T03:00:00Z")
    private val base = "http://127.0.0.1:3100"
    private val s = XmlStrings
    private val ranking = TestFiles.fixture("rankings-d0.json")
    private val pool = TestFiles.fixture("keyword-pool.json")
    private val timeline = TestFiles.fixture("timeline.json")
    private val savedKeywords = TestFiles.fixture("keywords.json")
    private val email = "app.user@example.invalid"
    private val password = "test-only-password"
    private val session = "better-auth.session_token=test-only-session.sig; Max-Age=604800; Path=/; HttpOnly; SameSite=Lax"

    @Before
    fun setMain() = Dispatchers.setMain(dispatcher)

    @After
    fun resetMain() = Dispatchers.resetMain()

    /** 길 하나마다 응답을 정해 두는 가짜 서버(문 = 응답을 멈춰 두기 — 늦게 온 응답 시험) */
    private inner class Fake : HttpTransport {
        val requests = mutableListOf<HttpRequest>()
        val gates = mutableMapOf<String, CompletableDeferred<Unit>>()
        var poolResponse: (String) -> HttpResponse = { FakeTransport.json(200, pool) }
        var timelineResponse: (String) -> HttpResponse = { FakeTransport.json(200, timeline) }
        var keywordsResponse: () -> HttpResponse = { FakeTransport.json(200, savedKeywords) }
        var writeResponse: (HttpRequest) -> HttpResponse = { FakeTransport.json(201, savedOne()) }
        var user: String? = null

        override suspend fun execute(request: HttpRequest): HttpResponse {
            requests += request
            val path = request.url.removePrefix(base)
            gates[key(request)]?.await()
            return when {
                path == "/api/auth/get-session" -> FakeTransport.json(200, user?.let { """{"user":$it}""" } ?: "null")
                path == "/api/auth/sign-in/email" -> {
                    user = """{"id":"u1","name":"앱 사용자","email":"$email"}"""
                    FakeTransport.json(200, """{"user":$user,"token":"t"}""", "Set-Cookie" to session)
                }
                path == "/api/auth/sign-out" -> {
                    user = null
                    FakeTransport.json(200, """{"success":true}""", "Set-Cookie" to "better-auth.session_token=; Max-Age=0; Path=/")
                }
                path.startsWith("/api/rankings") -> FakeTransport.json(200, ranking)
                path == "/api/bookmarks" || path == "/api/folders" -> FakeTransport.json(200, "[]")
                path.startsWith("/api/keyword-pool") -> poolResponse(path)
                path.startsWith("/api/timeline") -> timelineResponse(path)
                path == "/api/keywords" && request.method == "GET" -> keywordsResponse()
                else -> writeResponse(request)
            }
        }

        fun key(r: HttpRequest) = "${r.method} ${r.url.removePrefix(base)}"
        fun paths(): List<String> = requests.map { key(it) }
        fun keywordPaths(): List<String> = paths().filter { it.contains("/api/keyword") || it.contains("/api/timeline") }
    }

    private fun savedOne(name: String = "집중호우", color: Int = 2, alerts: Boolean = false) =
        """{"id":"new-id","name":"$name","color":$color,"alerts":$alerts,"createdAt":"2026-12-07T09:00:00.000Z"}"""

    private fun vm(transport: HttpTransport): MainViewModel =
        MainViewModel(SavedStateHandle(), IssueRankApi({ base }, "1.0.0-test", transport, SessionCookies(MemorySessionStorage()), io = dispatcher), clock)

    private fun TestScope.notices(vm: MainViewModel): MutableList<Notice> =
        mutableListOf<Notice>().also { list -> backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.notices.toList(list) } }

    private fun TestScope.signIn(vm: MainViewModel) {
        vm.requestLogin(null)
        vm.setAuthEmail(email)
        vm.setAuthPassword(password)
        vm.submitAuth()
        advanceUntilIdle()
    }

    private fun MainViewModel.keywords() = state.value.keywords
    private fun MainViewModel.statusText() = keywords().status.joinToString(" ") { it.text(XmlStrings) }
    private fun MainViewModel.poolStatusText() = keywords().poolStatus.joinToString(" ") { it.text(XmlStrings) }

    @Test
    fun enteringTheTabLoadsThePoolOnce_andOnlyFromThatTab() = runTest(dispatcher) {
        val t = Fake()
        val vm = vm(t)
        vm.start(null); advanceUntilIdle()
        // 다른 탭만 보는 사람에게는 조회 0(웹 poolLoaded)
        vm.selectView(View.LIST); advanceUntilIdle()
        assertEquals(emptyList<String>(), t.keywordPaths())
        vm.selectView(View.KEYWORDS); advanceUntilIdle()
        assertEquals(listOf("GET /api/keyword-pool?days=30"), t.keywordPaths()) // 기본 30일 · 비로그인은 개인 조회 0
        assertEquals(3, vm.keywords().pool!!.items.size)
        assertEquals("최근 30일에 여러 날 랭킹에 오른 키워드 3개 · 마지막 갱신 12.7 오후 1:31", vm.poolStatusText())
        assertEquals(s[Str.KW_PROMPT], vm.statusText()) // "키워드를 고르거나 검색해 주세요"
        // 다른 탭에 갔다 와도 다시 부르지 않음
        vm.selectView(View.MAP); advanceUntilIdle()
        vm.selectView(View.KEYWORDS); advanceUntilIdle()
        assertEquals(1, t.keywordPaths().size)
        // 같은 기간 단추 = 조회 0, 7일 단추 = 1회
        vm.setPoolDays(30); advanceUntilIdle()
        assertEquals(1, t.keywordPaths().size)
        vm.setPoolDays(7); advanceUntilIdle()
        assertEquals(listOf("GET /api/keyword-pool?days=30", "GET /api/keyword-pool?days=7"), t.keywordPaths())
        assertEquals(7, vm.keywords().poolDays)
        // 서버가 받지 않는 기간은 요청하지 않음
        vm.setPoolDays(90); advanceUntilIdle()
        assertEquals(2, t.keywordPaths().size)
    }

    @Test
    fun theKeywordHashAndTheRestoredTabBothCountAsEntering() = runTest(dispatcher) {
        // 위젯 · 바로가기 경로 /#keywords(웹 해시와 같은 글자)
        val t = Fake()
        val vm = vm(t)
        vm.start("/#keywords"); advanceUntilIdle()
        assertEquals(View.KEYWORDS, vm.state.value.view)
        assertEquals(listOf("GET /api/keyword-pool?days=30"), t.keywordPaths())
        // 프로세스가 죽었다 살아난 경우(저장된 탭만 되살아나고 setView는 거치지 않음)
        val t2 = Fake()
        val vm2 = MainViewModel(
            SavedStateHandle(mapOf(MainViewModel.KEY_VIEW to View.KEYWORDS.hash)),
            IssueRankApi({ base }, "1.0.0-test", t2, SessionCookies(MemorySessionStorage()), io = dispatcher),
            clock,
        )
        vm2.start(null); advanceUntilIdle()
        assertEquals(View.KEYWORDS, vm2.state.value.view)
        assertEquals(listOf("GET /api/keyword-pool?days=30"), t2.keywordPaths())
        assertEquals(s[Str.KW_PROMPT], vm2.statusText())
    }

    @Test
    fun aLatePoolAnswerFromTheOldPeriodIsDropped_andFailuresShowTheWebText() = runTest(dispatcher) {
        val t = Fake()
        val gate = CompletableDeferred<Unit>().also { t.gates["GET /api/keyword-pool?days=30"] = it }
        t.poolResponse = { path ->
            if (path.endsWith("7")) FakeTransport.json(200, pool.replace("\"days\": 30,", "\"days\": 7,")) else FakeTransport.json(200, pool)
        }
        val vm = vm(t)
        vm.start(null); advanceUntilIdle()
        vm.selectView(View.KEYWORDS); advanceUntilIdle() // 30일 = 문에 걸려 멈춤
        assertEquals(s[Str.KW_POOL_LOADING], vm.poolStatusText())
        vm.setPoolDays(7); advanceUntilIdle() // 7일 = 바로 옴
        assertEquals(7, vm.keywords().pool!!.days)
        gate.complete(Unit); advanceUntilIdle() // 늦게 온 30일 응답은 버린다
        assertEquals(7, vm.keywords().pool!!.days)
        // 실패: 서버 글 + "기간 단추로 다시 시도해 주세요." · 목록 비움
        t.poolResponse = { FakeTransport.json(500, """{"message":"키워드를 집계하지 못했습니다"}""") }
        vm.setPoolDays(30); advanceUntilIdle()
        assertNull(vm.keywords().pool)
        assertTrue(vm.keywords().poolError)
        assertEquals("키워드를 집계하지 못했습니다 기간 단추로 다시 시도해 주세요.", vm.poolStatusText())
        // 본문에 글이 없으면 웹 문구
        t.poolResponse = { FakeTransport.json(500, "{}") }
        vm.setPoolDays(7); advanceUntilIdle()
        assertEquals("키워드를 불러오지 못했습니다 기간 단추로 다시 시도해 주세요.", vm.poolStatusText())
    }

    @Test
    fun addingKeywordsSearches_andTheLimitsAreTheWebOnes() = runTest(dispatcher) {
        val t = Fake()
        val vm = vm(t)
        vm.start(null); advanceUntilIdle()
        vm.selectView(View.KEYWORDS); advanceUntilIdle()
        // 입력 → "키워드 추가"(입력 칸은 늘 비움)
        vm.setKeywordInput("반도체 수출")
        vm.submitKeyword(); advanceUntilIdle()
        assertEquals("", vm.keywords().input)
        assertEquals(listOf("반도체 수출"), vm.keywords().terms)
        assertEquals(
            "GET /api/timeline?q=%EB%B0%98%EB%8F%84%EC%B2%B4%20%EC%88%98%EC%B6%9C&from=2026-11-08&to=2026-12-07&order=desc&mode=major",
            t.paths().last { it.contains("/api/timeline") },
        )
        assertEquals(listOf("ev-1", "ev-2"), vm.keywords().items.map { it.id })
        assertEquals("주요 기준에 따른 24건 중 2건 표시 기간 주변 수집 실패(2026-11-19)로 일부 뉴스가 빠질 수 있습니다.", vm.statusText())
        assertEquals("저장된 보도 2026-10-07 ~ 2026-12-07 · 마지막 갱신 12.7 오후 1:31", vm.keywords().coverage.joinToString(" ") { it.text(s) })
        // 2자 미만 · 중복 · 네 번째 = 요청 0 · 웹 글
        val sent = t.paths().count { it.contains("/api/timeline") }
        vm.setKeywordInput("가")
        vm.submitKeyword(); advanceUntilIdle()
        assertEquals(s[Str.KW_NAME_RULE], vm.statusText())
        assertTrue(vm.keywords().statusError)
        vm.setKeywordInput("반도체  수출")
        vm.submitKeyword(); advanceUntilIdle()
        assertEquals(s[Str.KW_DUPLICATE], vm.statusText())
        assertFalse(vm.keywords().statusError) // 중복은 오류 색이 아님(웹 status(…) 기본값)
        vm.toggleKeyword("국회 본회의"); advanceUntilIdle()
        vm.toggleKeyword("집중호우"); advanceUntilIdle()
        vm.toggleKeyword("태풍"); advanceUntilIdle()
        assertEquals(s[Str.KW_MAX_TERMS], vm.statusText())
        assertEquals(listOf("반도체 수출", "국회 본회의", "집중호우"), vm.keywords().terms)
        assertEquals(sent + 2, t.paths().count { it.contains("/api/timeline") }) // 넣은 두 개만 검색
        assertEquals(3, t.paths().last { it.contains("/api/timeline") }.split("q=").size - 1)
        // 칩을 다시 누르면 비교에서 빠지고 다시 검색
        vm.toggleKeyword("국회  본회의"); advanceUntilIdle()
        assertEquals(listOf("반도체 수출", "집중호우"), vm.keywords().terms)
        // 모두 빼면 요청 없이 안내만
        vm.removeKeyword("반도체 수출"); vm.removeKeyword("집중호우"); advanceUntilIdle()
        val last = t.paths().count { it.contains("/api/timeline") }
        vm.runKeywordSearch(); advanceUntilIdle()
        assertEquals(s[Str.KW_NEED_TERMS], vm.statusText())
        assertEquals(last, t.paths().count { it.contains("/api/timeline") })
        assertFalse(vm.keywords().searching) // 키워드를 다 빼면 '찾는 중'도 끝난다
        assertEquals(emptyList<Notice>(), notices(vm)) // 키워드 화면은 토스트가 아니라 상태 줄
    }

    @Test
    fun filtersAndMoreUseTheSameQueryWithACursor() = runTest(dispatcher) {
        val t = Fake()
        val vm = vm(t)
        vm.start(null); advanceUntilIdle()
        vm.selectView(View.KEYWORDS); advanceUntilIdle()
        vm.toggleKeyword("반도체 수출"); advanceUntilIdle()
        vm.setKeywordPeriod(KeywordPeriod.QUARTER); advanceUntilIdle()
        vm.setKeywordOrder(KeywordOrder.ASC); advanceUntilIdle()
        vm.setKeywordMode(KeywordMode.ALL); advanceUntilIdle()
        assertEquals(
            "GET /api/timeline?q=%EB%B0%98%EB%8F%84%EC%B2%B4%20%EC%88%98%EC%B6%9C&from=2026-09-09&to=2026-12-07&order=asc&mode=all",
            t.paths().last(),
        )
        // 같은 값을 다시 고르면 요청 0
        val sent = t.paths().size
        vm.setKeywordPeriod(KeywordPeriod.QUARTER)
        vm.setKeywordOrder(KeywordOrder.ASC)
        vm.setKeywordMode(KeywordMode.ALL)
        advanceUntilIdle()
        assertEquals(sent, t.paths().size)
        // 더 보기 = 같은 조건 + 커서, 결과는 id로 합침(같은 id는 뒤에 온 것)
        assertTrue(vm.keywords().hasMore)
        t.timelineResponse = {
            FakeTransport.json(
                200,
                timeline.replace("\"title\": \"국회 본회의 예산안 처리\"", "\"title\": \"고친 제목\"")
                    .replace("\"nextCursor\": \"2026-12-01T05:10:00.000Z|ev-2\"", "\"nextCursor\": null"),
            )
        }
        vm.loadMoreKeywordNews(); advanceUntilIdle()
        assertEquals("$sent", "${t.paths().size - 1}")
        assertTrue(t.paths().last().endsWith("&cursor=2026-12-01T05%3A10%3A00.000Z%7Cev-2"))
        assertEquals(listOf("ev-1", "ev-2"), vm.keywords().items.map { it.id })
        assertEquals("고친 제목", vm.keywords().items.last().title)
        assertFalse(vm.keywords().hasMore)
        // 커서가 없으면 더 보기는 요청하지 않음
        val after = t.paths().size
        vm.loadMoreKeywordNews(); advanceUntilIdle()
        assertEquals(after, t.paths().size)
        // 검색 실패 = 서버 글 + "검색 버튼으로 다시 시도해 주세요."
        t.timelineResponse = { FakeTransport.json(400, """{"message":"기간은 90일까지 가능합니다"}""") }
        vm.runKeywordSearch(); advanceUntilIdle()
        assertEquals("기간은 90일까지 가능합니다 검색 버튼으로 다시 시도해 주세요.", vm.statusText())
        assertTrue(vm.keywords().statusError)
        assertFalse(vm.keywords().searching)
    }

    @Test
    fun savingNeedsLogin_thenTheListIsReloaded_andServerMessagesPassThrough() = runTest(dispatcher) {
        val t = Fake()
        val vm = vm(t)
        val notices = notices(vm)
        vm.start(null); advanceUntilIdle()
        vm.selectView(View.KEYWORDS); advanceUntilIdle()
        vm.toggleKeyword("집중호우"); advanceUntilIdle()
        // 비로그인 저장 = 로그인 창(웹 openAuth) · 요청 0
        val before = t.paths().size
        vm.saveSelectedKeywords(); advanceUntilIdle()
        assertTrue(vm.state.value.auth.open)
        assertEquals(before, t.paths().size)
        vm.closeAuth()
        signIn(vm)
        assertEquals("앱 사용자", vm.state.value.user!!.name)
        // 로그인하면 그 화면에서 저장 목록을 받는다(다른 탭이면 받지 않음 — 위 시험)
        assertEquals(listOf("GET /api/keywords"), t.paths().filter { it == "GET /api/keywords" })
        assertEquals(listOf("반도체 수출", "국회 본회의"), vm.keywords().saved.map { it.name })
        assertEquals(0, vm.keywords().colorOf("반도체  수출")) // 저장 색 0~4
        assertNull(vm.keywords().colorOf("집중호우"))
        // 저장: 아직 저장하지 않은 것만 POST → 목록 다시 받기 → 웹 글
        t.keywordsResponse = { FakeTransport.json(200, savedKeywords.trim().removeSuffix("]").trimEnd() + ", ${savedOne()}]") }
        vm.saveSelectedKeywords(); advanceUntilIdle()
        assertEquals(
            listOf("POST /api/keywords", "GET /api/keywords"),
            t.paths().takeLast(2),
        )
        assertEquals("집중호우", t.requests.last { it.method == "POST" && it.url.endsWith("/api/keywords") }.bodyJson().getString("name"))
        assertEquals(s[Str.KW_SAVE_DONE], vm.statusText())
        assertEquals(3, vm.keywords().saved.size)
        assertEquals(2, vm.keywords().colorOf("집중호우"))
        // 이미 저장한 것만 고른 상태 = 요청 0 · 웹 글
        val sent = t.paths().size
        vm.saveSelectedKeywords(); advanceUntilIdle()
        assertEquals(s[Str.KW_ALREADY_SAVED], vm.statusText())
        assertEquals(sent, t.paths().size)
        vm.removeKeyword("집중호우"); advanceUntilIdle()
        vm.saveSelectedKeywords(); advanceUntilIdle()
        assertEquals(s[Str.KW_ADD_FIRST], vm.statusText())
        // 서버 409(중복 · 5개 상한)는 서버 글 그대로
        t.writeResponse = { FakeTransport.json(409, """{"message":"관심 키워드는 최대 5개까지 저장할 수 있습니다"}""") }
        vm.toggleKeyword("태풍"); advanceUntilIdle()
        vm.saveSelectedKeywords(); advanceUntilIdle()
        assertEquals("관심 키워드는 최대 5개까지 저장할 수 있습니다", vm.statusText())
        assertTrue(vm.keywords().statusError)
        // 키워드 화면의 실패는 토스트가 아니라 상태 줄(로그인 토스트 하나만 있었다)
        assertEquals(listOf(Messages.signedIn), notices.map { it.toast })
    }

    @Test
    fun alertToggleAndDeleteFollowThePersonalRules() = runTest(dispatcher) {
        val t = Fake()
        val vm = vm(t)
        val notices = notices(vm)
        vm.start(null); advanceUntilIdle()
        signIn(vm)
        vm.selectView(View.KEYWORDS); advanceUntilIdle()
        val first = vm.keywords().saved.first()
        // 아침 알림 끄기(PATCH + Origin) → 목록 다시 받기 → 웹 글
        t.writeResponse = { FakeTransport.json(200, savedOne(alerts = false)) }
        vm.setKeywordAlert(first.id, false); advanceUntilIdle()
        val patch = t.requests.last { it.method == "PATCH" }
        assertEquals("$base/api/keywords/${first.id}", patch.url)
        assertEquals(base, patch.header("Origin"))
        assertEquals(false, patch.bodyJson().getBoolean("alerts"))
        assertEquals(s[Str.KW_ALERTS_OFF], vm.statusText())
        assertEquals(listOf("PATCH /api/keywords/${first.id}", "GET /api/keywords"), t.paths().takeLast(2))
        // 켜기
        t.writeResponse = { FakeTransport.json(200, savedOne(alerts = true)) }
        vm.setKeywordAlert(first.id, true); advanceUntilIdle()
        assertEquals(s[Str.KW_ALERTS_ON], vm.statusText())
        // 삭제(204 · 본문 없음)
        t.writeResponse = { FakeTransport.empty(204) }
        vm.deleteSavedKeyword(first.id); advanceUntilIdle()
        assertEquals(listOf("DELETE /api/keywords/${first.id}", "GET /api/keywords"), t.paths().takeLast(2))
        assertEquals(s[Str.KW_DELETED], vm.statusText())
        // 실패(본문 글 없음) = 웹 문구
        t.writeResponse = { FakeTransport.json(500, "{}") }
        vm.deleteSavedKeyword(first.id); advanceUntilIdle()
        assertEquals(s[Str.KW_MUTATE_FAIL], vm.statusText())
        assertTrue(vm.keywords().statusError)
        // 401 = 로그아웃 + "로그인이 필요합니다"(단추 = 로그인) · 저장 목록 비움
        t.writeResponse = { FakeTransport.json(401, """{"message":"로그인이 필요합니다"}""") }
        vm.deleteSavedKeyword(first.id); advanceUntilIdle()
        assertNull(vm.state.value.user)
        assertEquals(emptyList<Any>(), vm.keywords().saved)
        assertEquals(Messages.loginRequired, notices.last().toast) // 로그인 토스트 뒤의 마지막 하나
        assertEquals(Str.LOGIN, notices.last().toast.action)
    }

    @Test
    fun switchingAccountClearsTheComparisonButKeepsThePool() = runTest(dispatcher) {
        val t = Fake()
        val vm = vm(t)
        vm.start(null); advanceUntilIdle()
        signIn(vm)
        vm.selectView(View.KEYWORDS); advanceUntilIdle()
        vm.toggleKeyword("반도체 수출"); advanceUntilIdle()
        assertEquals(2, vm.keywords().items.size)
        assertEquals(2, vm.keywords().saved.size)
        val polls = t.paths().count { it.startsWith("GET /api/keyword-pool") }
        vm.signOut(); advanceUntilIdle()
        // 웹 refreshUser: 고른 키워드 · 결과 · 커서 · 저장 범위를 비우고 안내만
        assertEquals(emptyList<String>(), vm.keywords().terms)
        assertEquals(0, vm.keywords().items.size)
        assertNull(vm.keywords().cursor)
        assertEquals(emptyList<Msg>(), vm.keywords().coverage)
        assertEquals(s[Str.KW_NEED_TERMS], vm.statusText())
        assertEquals(emptyList<Any>(), vm.keywords().saved)
        // 풀은 계정과 무관하므로 그대로(다시 부르지 않음)
        assertEquals(3, vm.keywords().pool!!.items.size)
        assertEquals(polls, t.paths().count { it.startsWith("GET /api/keyword-pool") })
        // 다시 로그인하면 그 계정의 저장 목록을 받는다
        signIn(vm); advanceUntilIdle()
        assertEquals(2, vm.keywords().saved.size)
        assertEquals(2, t.paths().count { it == "GET /api/keywords" })
    }
}
