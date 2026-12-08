package io.github.jwavascript.issuerank.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.jwavascript.issuerank.KeywordsState
import io.github.jwavascript.issuerank.R
import io.github.jwavascript.issuerank.UiState
import io.github.jwavascript.issuerank.data.Inputs
import io.github.jwavascript.issuerank.data.KeywordMode
import io.github.jwavascript.issuerank.data.KeywordOrder
import io.github.jwavascript.issuerank.data.KeywordPeriod
import io.github.jwavascript.issuerank.data.KeywordRules
import io.github.jwavascript.issuerank.data.Msg
import io.github.jwavascript.issuerank.data.PoolKeyword
import io.github.jwavascript.issuerank.data.SavedKeyword
import io.github.jwavascript.issuerank.data.Str
import io.github.jwavascript.issuerank.data.Strings
import io.github.jwavascript.issuerank.data.TimelineEvent
import io.github.jwavascript.issuerank.platform.res

private val PANEL = RoundedCornerShape(12.dp)
private val CHIP = RoundedCornerShape(20.dp)
private val FIELD = RoundedCornerShape(6.dp)
private val CARD = RoundedCornerShape(10.dp)

/** 키워드 색(웹 .kw-color-0~4 — 저장 슬롯 0~4). 칩 이름 글자 옆 점 = 장식이라 대비 기준 밖(웹 .dot과 같음) */
private val KW_COLORS = listOf(R.color.kw_color_0, R.color.kw_color_1, R.color.kw_color_2, R.color.kw_color_3, R.color.kw_color_4)

/**
 * 키워드 화면 내용(웹 keywords.js 20~44 틀 · keywords.css): 머리 · 안내 · **키워드 풀 판**(기간 단추 · 항목 · 상태) ·
 * **검색 판**(입력 · 고른 칩 · 기간 · 순서 · 보기 · 검색 · 저장) · **설정 판**(계정 · 저장 목록 · 아침 알림 · 삭제) ·
 * 저장 범위 · 상태 줄 · 타임라인 · 더 보기 · 안내 글.
 *
 * 웹과 다르게 한 곳(PLAN_ops_O16 '안 하는 것' · 제작 보고): 기간은 프리셋 단추 3개(직접 날짜 입력 없음) · 순서 · 보기도 `<select>` 대신 단추 ·
 * 임시 키워드는 색 점 없이 글자만(저장 색 0~4만 씀) · 타임라인 날짜는 늘 카드 위(웹 640 이하 배치) · 알림 전달 기기 연결은 웹에서(앱 전용 안내 한 줄).
 */
@Composable
fun KeywordsContent(state: UiState, bp: Breakpoints, actions: ScreenActions) {
    val c = WebTheme.colors
    val k = state.keywords
    val s = rememberStrings()
    Column(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 48.dp)) {
        Text(
            str(Str.KW_TITLE), style = if (bp.narrow) WebType.h1Narrow else WebType.h1, color = c.text,
            modifier = Modifier.semantics { heading() }.testTag(TestTags.KW_TITLE),
        )
        KwNote(str(Str.KW_INTRO), Modifier.padding(top = 6.dp))
        KwPanel(bp) { PoolPanel(k, s, actions) }
        KwPanel(bp) { SearchPanel(k, actions) }
        KwPanel(bp) { SettingsPanel(state, actions) }
        // 저장 범위(웹 #kwCoverage) · 상태 줄(#kwStatus role=status) — 글이 없으면 자리도 없음
        if (k.coverage.isNotEmpty()) KwNote(line(k.coverage, s), Modifier.testTag(TestTags.KW_COVERAGE))
        StatusLine(k.status, k.statusError, s, Modifier.padding(top = 4.dp).testTag(TestTags.KW_STATUS))
        Timeline(k, bp, s, actions)
        if (k.hasMore) {
            // 웹 .kw-more(가운데 · 테두리 · 8px): 검색 중에는 누를 수 없음(웹 disabled)
            Box(Modifier.fillMaxWidth().padding(vertical = 22.dp), contentAlignment = Alignment.Center) {
                ChipButton(str(k.order.moreLabel), actions::loadMoreKeywordNews, Modifier.testTag(TestTags.KW_MORE))
            }
        }
        KwNote(str(Str.KW_RESULTS_NOTE))
    }
}

