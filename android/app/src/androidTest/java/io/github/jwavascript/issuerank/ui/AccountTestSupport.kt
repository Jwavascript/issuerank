package io.github.jwavascript.issuerank.ui

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.style.TextOverflow
import io.github.jwavascript.issuerank.data.HttpRequest
import io.github.jwavascript.issuerank.data.Str
import io.github.jwavascript.issuerank.data.Strings
import io.github.jwavascript.issuerank.platform.UrlConnectionTransport
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals

/**
 * 계정 · 북마크 시험 도우미(A4): 가짜 서버(README 4 · 5절)로 앱 세션과 따로 계정 · 폴더 · 북마크를 만들고, Google 시험 토큰 · 세션 만료를 부름.
 * 비밀번호 = 시험용 가짜 값(test-only). 실제 Google · 운영 0.
 */
object FakeAccounts {
    const val PASSWORD = "test-only-password-1"
    private val transport = UrlConnectionTransport()

    /** POST /__test/google-id-token: 그 이메일 · nonce로 가짜 서버 키가 서명한 시험 ID 토큰(앱 걸이가 Credential Manager 대신 돌려줌) */
    fun googleToken(email: String, nonce: String): String =
        FakeServer.call("POST", "/__test/google-id-token", JSONObject().put("email", email).put("nonce", nonce).toString()).getString("idToken")

    /** POST /__test/expire-sessions: 모든 세션 만료 → 개인 API 401 */
    fun expireSessions() {
        FakeServer.call("POST", "/__test/expire-sessions")
    }

    /** 이메일 계정 가입(앱 쿠키와 따로) → 그 계정 세션 쿠키("이름=값" — 아래 씨앗 만들기에만) */
    fun signUp(name: String, email: String, password: String = PASSWORD): String {
        val r = send("POST", "/api/auth/sign-up/email", JSONObject().put("name", name).put("email", email).put("password", password), null)
        assertEquals("sign-up $email", 200, r.first)
        return r.second.first { it.startsWith("better-auth.session_token=") }.substringBefore(';')
    }

    /** 그 계정에 폴더 → id */
    fun createFolder(cookie: String, name: String): String {
        val r = send("POST", "/api/folders", JSONObject().put("name", name), cookie)
        assertEquals("folder $name", 201, r.first)
        return JSONObject(r.third).getString("id")
    }

    fun saveBookmark(cookie: String, issueId: String, folderId: String) {
        val r = send("POST", "/api/bookmarks", JSONObject().put("issueId", issueId).put("folderId", folderId), cookie)
        assertEquals("bookmark $issueId", 201, r.first)
    }

    /** (상태, Set-Cookie 줄들, 본문) */
    private fun send(method: String, path: String, body: JSONObject, cookie: String?): Triple<Int, List<String>, String> = runBlocking {
        val headers = buildList {
            add("Content-Type" to "application/json")
            add("Origin" to FakeServer.base)
            if (cookie != null) add("Cookie" to cookie)
        }
        val r = transport.execute(HttpRequest(method, FakeServer.base + path, headers, body.toString().toByteArray(), 5_000, 10_000))
        Triple(r.status, r.headerValues("set-cookie"), r.text)
    }
}

// ── 화면 도우미 ──

/** 로그인 창 열기 — 어느 폭에서나 되는 길(북마크 탭 "로그인"; 머리 계정 단추는 641 이상에서만) */
fun ComposeTestRule.openLoginFromBookmarks() {
    onNodeWithTag(TestTags.TAB_BOOKMARKS).performClick()
    waitForTag(TestTags.BOOKMARKS_LOGIN)
    onNodeWithTag(TestTags.BOOKMARKS_LOGIN).performClick()
    waitForTag(TestTags.AUTH_DIALOG)
}

/** 로그인 창 이메일 로그인 → "로그인했습니다" · 창 닫힘 */
fun ComposeTestRule.signInViaDialog(s: Strings, email: String, password: String = FakeAccounts.PASSWORD) {
    openLoginFromBookmarks()
    onNodeWithTag(TestTags.AUTH_EMAIL).performTextInput(email)
    onNodeWithTag(TestTags.AUTH_PASSWORD).performTextInput(password)
    onNodeWithTag(TestTags.AUTH_SUBMIT).performClick()
    waitForText(s[Str.TOAST_SIGNED_IN])
    waitForTagGone(TestTags.AUTH_DIALOG)
}

