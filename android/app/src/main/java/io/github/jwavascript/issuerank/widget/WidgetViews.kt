package io.github.jwavascript.issuerank.widget

import android.app.PendingIntent
import android.content.Context
import android.os.Build
import android.text.Spannable
import android.text.SpannableString
import android.text.style.TypefaceSpan
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import io.github.jwavascript.issuerank.MainActivity
import io.github.jwavascript.issuerank.R
import io.github.jwavascript.issuerank.data.KstDate
import io.github.jwavascript.issuerank.data.SectionKey
import io.github.jwavascript.issuerank.data.WidgetRules
import io.github.jwavascript.issuerank.data.WidgetView
import java.time.Clock

/**
 * 위젯 그림(RemoteViews, layout/widget.xml) — 위젯(IssueRankWidget) · debug 미리보기 · 계측 시험이 이 함수를 그대로 씀.
 * 받은 목록: 제목 줄(위에서부터 보일 줄만, 글 = title) · 하단 = updatedLabel · 줄 누르기 = 그 줄 path(`/?issue=<id>`) · 줄 밖 · 하단 = morePath(`/#list`).
 * 실패(받지 못했고 캐시도 없음): "불러오지 못했습니다"(레이아웃 글 — strings_web) · 누르기 = 첫 화면(FAIL_PATH). 경로 → 화면은 MainActivity(A3).
 * 색은 레이아웃의 @color(웹 토큰 · 섹션 점은 w_dot_*)뿐 — **코드는 색을 정하지 않음**(런처가 기기 다크를 따라 values-night을 풂).
 * 그래서 C20의 세 가지도 색을 코드에서 풀지 않는다: 점은 섹션별 @drawable, 제목 뒤쪽은 색이 아닌 **글꼴**로 물리고,
 * 지난 자료 하단만 Android 12+ `setColorStateList`(색 id를 넘겨 **런처가 풀게** 함)로 올린다.
 */
object WidgetViews {
    /** 제목 줄 id(위에서부터 10개 = WidgetRules.MAX_ROWS) */
    val ROW_IDS = intArrayOf(
        R.id.widget_row_1, R.id.widget_row_2, R.id.widget_row_3, R.id.widget_row_4, R.id.widget_row_5,
        R.id.widget_row_6, R.id.widget_row_7, R.id.widget_row_8, R.id.widget_row_9, R.id.widget_row_10,
    )