/** 웹 .kw-note(13px muted · 위아래 8) */
@Composable
private fun KwNote(text: String, modifier: Modifier = Modifier) {
    Text(text, style = WebType.label13, color = WebTheme.colors.muted, modifier = modifier.padding(vertical = 8.dp))
}

/** 웹 .kw-panel(surface · 테두리 · 모서리 12 · 안쪽 18[640 이하 14] · 위아래 18) */
@Composable
private fun KwPanel(bp: Breakpoints, content: @Composable () -> Unit) {
    val c = WebTheme.colors
    Box(
        Modifier.fillMaxWidth().padding(vertical = 18.dp).clip(PANEL).background(c.surface).border(1.dp, c.line, PANEL)
            .padding(if (bp.narrow) 14.dp else 18.dp),
    ) { content() }
}

/** 상태 글 여러 조각 = 웹처럼 한 글(웹은 message에 이어 붙임 — 조각 사이 빈칸 하나) */
private fun line(parts: List<Msg>, s: Strings): String = parts.joinToString(" ") { it.text(s) }

/** 웹 .kw-status · .kw-pool-status(role=status aria-live=polite): 오류면 붉은 글(웹 .kw-error — 앱은 대비를 맞춘 Material error) */
@Composable
private fun StatusLine(parts: List<Msg>, error: Boolean, s: Strings, modifier: Modifier = Modifier) {
    if (parts.isEmpty()) return
    val color = if (error) MaterialTheme.colorScheme.error else WebTheme.colors.muted
    Text(line(parts, s), style = WebType.label13, color = color, modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

/** 키워드 풀(웹 .kw-pool-panel · loadPool): 제목 · 기간 단추 7 · 30 · 항목 목록 · 상태 글 · 안내 */
@Composable
private fun PoolPanel(k: KeywordsState, s: Strings, actions: ScreenActions) {
    val c = WebTheme.colors
    val group = str(Str.KW_POOL_PERIOD)
    Column {
        Text(str(Str.KW_POOL_TITLE), style = WebType.cardTitle, color = c.text, modifier = Modifier.semantics { heading() })
        Row(
            Modifier.padding(top = 10.dp).semantics { contentDescription = group },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (days in KeywordRules.POOL_DAYS) {
                PickChip(
                    str(if (days == 7) Str.KW_PERIOD_7 else Str.KW_PERIOD_30), days == k.poolDays,
                    { actions.setPoolDays(days) }, Modifier.testTag(TestTags.poolDays(days)),
                )
            }
        }
        val items = k.pool?.items ?: emptyList()
        if (items.isNotEmpty()) {
            // 웹 .kw-pool(flex-wrap · gap 8 · 위 14) — 640 이하는 한 줄에 하나(세로)
            FlowRow(
                Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp).testTag(TestTags.KW_POOL),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (item in items) PoolItem(item, k.isSelected(item.name), s, actions)
            }
        }
        StatusLine(k.poolStatus, k.poolError, s, Modifier.padding(top = 10.dp).testTag(TestTags.KW_POOL_STATUS))
        KwNote(str(Str.KW_POOL_NOTE))
    }
}

/** 웹 .kw-pool-item(bg · 테두리 · 모서리 10 · 이름 14px 600 + "N일 랭킹 · 사건 N건 · 섹션"): 고른 것은 ink 테두리 · surface 바탕 */
@Composable
private fun PoolItem(item: PoolKeyword, on: Boolean, s: Strings, actions: ScreenActions) {
    val c = WebTheme.colors
    val sections = item.sections.joinToString(" ${s[Str.META_SEPARATOR]} ") { s[it.label] }
    Column(
        Modifier.press({ actions.toggleKeyword(item.name) }, role = Role.Switch, shape = CARD)
            .semantics { selected = on }.testTag(TestTags.poolItem(item.name))
            .background(if (on) c.surface else c.bg, CARD).border(1.dp, if (on) c.ink else c.line, CARD)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(item.name, style = WebType.button, color = c.text)
        Text(KeywordRules.poolMeta(item, sections).text(s), style = WebType.small, color = c.muted)
    }
}

/** 검색 판(웹 #kwSearch · #kwSelected · .kw-filters · .kw-actions): 입력 · 추가 · 고른 칩 · 기간 · 순서 · 보기 · 검색 · 저장 */
@Composable
private fun SearchPanel(k: KeywordsState, actions: ScreenActions) {
    val c = WebTheme.colors
    val selectedLabel = str(Str.KW_SELECTED)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KeywordField(k, Modifier.weight(1f), actions)
            PrimaryButton(str(Str.KW_ADD), actions::submitKeyword, Modifier.testTag(TestTags.KW_ADD))
        }
        if (k.terms.isNotEmpty()) {
            FlowRow(
                Modifier.fillMaxWidth().padding(vertical = 12.dp).semantics { contentDescription = selectedLabel }.testTag(TestTags.KW_SELECTED),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                for (name in k.terms) {
                    // 웹 data-kw-remove: 칩을 누르면 비교에서 뺀다(이름 = "{키워드} 비교에서 빼기" — 웹 aria-label)
                    KwChip(name, k.colorOf(name), Modifier.testTag(TestTags.keywordChip(name)), { actions.removeKeyword(name) })
                }
            }
        }
        KwNote(str(Str.KW_SELECT_NOTE))
        OptionRows(k, actions)
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChipButton(str(Str.KW_SEARCH), actions::runKeywordSearch, Modifier.testTag(TestTags.KW_RUN))
            ChipButton(str(Str.KW_SAVE_SELECTED), actions::saveSelectedKeywords, Modifier.testTag(TestTags.KW_SAVE))
        }
        KwNote(str(Str.KW_SEARCH_NOTE))
    }
}