/** 로그인 창 회원가입(전환 → 이름 · 이메일 · 비밀번호) → "로그인했습니다" */
fun ComposeTestRule.signUpViaDialog(s: Strings, name: String, email: String, password: String = FakeAccounts.PASSWORD) {
    openLoginFromBookmarks()
    onNodeWithTag(TestTags.AUTH_SWITCH).performClick()
    waitForTag(TestTags.AUTH_NAME)
    onNodeWithTag(TestTags.AUTH_NAME).performTextInput(name)
    onNodeWithTag(TestTags.AUTH_EMAIL).performTextInput(email)
    onNodeWithTag(TestTags.AUTH_PASSWORD).performTextInput(password)
    onNodeWithTag(TestTags.AUTH_SUBMIT).performClick()
    waitForText(s[Str.TOAST_SIGNED_IN])
    waitForTagGone(TestTags.AUTH_DIALOG)
}

fun ComposeTestRule.exists(tag: String): Boolean = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

/** 로그아웃 단추: 640 이하 = 북마크 화면 "{이름} · 로그아웃", 넓으면 머리 계정 단추(같은 글 · 동작) */
fun ComposeTestRule.signOutTag(): String = if (exists(TestTags.BM_USER)) TestTags.BM_USER else TestTags.ACCOUNT

/**
 * 글 노드의 **보이는** 가로 넘침. 넘치면 사유 글, 아니면 null.
 *
 * `TextLayoutResult.didOverflowWidth`는 쓰면 안 된다 — Compose 1.12.1(BOM 2026.09.00)에서 그 값은
 * `size.width < multiParagraph.width`뿐이고(ui-text 1.12.1 `TextLayoutResult.getDidOverflowWidth`,
 * `MultiParagraph.width = Constraints.maxWidth`), 의미 나무가 주는 TextLayoutResult는
 * foundation 1.12.1 `ParagraphLayoutCache.slowCreateTextLayoutResultOrNull`이
 * **받은 제약의 maxWidth**로 문단을 다시 만들고 `size`에는 **실제로 쓴 폭**
 * (`constrain(ceil(min(maxIntrinsicWidth, paragraph.width)))`)을 넣어 만든다.
 * 그래서 글이 받은 폭보다 좁으면(= 자리가 남으면) 늘 true이고, 반대로 폭을 꽉 채워 잘린 글은 false다.
 * 넘침이 아니라 "남는 여백"을 재는 식이고 뜻이 거꾸로다.
 *
 * 대신 두 가지를 본다(둘 다 공개 API만 씀):
 * ① 어느 줄이든 줄 폭(getLineRight − getLineLeft — 가운데 맞춤에 안 흔들림)이 글 노드 폭보다 넓다 = 밖으로 삐져나와 잘림.
 * ② 폭이 모자라 글자가 잘려 사라졌는데 그게 `TextOverflow.Clip`이다 = 의도하지 않은 잘림
 *    (말줄임 `Ellipsis`는 앱이 웹과 같게 일부러 선언한 세 곳 — BookmarksSlot 102 · Header 203 · IssueMapView 190 — 이라 넘침으로 세지 않음).
 *
 * 뺀 것: 입력 칸(EditableText). 웹 `<input>`처럼 긴 값이 가로로 밀려 보이는 게 정상이라 여기서는 안 잼.
 *
 * ①의 여유 [LINE_WIDTH_SLACK_PX] = 1.5px: 노드 폭은 정수 px(`ceilToIntPx` → 정수 `Constraints.constrain`)인데
 * 줄 폭은 실수이고, 둘이 서로 다른 배치 패스에서 나온다(실제 배치 vs 의미 나무용으로 다시 만든 문단 —
 * 다시 만든 쪽은 받은 maxWidth로 배치해 줄바꿈 전 natural 폭을 돌려준다). 그래서 1px까지는 반올림 차이다
 * (실측: 태블릿 2건 · 폰 4건 모두 정확히 1.0px, density 0.894 · 1.33 · 2.125 · 2.8125에서 같음). 0.5px는 실수 잡음 몫.
 * 1.5px는 이 시험들에서 가장 낮은 강제 density(0.894)에서도 1.7dp 아래고, 앱에서 가장 작은 글자(10sp)의
 * 한 글자 폭(약 10dp)의 1/6도 안 되므로 **글자 한 자가 잘린 것은 절대 숨길 수 없다**.
 */
fun SemanticsNode.textWidthOverflow(): String? {
    if (SemanticsProperties.EditableText in config) return null
    val tl = textLayout() ?: return null
    val text = tl.layoutInput.text.text
    val quoted = "\"" + (if (text.length > 14) text.take(14) + "…" else text) + "\""
    val width = tl.size.width.toFloat()
    for (i in 0 until tl.lineCount) {
        val lineWidth = tl.getLineRight(i) - tl.getLineLeft(i)
        if (lineWidth > width + LINE_WIDTH_SLACK_PX) return "줄 $i 폭 $lineWidth > 노드 폭 $width $quoted"
    }
    val last = tl.lineCount - 1
    if (last >= 0 && tl.lineCount >= tl.layoutInput.maxLines && tl.layoutInput.overflow == TextOverflow.Clip) {
        if (tl.isLineEllipsized(last)) return "선언 없는 말줄임(Clip인데 잘림) $quoted"
        val shown = tl.getLineEnd(last, visibleEnd = true)
        val total = text.length
        if (shown < total) return "글자 잘림 $shown/$total(Clip) $quoted 폭 $width"
    }
    return null
}

