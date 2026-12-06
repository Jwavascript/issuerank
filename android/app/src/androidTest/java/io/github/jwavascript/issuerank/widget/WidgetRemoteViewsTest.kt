package io.github.jwavascript.issuerank.widget

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Parcel
import android.text.Spanned
import android.text.style.TypefaceSpan
import android.view.View
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jwavascript.issuerank.DebugWidgetStates
import io.github.jwavascript.issuerank.DebugWidgetStates.State
import io.github.jwavascript.issuerank.R
import io.github.jwavascript.issuerank.data.KstDate
import io.github.jwavascript.issuerank.data.SectionKey
import io.github.jwavascript.issuerank.data.WidgetRules
import io.github.jwavascript.issuerank.ui.Contrast
import io.github.jwavascript.issuerank.widget.WidgetRender.assertInside
import io.github.jwavascript.issuerank.widget.WidgetRender.glyphBottom
import io.github.jwavascript.issuerank.widget.WidgetRender.glyphTop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock

/**
 * 검증 11(위젯 미리보기 · 누르기, AC-15-4 · AC-11-1~4) · 검증 8 위젯 줄: 위젯 RemoteViews를 시험 문맥에서 apply.
 * 높이 66 · 117 · 150 · 220 · 300 × ok30 · ok3 · cache · fail × 밝게/어둡게: 보이는 줄 수 = 식 · 제목 글자만 · 한 줄 "…" · 하단 = updatedLabel ·
 * fail 문구 · 넘침 0 · 색 = 웹 토큰(4.5 이상), 글자 배율 0.85 · 1.15 · 1.3 · 2, Android 12+ 높이별 묶음을 위젯 틀(AppWidgetHostView)이 고른 줄 수.
 * 서버 0(누르기 · 데이터는 WidgetClickTest · WidgetDataTest — 가짜 서버). 지금은 컴파일만(C2 — "사용자 결정 11-02: 기기 시험은 나중에 · 에뮬레이터 불가").
 */
@RunWith(AndroidJUnit4::class)
class WidgetRemoteViewsTest {
    private val today = KstDate.today(Clock.systemUTC())
    private val heights = listOf(66, 117, 150, 220, 300)
    private val states = listOf(State.OK30, State.OK3, State.CACHE, State.FAIL)