/**
 * 웹 .kw-filters(위아래 선) 안의 세 줄: 기간 · 순서 · 보기. 웹은 `<select>`지만 앱은 단추(모바일에서 고르기 쉽고 글자는 같음) ·
 * 기간은 프리셋 3개만(직접 선택 없음 — PLAN '안 하는 것')
 */
@Composable
private fun OptionRows(k: KeywordsState, actions: ScreenActions) {
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HairLine()
        OptionRow(str(Str.KW_PERIOD_LABEL)) {
            for (period in KeywordPeriod.entries) {
                PickChip(str(period.label), period == k.period, { actions.setKeywordPeriod(period) }, Modifier.testTag(TestTags.keywordPeriod(period.days)))
            }
        }
        OptionRow(str(Str.KW_ORDER_LABEL)) {
            for (order in KeywordOrder.entries) {
                PickChip(str(order.label), order == k.order, { actions.setKeywordOrder(order) }, Modifier.testTag(TestTags.keywordOrder(order.value)))
            }
        }
        OptionRow(str(Str.KW_MODE_LABEL)) {
            for (mode in KeywordMode.entries) {
                PickChip(str(mode.label), mode == k.mode, { actions.setKeywordMode(mode) }, Modifier.testTag(TestTags.keywordMode(mode.value)))
            }
        }
        HairLine()
    }
}

/** 웹 .kw-filters · .kw-saved의 1px 구분선 */
@Composable
private fun HairLine() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(WebTheme.colors.line))
}