/** [textWidthOverflow] ①의 반올림 여유(px) — 까닭은 위 KDoc */
const val LINE_WIDTH_SLACK_PX = 1.5f

/**
 * `DeviceConfigurationOverride.ForcedSize`가 이 화면에 실제로 쓴 density(= px ÷ dp).
 *
 * ForcedSize는 요청 크기를 기기 창에 **맞추려고 `LocalDensity`를 갈아 끼운다**(ui-test 1.12.1
 * `DeviceConfigurationOverride.ForcedSize` → `DensityForcedSize`: 받은 제약을 dp로 바꿔
 * `density × min(창 폭 / max(창 폭, 요청 폭), 창 높이 / max(창 높이, 요청 높이))`를 `coerceDensity`(= `floor(d×160)/160`)로
 * 깎아 `LocalDensity`로 제공). 요청이 창보다 크면 density가 **줄어든다**(요청이 창 안에 들어가면 1배 = 그대로).
 * 그래서 `compose.density`(= 시험 Activity의 기기 density)로 48dp를 px로 바꾸면 노드 bounds와 단위가 안 맞는다 —
 * 실측: 같은 48dp `brand`가 태블릿 세로 96px · 태블릿 가로 64px · 폰 세로 69px.
 * 뿌리 노드는 강제 크기를 그대로 채우므로 그 px 폭 ÷ 요청 dp 폭이 그 화면의 density다.
 */
fun SemanticsNode.forcedDensity(forcedWidthDp: Int): Float = size.width.toFloat() / forcedWidthDp

/** 실패 글용: 사각형 px + 그 화면 density로 바꾼 dp 크기(48dp 위반을 바로 읽히게) */
fun Rect.dpText(density: Float): String {
    fun dp(v: Float) = (v / density * 10f).toInt() / 10f
    return "$this = ${dp(width)}×${dp(height)}dp"
}

/** container 아래 모든 노드가 그 폭 안 + 글 가로 넘침 0(ScreenSizeTest와 같은 규칙) */
fun ComposeTestRule.assertNoHorizontalOverflowIn(where: String, container: String) {
    val root = onNodeWithTag(container, useUnmergedTree = true).fetchSemanticsNode()
    val box = root.boundsInRoot
    val bad = mutableListOf<String>()
    for (n in root.descendantsAndSelf()) {
        val b = n.boundsInRoot
        if (b.width <= 0f) continue
        if (b.left < box.left - 0.5f || b.right > box.right + 0.5f) bad += "${n.tag() ?: n.id} $b"
        n.textWidthOverflow()?.let { bad += "글 넘침 ${n.tag() ?: n.id} — $it" }
    }
    assertEquals(where, emptyList<String>(), bad)
}

/**
 * container 아래 누를 곳(OnClick): 누름 칸 48dp 이상 · 넓힌 칸이 이웃 누를 곳을 덮지 않음(ScreenSizeTest와 같은 규칙, 잘린 것 뺌).
 * 48dp → px은 **이 화면의 density**([forcedDensity])로 바꾼다 — `compose.density`(기기 density)로 바꾸면 ForcedSize가 density를 갈아 끼워 단위가 안 맞는다.
 */
fun ComposeTestRule.assertTouchTargetsIn(where: String, container: String, forcedWidthDp: Int) {
    val root = onNodeWithTag(container, useUnmergedTree = true).fetchSemanticsNode()
    val d = root.forcedDensity(forcedWidthDp)
    val min = 48f * d - 1f
    val nodes = root.descendantsAndSelf()
        .filter { SemanticsActions.OnClick in it.config }
        .filter { n -> n.boundsInRoot.let { it.width >= n.size.width - 1f && it.height >= n.size.height - 1f && it.width > 0f } }
    val small = nodes.filter { it.touchBoundsInRoot.width < min || it.touchBoundsInRoot.height < min }
        .map { "${it.tag() ?: it.id} ${it.touchBoundsInRoot.dpText(d)}" }
    assertEquals("$where 48dp 미만(density $d)", emptyList<String>(), small)
    val crowded = mutableListOf<String>()
    for (n in nodes.filter { it.boundsInRoot.width < min || it.boundsInRoot.height < min }) {
        for (m in nodes) {
            if (m === n) continue
            val o = n.touchBoundsInRoot.intersect(m.boundsInRoot)
            if (o.width > 1f && o.height > 1f) crowded += "${n.tag() ?: n.id} → ${m.tag() ?: m.id}"
        }
    }
    assertEquals("$where 넓힌 누름 칸이 이웃을 덮음", emptyList<String>(), crowded)
}