    private fun checkDrawn(at: String, state: State, heightDp: Int, fontScale: Float, r: WidgetRender.Rendered) {
        val view = DebugWidgetStates.view(state, today)!!
        val widget = view.widget
        if (widget == null) {
            assertEquals(at, 0, r.rows.size)
            assertEquals(at, View.VISIBLE, r.fail.visibility)
            assertEquals(at, "불러오지 못했습니다", r.fail.text.toString())
            assertEquals(at, r.context.getString(R.string.widget_fail), r.fail.text.toString())
            assertEquals(at, View.GONE, r.foot.visibility)
            assertInside("$at 실패 안내", r, r.fail)
            return
        }
        val n = WidgetSizes.visibleRows(heightDp.toDouble(), fontScale.toDouble(), widget.items.size)
        assertEquals("$at 줄 수", n, r.rows.size)
        assertEquals("$at 줄 수 = 식(항목 수까지)", minOf(WidgetRules.rows(heightDp.toDouble(), fontScale.toDouble()), widget.items.size), n)
        r.rows.forEachIndexed { i, tv ->
            // 글자는 그대로(C20의 점 · 글꼴은 글자를 더하거나 빼지 않는다 — 숫자 · 섹션 이름 0은 그대로)
            assertEquals("$at 줄 ${i + 1} = 제목만(숫자 · 섹션 이름 0)", widget.items[i].title, tv.text.toString())
            assertEquals("$at 줄 ${i + 1} 13sp", WidgetRender.sp(r.context, 13f), tv.textSize, 0.5f)
            assertDot("$at 줄 ${i + 1}", r, tv, widget.items[i].section)
            assertInside("$at 줄 ${i + 1}", r, tv)
        }
        assertEquals("$at 하단 10sp", WidgetRender.sp(r.context, 10f), r.foot.textSize, 0.5f)
        // 아주 긴 제목(경제 1위 100자) = 한 줄 + 끝 "…"
        if (state != State.CACHE) assertTrue("$at 긴 제목 줄임", r.rows[0].layout.getEllipsisCount(0) > 0)
        assertEquals(at, View.GONE, r.fail.visibility)
        assertEquals(at, View.VISIBLE, r.foot.visibility)
        // 하단(C20): 보여 주는 날짜가 KST 오늘이면 updatedLabel 그대로, 아니면 "지난 자료 · "를 앞에 붙여 오래된 것을 말한다.
        // State.CACHE가 어제 날짜라 이 갈래를 늘 지난다(DebugWidgetStates 35 — KstDate.addDays(today, -1)).
        val stale = WidgetRules.isStale(widget, today)
        assertEquals("$at 지난 자료 판정", state == State.CACHE, stale)
        val wantFoot = if (stale) r.context.getString(R.string.widget_stale, widget.updatedLabel) else widget.updatedLabel
        assertEquals("$at 하단", wantFoot, r.foot.text.toString())
        assertTrue("$at 하단에 updatedLabel이 그대로 있음", widget.updatedLabel in r.foot.text.toString())
        assertInside("$at 하단", r, r.foot)
        assertTrue("$at 줄 · 하단 겹침", glyphBottom(r.rows.last()) <= glyphTop(r.foot))
    }

    /**
     * 줄 앞 섹션 점(C20): 그려진 점의 **색**이 그 섹션의 `@color/w_dot_*`를 이 문맥(밝게/어둡게)에서 푼 값과 같은지 본다.
     * 색까지 보는 까닭 = 점이 제대로 붙었는지뿐 아니라 **다크에서 values-night이 풀렸는지**도 이 한 번에 확인되기 때문.
     * 섹션을 모르는 줄은 점이 없어야 한다(없는 섹션에 아무 색이나 찍히면 거짓말이 된다).
     */
    private fun assertDot(at: String, r: WidgetRender.Rendered, tv: TextView, section: SectionKey?) {
        val dot = tv.compoundDrawablesRelative[0]
        if (section == null) {
            assertEquals("$at 섹션을 모르는 줄에 점이 붙음", null, dot)
            return
        }
        assertTrue("$at 점 없음", dot is GradientDrawable)
        val id = r.context.resources.getIdentifier("w_dot_${section.key}", "color", r.context.packageName)
        assertTrue("$at @color/w_dot_${section.key} 없음", id != 0)
        assertEquals("$at 점 색", r.context.getColor(id), (dot as GradientDrawable).color!!.defaultColor)
        val size = r.context.resources.getDimensionPixelSize(R.dimen.widget_dot)
        assertEquals("$at 점 지름", size, dot.intrinsicWidth)
        assertEquals("$at 점 지름", size, dot.intrinsicHeight)
    }