/** 웹 .kw-options label(이름 + 고르는 칸, 줄바꿈 허용) */
@Composable
private fun OptionRow(label: String, chips: @Composable () -> Unit) {
    val group = label
    FlowRow(
        Modifier.fillMaxWidth().semantics { contentDescription = group },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = WebType.label13, color = WebTheme.colors.muted)
        chips()
    }
}

/** 고르는 칩(웹 `<select>`의 고른 값 · 풀 기간 단추 aria-pressed): 고름 = 진한 바탕 · ink-text */
@Composable
private fun PickChip(text: String, on: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = WebTheme.colors
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier.press(onClick, role = Role.RadioButton, shape = shape).semantics { selected = on }
            .height(32.dp).then(if (on) Modifier.background(c.ink, shape) else Modifier)
            .border(1.dp, if (on) c.ink else c.line, shape).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = WebType.pill, color = if (on) c.inkText else c.muted) }
}

/**
 * 웹 .kw-chip(알약 · 테두리 · 13px + 앞 색 점 9px). 저장하지 않은 키워드는 점 없이 글자만(PLAN '안 하는 것').
 * 웹은 고르지 않은 칩을 opacity .55로 흐리지만(.kw-chip[aria-pressed=false]) 앱은 **진한 테두리로** 고른 것을 보인다
 * — 흐린 글자를 새로 만들지 않기 위해(C11 · ThemeContrastTest가 투명도 쓰임을 못 박는다).
 */
@Composable
private fun KwChip(name: String, color: Int?, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, on: Boolean = true) {
    val c = WebTheme.colors
    val dot = color?.let { colorResource(KW_COLORS[it]) }
    Row(
        (if (onClick != null) modifier.press(onClick, shape = CHIP) else modifier)
            .border(1.dp, if (on) c.ink else c.line, CHIP).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (dot != null) Box(Modifier.size(9.dp).clip(CircleShape).background(dot))
        Text(name, style = WebType.label13, color = c.text)
    }
}

/** 웹 #kwInput(2~40자 · placeholder "기업·인물·주제 검색" · 보냄 = 키워드 추가). 이름은 웹 sr-only label "키워드" */
@Composable
private fun KeywordField(k: KeywordsState, modifier: Modifier, actions: ScreenActions) {
    val c = WebTheme.colors
    val label = str(Str.KW_TAB)
    val border = remember(c.line, c.text, c.bg, c.surface) { Color(Contrast.inputBorder(c.line.toArgb(), c.text.toArgb(), c.bg.toArgb(), c.surface.toArgb())) }
    // 입력 중에는 화면이 바로 그리고(늦게 오는 상태가 글자를 되돌리지 않게 — AuthDialog와 같은 규칙), 보낸 뒤에는 ViewModel이 비운 값을 다시 읽음
    var text by remember(k.inputRevision) { mutableStateOf(k.input) }
    var focused by remember { mutableStateOf(false) }
    BasicTextField(
        value = text,
        onValueChange = { v ->
            val next = Inputs.limit(v, KeywordRules.NAME_MAX)
            text = next
            actions.setKeywordInput(next)
        },
        modifier = modifier.onFocusChanged { focused = it.isFocused }.semantics { contentDescription = label }.testTag(TestTags.KW_INPUT),
        textStyle = WebType.body.copy(color = c.text),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { actions.submitKeyword() }),
        singleLine = true,
        cursorBrush = SolidColor(c.text),
        decorationBox = { inner ->
            Box(
                Modifier.heightIn(min = 38.dp).background(c.bg, FIELD).border(if (focused) 2.dp else 1.dp, if (focused) c.ink else border, FIELD)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (text.isEmpty()) Text(str(Str.KW_INPUT_HINT), style = WebType.body, color = c.muted)
                inner()
            }
        },
    )
}

/** 웹 .kw-primary(진한 바탕 · 모서리 6 · 600) */
@Composable
private fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = WebTheme.colors
    Box(
        modifier.press(onClick, shape = FIELD).heightIn(min = 38.dp).background(c.ink, FIELD).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = WebType.button, color = c.inkText) }
}