    /**
     * 위젯에 보낼 것. Android 12+ = 줄 수가 바뀌는 높이마다 한 벌(WidgetSizes.buckets — 런처가 지금 높이로 고름),
     * 그 아래 판 = 높이 옵션 [minHeightDp]의 한 벌(작은 쪽 — 가로 · 세로 어느 쪽에서도 넘치지 않게). 실패 안내는 크기와 무관한 한 벌.
     */
    fun forWidget(context: Context, appWidgetId: Int, view: WidgetView, fontScale: Double, minHeightDp: Int): RemoteViews {
        val widget = view.widget ?: return forRows(context, appWidgetId, view, 1, fontScale)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return RemoteViews(
                WidgetSizes.buckets(fontScale, widget.items.size).associate {
                    SizeF(WidgetSizes.BUCKET_WIDTH_DP, it.minHeightDp.toFloat()) to forRows(context, appWidgetId, view, it.rows, fontScale)
                },
            )
        }
        return forRows(context, appWidgetId, view, WidgetRules.rows(minHeightDp.toDouble(), fontScale), fontScale)
    }

    /**
     * 줄 수 [rows](식 — 항목이 적으면 그 수까지)인 한 벌. 줄은 레이아웃에서 모두 숨김 → 보일 줄만 글 · 누르기 · 보임(WidgetTargets대로).
     * 줄 밖(뿌리) · 하단 = morePath, 실패면 뿌리 = 첫 화면.
     */
    fun forRows(
        context: Context,
        appWidgetId: Int,
        view: WidgetView,
        rows: Int,
        fontScale: Double,
        /** 하단 "지난 자료" 판정 기준이 되는 KST 오늘(시험이 정해 줄 수 있게 밖으로 뺌) */
        today: String = KstDate.today(Clock.systemUTC()),
    ): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.widget)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) fixSlots(rv, fontScale)
        val widget = view.widget
        if (widget == null) {
            rv.setViewVisibility(R.id.widget_fail, View.VISIBLE)
            rv.setViewVisibility(R.id.widget_foot, View.GONE)
        } else if (WidgetRules.isStale(widget, today)) {
            // 보여 주는 날짜가 KST 오늘이 아니면 하단이 그렇다고 말한다(C20). 지금까지는 캐시로 그려도 하단이 같아서
            // 오래된 것을 오래된 줄 몰랐다. 색은 코드가 풀지 않고 색 id만 넘긴다(런처가 values-night을 풂 — Android 12+).
            rv.setTextViewText(R.id.widget_foot, context.getString(R.string.widget_stale, widget.updatedLabel))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) rv.setColorStateList(R.id.widget_foot, "setTextColor", R.color.text)
        } else {
            rv.setTextViewText(R.id.widget_foot, widget.updatedLabel)
        }
        for (target in WidgetTargets.of(view, rows)) {
            val open = open(context, appWidgetId, target)
            when (target.slot) {
                WidgetTargets.MORE -> {
                    rv.setOnClickPendingIntent(android.R.id.background, open)
                    rv.setOnClickPendingIntent(R.id.widget_foot, open)
                }
                WidgetTargets.FAIL -> rv.setOnClickPendingIntent(android.R.id.background, open)
                else -> {
                    val id = ROW_IDS[target.slot]
                    rv.setTextViewText(id, titleText(target.title))
                    // 줄 앞 섹션 점(C20): compound drawable이라 줄을 쪼개지 않아 줄 높이 22sp · 줄 수 식이 그대로다
                    rv.setTextViewCompoundDrawablesRelative(id, dotOf(target.section), 0, 0, 0)
                    rv.setViewVisibility(id, View.VISIBLE)
                    rv.setOnClickPendingIntent(id, open)
                }
            }
        }
        return rv
    }

    /** 줄 앞 섹션 점 그림(C20). 섹션을 모르는 줄은 0 = 점 없음 */
    fun dotOf(section: SectionKey?): Int = when (section) {
        SectionKey.POL -> R.drawable.w_dot_pol
        SectionKey.ECO -> R.drawable.w_dot_eco
        SectionKey.SOC -> R.drawable.w_dot_soc
        SectionKey.CUL -> R.drawable.w_dot_cul
        SectionKey.WOR -> R.drawable.w_dot_wor
        SectionKey.IT -> R.drawable.w_dot_it
        null -> 0
    }

    /**
     * 제목(C20): 첫 " · " **앞**(알맹이)은 줄 글꼴 그대로(sans-serif-medium), **뒤**(열거)는 regular로 물러나게 한다.
     * 글자는 하나도 버리지 않고 말줄임도 그대로다. " · "가 없는 제목은 아무것도 하지 않는다.
     *
     * 색이 아니라 글꼴로 물리는 까닭: `ForegroundColorSpan`은 색 **값**이 필요해 앱이 @color/muted를 풀어야 하는데,
     * 그러면 런처가 다크를 푸는 이 파일의 규칙이 깨진다(앱과 런처의 설정이 다를 수 있음). `TypefaceSpan`은 색이 필요 없다.
     */
    fun titleText(title: String?): CharSequence? {
        if (title == null) return null
        val at = title.indexOf(ENUM_SEPARATOR)
        if (at <= 0) return title
        return SpannableString(title).apply {
            setSpan(TypefaceSpan("sans-serif"), at, title.length, Spannable.SPAN_INCLUSIVE_EXCLUSIVE)
        }
    }

    /** 제목 안 열거의 구분자(서버 제목 그대로 — 가운뎃점 U+00B7 양옆 빈칸) */
    const val ENUM_SEPARATOR = " · "

    /** 앱 경로로 MainActivity(A3 routeIntent — 떠 있으면 onNewIntent) · requestCode = 위젯 id × 12 + 칸 */
    fun open(context: Context, appWidgetId: Int, target: WidgetTarget): PendingIntent = PendingIntent.getActivity(
        context, WidgetTargets.requestCode(appWidgetId, target.slot), MainActivity.routeIntent(context, target.path),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Android 12+: 칸 = 식 그대로(줄 22f · 하단 20f dp). 레이아웃의 sp 칸은 Android 14+ 글자 비선형 확대에서 식보다 작아짐(글자는 덜 작아짐) */
    @RequiresApi(Build.VERSION_CODES.S)
    private fun fixSlots(rv: RemoteViews, fontScale: Double) {
        val row = (WidgetSizes.ROW_SP * fontScale).toFloat()
        for (id in ROW_IDS + R.id.widget_fail) rv.setViewLayoutHeight(id, row, TypedValue.COMPLEX_UNIT_DIP)
        rv.setViewLayoutHeight(R.id.widget_foot, (WidgetSizes.FOOT_SP * fontScale).toFloat(), TypedValue.COMPLEX_UNIT_DIP)
    }
}