    /**
     * C20의 꾸밈이 **런처로 건너가도 살아남는지**. 시험이 `rv.apply`를 같은 프로세스에서 부르면 Parcel을 거치지 않아
     * 실제 런처에서만 깨지는 함정을 놓칠 수 있다(제목의 Span은 ParcelableSpan이어야 하고, compound drawable은 id로 건너가야 함).
     * 그래서 여기서는 일부러 Parcel에 썼다 다시 읽은 RemoteViews를 그린다.
     */
    @Test
    fun sectionDotsAndTitleTypeface_surviveParceling() {
        for (dark in listOf(false, true)) {
            val view = DebugWidgetStates.view(State.OK30, today)!!
            val ctx = WidgetRender.context(dark, 1f)
            val rv = WidgetViews.forRows(ctx, 0, view, 4, 1.0)
            val parcel = Parcel.obtain()
            val back = try {
                rv.writeToParcel(parcel, 0)
                parcel.setDataPosition(0)
                RemoteViews.CREATOR.createFromParcel(parcel)
            } finally {
                parcel.recycle()
            }
            val r = WidgetRender.place(ctx, back, 150)
            val mode = if (dark) "어둡게" else "밝게"
            assertEquals("$mode 줄 수", 4, r.rows.size)
            r.rows.forEachIndexed { i, tv ->
                assertDot("$mode(Parcel) 줄 ${i + 1}", r, tv, view.widget!!.items[i].section)
            }
            // 첫 줄은 " · "가 들어간 긴 제목(DebugWidgetStates TODAY 1번) → 첫 " · "부터 끝까지 글꼴이 갈린다
            val title = view.widget!!.items[0].title
            val at = title.indexOf(WidgetViews.ENUM_SEPARATOR)
            assertTrue("붙임표가 있는 제목이어야 이 시험이 뜻이 있음", at > 0)
            val text = r.rows[0].text
            assertTrue("$mode 제목이 Spanned로 건너오지 않음", text is Spanned)
            val spans = (text as Spanned).getSpans(0, text.length, TypefaceSpan::class.java)
            assertEquals("$mode 글꼴 꾸밈 수", 1, spans.size)
            assertEquals("$mode 글꼴이 갈리는 자리", at, text.getSpanStart(spans[0]))
            assertEquals("$mode 글꼴 꾸밈 끝", text.length, text.getSpanEnd(spans[0]))
            assertEquals("$mode 뒤쪽 글꼴", "sans-serif", spans[0].family)
            // 두 번째 줄은 " · "가 없는 제목 → 아무것도 하지 않는다
            assertTrue("붙임표 없는 제목이어야 함", WidgetViews.ENUM_SEPARATOR !in view.widget!!.items[1].title)
            val plain = r.rows[1].text
            assertEquals("$mode 붙임표 없는 제목에 꾸밈", 0, (plain as? Spanned)?.getSpans(0, plain.length, TypefaceSpan::class.java)?.size ?: 0)
        }
    }

    @Test
    fun everyHeightStateAndMode_rowsAreTheFormula_titlesOnly_footIsUpdatedLabel_noOverflow() {
        for (h in heights) for (state in states) for (dark in listOf(false, true)) {
            val r = WidgetRender.render(DebugWidgetStates.view(state, today)!!, h, dark)
            checkDrawn("h=$h $state ${if (dark) "어둡게" else "밝게"}", state, h, 1f, r)
        }
    }

    @Test
    fun fontScales_rowsFollowTheFormula_withoutOverflow() {
        // 식이 1줄을 억지로 넣는 높이(h < 24 + 42f)는 빼고(위젯이 그만큼 낮으면 하단이 잘림 — 식 그대로)
        for (f in listOf(0.85f, 1.15f, 1.3f, 2f)) for (h in heights) {
            if (h < WidgetSizes.minHeightFor(1, f.toDouble())) continue
            for (state in listOf(State.OK30, State.FAIL)) {
                val r = WidgetRender.render(DebugWidgetStates.view(state, today)!!, h, dark = false, fontScale = f)
                checkDrawn("f=$f h=$h $state", state, h, f, r)
            }
        }
    }

