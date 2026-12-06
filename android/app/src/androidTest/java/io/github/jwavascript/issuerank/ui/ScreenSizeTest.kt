package io.github.jwavascript.issuerank.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.DarkMode
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.jwavascript.issuerank.AppGraph
import io.github.jwavascript.issuerank.MainViewModel
import io.github.jwavascript.issuerank.data.AppRoutes
import io.github.jwavascript.issuerank.data.SectionKey
import io.github.jwavascript.issuerank.data.Str
import io.github.jwavascript.issuerank.data.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 검증 8(화면 크기 · 접근성, 계획 5절): 폰 360dp(ForcedSize) · 어둡게 · 글자 1.3배 → 가로 넘침 0(화면 노드가 모두 화면 폭 안 · 글 가로 넘침 0) ·
 * 이슈맵 세로 쌓기 · 목록 한 열 · 누를 곳 48dp 이상 + 서로 안 겹침(타일 · 블록 라벨은 데이터 크기라 뺌 — 노트 04) · 태블릿 753 · 1205 = 넓은 배치.
 * 앱 뿌리(IssueRankApp)를 시험 Activity에 덮어쓰기와 함께 그림(시험마다 setContent 한 번). 상세 창은 자기 창(기기 폭)에 그려져 그 창 폭 기준.
 * 지금은 컴파일만(C2).
 */
@RunWith(AndroidJUnit4::class)
class ScreenSizeTest {
    @get:Rule(order = 0)
    val server = FakeServerRule()

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val s get() = server.strings

    /** 마지막 [show]의 ForcedSize 폭(dp) — 48dp를 px로 바꿀 때 쓰는 그 화면 density를 구하는 데 씀([forcedDensity]) */
    private var forcedWidthDp = 0