/**
 * 관심 키워드 · 알림 설정(웹 `<details id="kwSettings">`): 계정 줄 · 저장 목록(칩 · 아침 알림 · 삭제) · 안내 · 앱 전용 기기 안내.
 * 로그아웃은 머리 계정 단추(640 이하는 북마크 화면)로 — 여기에는 웹과 달리 단추를 두지 않는다(제작 보고 '웹과 다른 곳').
 */
@Composable
private fun SettingsPanel(state: UiState, actions: ScreenActions) {
    val c = WebTheme.colors
    val k = state.keywords
    Column(Modifier.testTag(TestTags.KW_SETTINGS)) {
        Row(
            Modifier.fillMaxWidth().press(actions::toggleKeywordSettings, role = Role.Button, shape = RoundedCornerShape(4.dp))
                .semantics { selected = k.settingsOpen }.testTag(TestTags.KW_SETTINGS_TOGGLE),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WebIcon(WebIcons.next, c.muted, Modifier.size(14.dp).rotate(if (k.settingsOpen) 90f else 0f))
            Text(str(Str.KW_SETTINGS), style = WebType.label13, color = c.text)
        }
        if (!k.settingsOpen) return@Column
        val user = state.user
        if (user != null) {
            Text(
                str(Str.KW_ACCOUNT, user.name), style = WebType.label13, color = c.muted,
                modifier = Modifier.padding(top = 10.dp).testTag(TestTags.KW_ACCOUNT),
            )
        } else {
            LoginNote(actions)
        }
        Column(Modifier.fillMaxWidth().padding(top = 4.dp).testTag(TestTags.KW_SAVED)) {
            for (saved in k.saved) SavedRow(saved, k.isSelected(saved.name), actions)
        }
        KwNote(str(Str.KW_SAVED_NOTE))
        // 앱에만 있는 글(strings_app.xml): 전달은 웹푸시라 기기 연결이 웹에서 필요하다(PLAN B단계)
        Text(
            stringResource(R.string.kw_device_note), style = WebType.label13, color = c.muted,
            modifier = Modifier.padding(bottom = 8.dp).testTag(TestTags.KW_DEVICE_NOTE),
        )
    }
}

/** 웹 #kwAccount 비로그인: "관심 키워드를 저장하려면 [로그인]해 주세요." — 글 사이에 단추가 들어간 한 문장 */
@Composable
private fun LoginNote(actions: ScreenActions) {
    val c = WebTheme.colors
    val template = stringResource(Str.KW_LOGIN_NOTE.res)
    val parts = template.split("%1\$s")
    FlowRow(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (parts.first().isNotEmpty()) Text(parts.first(), style = WebType.label13, color = c.muted)
        ChipButton(str(Str.LOGIN), actions::login, Modifier.testTag(TestTags.KW_LOGIN))
        if (parts.size > 1 && parts[1].isNotEmpty()) Text(parts[1], style = WebType.label13, color = c.muted)
    }
}

/** 웹 .kw-saved(위 선 · 칩 + 아침 알림 체크 + 삭제): 칩을 누르면 비교에 넣기 · 빼기(웹 data-kw-select) */
@Composable
private fun SavedRow(saved: SavedKeyword, on: Boolean, actions: ScreenActions) {
    val c = WebTheme.colors
    HairLine()
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp).testTag(TestTags.savedKeywordRow(saved.id)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f, fill = false)) {
            KwChip(saved.name, saved.color, onClick = { actions.toggleKeyword(saved.name) }, on = on)
        }
        Spacer(Modifier.weight(1f))
        Row(
            Modifier.press({ actions.setKeywordAlert(saved.id, !saved.alerts) }, role = Role.Checkbox, shape = RoundedCornerShape(4.dp))
                .semantics { selected = saved.alerts }.testTag(TestTags.keywordAlert(saved.id)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Checkbox(
                checked = saved.alerts, onCheckedChange = null, modifier = Modifier.size(17.dp),
                colors = CheckboxDefaults.colors(checkedColor = c.ink, uncheckedColor = c.muted, checkmarkColor = c.inkText),
            )
            Text(str(Str.KW_ALERTS), style = WebType.label13, color = c.text)
        }
        Spacer(Modifier.width(10.dp))
        // 웹 .kw-danger(13px muted · 밑줄)
        Box(
            Modifier.press({ actions.deleteSavedKeyword(saved.id) }, shape = RoundedCornerShape(4.dp)).testTag(TestTags.keywordDelete(saved.id))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) { Text(str(Str.DELETE), style = WebType.label13.copy(textDecoration = TextDecoration.Underline), color = c.muted) }
    }
}