    @Test
    fun colorsAreTheWebTokens_inBothModes_andTextIsAtLeast45() {
        for (dark in listOf(false, true)) {
            val r = WidgetRender.render(DebugWidgetStates.view(State.OK30, today)!!, 150, dark)
            val surface = (r.root.background as GradientDrawable).color!!.defaultColor
            val text = r.rows[0].currentTextColor
            val muted = r.foot.currentTextColor
            val want = if (dark) listOf(0xFF1A1A19, 0xFFECEBE8, 0xFF9B978F) else listOf(0xFFFFFFFF, 0xFF161616, 0xFF6F6B65)
            assertEquals("밝게/어둡게=$dark 바탕 · 제목 · 하단", want.map { it.toInt() }, listOf(surface, text, muted))
            assertTrue(Contrast.ratio(text, surface) >= Contrast.TEXT_MIN)
            assertTrue(Contrast.ratio(muted, surface) >= Contrast.TEXT_MIN)
            val failText = WidgetRender.render(DebugWidgetStates.view(State.FAIL, today)!!, 150, dark).fail.currentTextColor
            assertEquals(text, failText)
        }
    }

    @Test
    fun android12_sizedViews_hostPicksTheFormulaRows_smallestIsOneRow() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        val ctx = WidgetRender.context(dark = false, fontScale = 1f)
        val view = DebugWidgetStates.view(State.OK30, today)!!
        val info = AppWidgetManager.getInstance(ctx).getInstalledProvidersForPackage(ctx.packageName, null)
            .single { it.provider == ComponentName(ctx, IssueRankWidget::class.java) }
        // 크기를 모르는 곳(apply만) = 넓이가 가장 작은 칸 = 1줄
        val plain = WidgetRender.place(ctx, WidgetViews.forWidget(ctx, 0, view, 1.0, WidgetSizes.DEFAULT_HEIGHT_DP), 300)
        assertEquals(1, plain.rows.size)
        // 위젯 틀(런처가 쓰는 AppWidgetHostView): 놓인 높이로 고름 → 줄 수 = 식
        for (h in heights + listOf(86, 87, 88, 262, 263, 264)) {
            var rows = -1
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val host = AppWidgetHostView(ctx)
                host.setAppWidget(0, info)
                host.setPadding(0, 0, 0, 0)
                host.updateAppWidget(WidgetViews.forWidget(ctx, 0, view, 1.0, WidgetSizes.DEFAULT_HEIGHT_DP))
                WidgetRender.layout(host, ctx, WidgetRender.WIDTH_DP, h)
                rows = WidgetViews.ROW_IDS.count { host.findViewById<TextView>(it)?.visibility == View.VISIBLE }
            }
            // 틀(AppWidgetHostView · RemoteViews(Map))은 지금 크기를 **정수 dp로 반올림해** 묶음을 고르고 1dp 안짝은 들어가는 것으로 본다.
            // 그래서 h = 묶음 경계 − 1(87 · 263)에서는 식보다 한 줄 많은 묶음을 고를 수 있다(기기 2026-11-04: h=87 → 2줄).
            // 그 밖의 높이에서는 두 값이 같아 이 단정은 한 값으로 좁혀진다. 앱 쪽 대안(묶음 키를 1dp 올림)은 코디네이터 승인이 필요 — 보고서 참고.
            // 86 · 262는 허용 오차를 **아래로 못 박으려고** 넣었다(C17 보강): 두 값이 모두 1 · 9라 한 값으로 좁혀지므로,
            // 틀이 1dp보다 너그러우면(2dp) 여기서 깨진다. 틀 규칙은 AOSP 안이라 소스로 못 보고 이렇게 재는 수밖에 없다.
            val exact = WidgetSizes.visibleRows(h.toDouble(), 1.0, 30)
            val withTolerance = WidgetSizes.visibleRows((h + HOST_FIT_TOLERANCE_DP).toDouble(), 1.0, 30)
            assertTrue("위젯 틀 h=$h 줄 $rows(식 $exact · 1dp 안짝 $withTolerance)", rows == exact || rows == withTolerance)
        }
    }

    private companion object {
        /** 위젯 틀이 묶음을 고를 때 봐 주는 dp(AOSP RemoteViews가 dp를 반올림해 견줌 — 기기에서 h=87이 88 묶음을 고름) */
        const val HOST_FIT_TOLERANCE_DP = 1
    }
}