    private fun show(width: Int, height: Int, dark: Boolean, fontScale: Float, path: String = AppRoutes.HOME): MainViewModel {
        forcedWidthDp = width
        val graph = AppGraph.get(compose.activity)
        val vm = MainViewModel(SavedStateHandle(), graph.api, graph.clock)
        compose.runOnUiThread { vm.start(path) }
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(width.dp, height.dp)) then
                    DeviceConfigurationOverride.DarkMode(dark) then
                    DeviceConfigurationOverride.FontScale(fontScale),
            ) { IssueRankApp(vm) }
        }
        return vm
    }

    private fun node(tag: String): SemanticsNode = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()

    /** container 아래 모든 노드(펼친 나무)가 container 폭 안 + 글 노드 가로 넘침 0 */
    private fun assertNoHorizontalOverflow(where: String, container: String = TestTags.APP) {
        val box = node(container).boundsInRoot
        val px = 0.5f
        val bad = mutableListOf<String>()
        for (n in node(container).descendantsAndSelf()) {
            val b = n.boundsInRoot
            if (b.width <= 0f) continue
            if (b.left < box.left - px || b.right > box.right + px) bad += "${n.tag() ?: n.id} $b"
            // 글 넘침 판정은 textWidthOverflow(AccountTestSupport) — didOverflowWidth는 Compose 1.12.1에서 "남는 여백"을 재는 식이라 못 씀
            n.textWidthOverflow()?.let { bad += "글 넘침 ${n.tag() ?: n.id} — $it" }
        }
        assertEquals(where, emptyList<String>(), bad)
    }

    /**
     * 화면(APP) 안 누를 곳(OnClick): 누름 칸(touchBounds — 작으면 Compose가 48dp로 넓힘) 48dp 이상, 그리고 넓힌 칸이 이웃 누를 곳의
     * 보이는 칸을 덮지 않음(= 48dp가 실제로 그 단추 몫). 화면 끝에 잘린 것 · 머리 밑에 붙은 섹션 탭 아래 가린 것 · 타일 · 블록 라벨(데이터 크기)은 뺌.
     * 48dp → px은 **이 화면의 density**([forcedDensity])로 바꾼다 — `compose.density`(기기 density)를 쓰면 ForcedSize가 density를 갈아 끼워 단위가 안 맞는다.
     */
    private fun assertTouchTargets(where: String) {
        val d = node(TestTags.APP).forcedDensity(forcedWidthDp)
        val min = 48f * d - 1f
        val tabs = compose.onAllNodesWithTag(TestTags.SECTION_TABS, useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()?.boundsInRoot
        val nodes = node(TestTags.APP).descendantsAndSelf()
            .filter { SemanticsActions.OnClick in it.config }
            .filter { n -> n.tag()?.let { it.startsWith(TestTags.TILE_PREFIX) || it.startsWith("map-label:") } != true }
            .filter { n -> n.boundsInRoot.let { it.width >= n.size.width - 1f && it.height >= n.size.height - 1f && it.width > 0f } } // 잘리지 않음
            .filter { n -> tabs == null || n.tag()?.startsWith("section-tab:") == true || !n.boundsInRoot.overlaps(tabs) }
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

    @Test
    fun phone360_dark_font13_map_isStackedWithoutOverflow() {
        show(360, 800, dark = true, fontScale = 1.3f)
        compose.waitForTiles(30)
        // 640 이하 = 섹션 블록 세로 쌓기(폭 전체 · 위에서 아래로)
        // boundsInRoot는 조상 clip(세로 스크롤 칸)에 맞춰 잘려서(localBoundingBoxOf clipBounds 기본값 true)
        // 화면 밖 블록이 Rect.Zero로 온다 → 쌓기는 잘리지 않는 positionInRoot · size로 잰다.
        val boxes = SectionKey.entries.map { key -> node(TestTags.mapBox(key)).let { Triple(it.positionInRoot.x, it.positionInRoot.y, it.size.width) } }
        assertTrue(
            "이슈맵 세로 쌓기(x, y, 폭): $boxes",
            boxes.zipWithNext().all { (a, b) -> b.second > a.second && b.first == a.first && b.third == a.third },
        )
        assertNoHorizontalOverflow("이슈맵")
        assertTouchTargets("이슈맵")
        // 어둡게 = 웹 dark bg 토큰(#121211)
        val pixel = compose.onNodeWithTag(TestTags.HEADER).captureToImage().asAndroidBitmap().getPixel(2, 2)
        assertEquals(0xFF121211.toInt(), pixel)
    }

    /**
     * C18 회귀: 점수 칸 "연관기사"(10sp)가 글자 배율이 커져도 잘리지 않는다 — 칸(44dp)이 배율만큼 커지므로.
     * 2.0배로 재는 까닭: 1.3배에서 잘리는지는 기기 글꼴 자폭에 걸려(태블릿 SM-T875N은 잘리고 폰 SM-S916N은 안 잘림) 기기마다 달라진다.
     * 2.0배면 어떤 글꼴이든 4자 × 20sp = 80dp > 44dp라 고치기 전에는 반드시 깨진다. 넘침은 이 라벨 노드만 본다(다른 칸은 위 시험들이 봄).
     */
    @Test
    fun scoreLabel_isNotClipped_atDoubleFontScale() {
        show(360, 800, dark = false, fontScale = 2f, path = AppRoutes.LIST)
        val ranking = FakeServer.ranking()
        compose.waitForTag(TestTags.card(ranking.issuesOf(SectionKey.POL).first().id))
        val labels = compose.onAllNodesWithText(s[Str.RELATED_ARTICLES], useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue("'연관기사' 노드가 없음 — 라벨이 사라졌는지 확인", labels.isNotEmpty())
        assertEquals("연관기사 잘림", emptyList<String>(), labels.mapNotNull { it.textWidthOverflow() })
        // 칸이 2배가 되는 가장 험한 배율이라, 라벨이 안 잘리는 대신 다른 것을 밀어내지 않았는지도 본다.
        assertNoHorizontalOverflow("목록 2.0배")
    }

    @Test
    fun phone360_dark_font13_list_isOneColumnWithoutOverflow() {
        show(360, 800, dark = true, fontScale = 1.3f, path = AppRoutes.LIST)
        val ranking = FakeServer.ranking()
        compose.waitForTag(TestTags.card(ranking.issuesOf(SectionKey.POL).first().id))
        val cards = ranking.issuesOf(SectionKey.POL).map { compose.onNodeWithTag(TestTags.card(it.id)).performScrollTo().fetchSemanticsNode().boundsInRoot }
        assertTrue(cards.all { it.left == cards[0].left && it.right == cards[0].right }) // 한 열
        assertNoHorizontalOverflow("목록 위")
        assertTouchTargets("목록 위")
        compose.onNodeWithTag(TestTags.card(ranking.issuesOf(SectionKey.IT).last().id)).performScrollTo()
        assertNoHorizontalOverflow("목록 끝")
        assertTouchTargets("목록 끝")
    }

    @Test
    fun phone360_dark_font13_detail_hasNoOverflow() {
        show(360, 800, dark = true, fontScale = 1.3f)
        compose.waitForTiles(30)
        compose.onNodeWithTag(TestTags.tile("${server.today}-eco-20")).performScrollTo().performClick() // 아주 긴 제목 · 긴 요약
        compose.waitForTag(TestTags.DETAIL)
        assertNoHorizontalOverflow("상세", container = TestTags.DETAIL)
    }

    @Test
    fun phone360_light_bookmarksAndOffline_haveNoOverflow() {
        val vm = show(360, 800, dark = false, fontScale = 1f)
        compose.waitForTiles(30)
        compose.onNodeWithTag(TestTags.TAB_BOOKMARKS).performClick()
        compose.waitForTag(TestTags.BOOKMARKS_LOGIN)
        assertNoHorizontalOverflow("북마크")
        assertTouchTargets("북마크")
        FakeServer.down()
        compose.runOnUiThread { vm.selectView(View.MAP); vm.prevDay() }
        compose.waitForTag(TestTags.OFFLINE)
        assertNoHorizontalOverflow("오프라인")
        assertTouchTargets("오프라인")
    }

    @Test
    fun tabletPortrait753_isTheWideLayout() = assertWide(753, 1205)

    @Test
    fun tabletLandscape1205_isTheWideLayout() = assertWide(1205, 753)

    private fun assertWide(width: Int, height: Int) {
        show(width, height, dark = false, fontScale = 1f)
        compose.waitForTiles(30)
        // 쌓기 판정과 같은 이유로 잘리지 않는 positionInRoot를 씀(boundsInRoot는 스크롤 칸에 잘림)
        val lefts = SectionKey.entries.map { node(TestTags.mapBox(it)).positionInRoot.x }
        assertTrue("$width: 블록이 나란히(쌓지 않음) — $lefts", lefts.distinct().size > 1)
        assertNoHorizontalOverflow("태블릿 $width")
        assertTouchTargets("태블릿 $width")
    }
}