/** 타임라인(웹 .kw-timeline · .kw-event): 사건마다 "YYYY-MM-DD 보도" · 키워드 칩 · 제목 · 근거 · 요약 · 출처 펼치기 */
@Composable
private fun Timeline(k: KeywordsState, bp: Breakpoints, s: Strings, actions: ScreenActions) {
    Column(Modifier.fillMaxWidth().testTag(TestTags.KW_RESULTS)) {
        for (event in k.items) EventCard(event, k, bp, s, actions)
    }
}

@Composable
private fun EventCard(event: TimelineEvent, k: KeywordsState, bp: Breakpoints, s: Strings, actions: ScreenActions) {
    val c = WebTheme.colors
    var sourcesOpen by remember(event.id) { mutableStateOf(false) }
    val sources = KeywordRules.sources(event)
    Column(Modifier.fillMaxWidth().padding(bottom = 18.dp).testTag(TestTags.keywordEvent(event.id))) {
        Text(str(Str.KW_REPORTED, event.date), style = WebType.small, color = c.muted, modifier = Modifier.padding(bottom = 8.dp))
        Column(
            Modifier.fillMaxWidth().clip(CARD).background(c.surface).border(1.dp, c.line, CARD).padding(if (bp.narrow) 14.dp else 18.dp),
        ) {
            if (event.keywords.isNotEmpty()) {
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (name in event.keywords) KwChip(name, k.colorOf(name), on = k.isSelected(name))
                }
            }
            Text(
                event.title, style = WebType.cardTitle.copy(fontSize = 18.sp, lineHeight = 1.5.em), color = c.text,
                modifier = Modifier.padding(vertical = 8.dp).semantics { heading() },
            )
            Text(KeywordRules.reasonText(event).text(s), style = WebType.small, color = c.muted)
            if (event.summary != null) {
                for (sentence in event.summary) {
                    Text(sentence, style = WebType.contextDesc, color = c.text, modifier = Modifier.padding(vertical = 5.dp))
                }
            } else {
                KwNote(str(Str.SUMMARY_NONE))
            }
            Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Row(
                    Modifier.fillMaxWidth().press({ sourcesOpen = !sourcesOpen }, shape = RoundedCornerShape(4.dp))
                        .semantics { selected = sourcesOpen }.testTag(TestTags.keywordSources(event.id)),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    WebIcon(WebIcons.next, c.muted, Modifier.size(14.dp).rotate(if (sourcesOpen) 90f else 0f))
                    Text(str(Str.KW_SOURCES, event.sources.size), style = WebType.label13, color = c.text)
                }
                if (sourcesOpen) {
                    for (source in sources) {
                        Box(
                            Modifier.fillMaxWidth().press({ actions.openUrl(source.url) }, shape = RoundedCornerShape(4.dp))
                                .padding(vertical = 5.dp),
                        ) {
                            Text(
                                "${source.name} ${s[Str.META_SEPARATOR]} ${source.title}",
                                style = WebType.label13.copy(textDecoration = TextDecoration.Underline), color = c.muted,
                            )
                        }
                    }
                }
            }
        }
    }
}
