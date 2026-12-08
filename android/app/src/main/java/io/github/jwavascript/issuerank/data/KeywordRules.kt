package io.github.jwavascript.issuerank.data

import java.text.Normalizer
import java.util.Locale

/** 기간 프리셋(웹 #kwPeriod 7 · 30 · 90 — '직접 선택'은 앱에 없음, PLAN_ops_O16 '안 하는 것') */
enum class KeywordPeriod(val days: Int, val label: Str) {
    WEEK(7, Str.KW_PERIOD_7), MONTH(30, Str.KW_PERIOD_30), QUARTER(90, Str.KW_PERIOD_90),
}

/** 웹 #kwOrder */
enum class KeywordOrder(val value: String, val label: Str) {
    DESC("desc", Str.KW_ORDER_DESC), ASC("asc", Str.KW_ORDER_ASC);

    /** 더 보기 단추 글(웹 kwMore.textContent) */
    val moreLabel: Str get() = if (this == ASC) Str.KW_MORE_ASC else Str.KW_MORE_DESC
}

/** 웹 #kwMode */
enum class KeywordMode(val value: String, val label: Str) {
    MAJOR("major", Str.KW_MODE_MAJOR), ALL("all", Str.KW_MODE_ALL),
}

/** 검색 한 번의 조건(웹 search()의 URLSearchParams). cursor = 직전 응답 nextCursor(더 보기) */
data class KeywordQuery(
    val terms: List<String>,
    val from: String,
    val to: String,
    val order: KeywordOrder,
    val mode: KeywordMode,
    val cursor: String? = null,
) {
    /** `q=…&q=…&from=…&to=…&order=…&mode=…[&cursor=…]` — 웹과 같은 이름 · 순서, 값은 encodeURIComponent */
    fun search(): String = buildList {
        for (term in terms) add("q=" + Web.encodeURIComponent(term))
        add("from=" + Web.encodeURIComponent(from))
        add("to=" + Web.encodeURIComponent(to))
        add("order=" + Web.encodeURIComponent(order.value))
        add("mode=" + Web.encodeURIComponent(mode.value))
        if (cursor != null) add("cursor=" + Web.encodeURIComponent(cursor))
    }.joinToString("&")
}

/** 키워드 하나를 고르려 할 때의 판정(웹 add()) */
sealed interface AddKeyword {
    data class Ok(val name: String) : AddKeyword
    /** 2~40자가 아니거나 제어문자 */
    data object BadName : AddKeyword
    data object Duplicate : AddKeyword
    data object Full : AddKeyword

    /** 보일 글(성공은 글 없이 바로 검색 — 웹 add()) */
    val message: Str?
        get() = when (this) {
            is Ok -> null
            BadName -> Str.KW_NAME_RULE
            Duplicate -> Str.KW_DUPLICATE
            Full -> Str.KW_MAX_TERMS
        }
}

/**
 * 키워드 화면의 순수 규칙(웹 keywords.js) — 네트워크 · 시계 · 리소스를 읽지 않는다.
 * 문구는 키(Str)로만 돌려주고 글자는 res/values/strings_web.xml에만 있다.
 */
object KeywordRules {
    /** 서버 keywordName · 웹 minlength/maxlength */
    const val NAME_MIN = 2
    const val NAME_MAX = 40

    /** 함께 볼 수 있는 키워드 수(웹 add() · 서버 q maxItems) */
    const val MAX_TERMS = 3

    /** 저장 상한(서버 409 — 앱도 미리 막아 요청을 아낀다, 웹 kwSave와 같음) */
    const val MAX_SAVED = 5

    /** 풀 기간 단추(서버가 받는 값) */
    val POOL_DAYS = listOf(7, 30)
    const val DEFAULT_POOL_DAYS = 30

    // JS 정규식 \s와 같은 글자들(Java \s보다 넓다 — NBSP · 전각 공백 · BOM 포함)
    private val SPACES = Regex("[\\t\\n\\u000B\\u000C\\r \\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF]+")

    /** 웹 norm(): NFKC → 한국어 소문자 → 공백 하나로 → 앞뒤 자르기. 중복 판정에만 쓴다(화면에는 쓴 글자 그대로) */
    fun normalize(name: String): String =
        SPACES.replace(Normalizer.normalize(name, Normalizer.Form.NFKC).lowercase(Locale.KOREAN), " ").trim()

    /** 입력 다듬기(웹 add()의 name.trim()) */
    fun clean(name: String): String = Web.jsTrim(name)

    /** 제어문자 금지(웹 /[\p{Cc}\p{Cf}]/u) */
    private fun hasControl(name: String): Boolean = name.any {
        val type = Character.getType(it)
        type == Character.CONTROL.toInt() || type == Character.FORMAT.toInt()
    }

    fun validName(name: String): Boolean = name.length in NAME_MIN..NAME_MAX && !hasControl(name)

    /**
     * 웹 add(): 다듬은 뒤 2~40자 · 제어문자 없음 → 이미 고른 것과 정규화해 같지 않음 → 3개 미만.
     * 순서도 웹과 같다(길이 → 중복 → 상한).
     */
    fun add(terms: List<String>, input: String): AddKeyword {
        val name = clean(input)
        if (!validName(name)) return AddKeyword.BadName
        val key = normalize(name)
        if (terms.any { normalize(it) == key }) return AddKeyword.Duplicate
        if (terms.size >= MAX_TERMS) return AddKeyword.Full
        return AddKeyword.Ok(name)
    }

    /** 고른 키워드 빼기(웹 data-kw-remove) — 정규화해 같은 것을 뺀다 */
    fun remove(terms: List<String>, name: String): List<String> {
        val key = normalize(name)
        return terms.filter { normalize(it) != key }
    }

    fun isSelected(terms: List<String>, name: String): Boolean {
        val key = normalize(name)
        return terms.any { normalize(it) == key }
    }

    /** 저장 키워드의 색(0~4). 저장하지 않은 임시 키워드는 null = 글자만(PLAN '안 하는 것') */
    fun colorOf(saved: List<SavedKeyword>, name: String): Int? {
        val key = normalize(name)
        return saved.firstOrNull { normalize(it.name) == key }?.color
    }

    /** 기간 프리셋 → 요청 날짜(끝 = KST 오늘, 시작 = 오늘 − (days − 1), 웹 addDays(TODAY, -29)와 같은 셈) */
    fun range(period: KeywordPeriod, today: String): Pair<String, String> =
        KstDate.addDays(today, -(period.days - 1).toLong()) to today

    fun query(terms: List<String>, period: KeywordPeriod, order: KeywordOrder, mode: KeywordMode, today: String, cursor: String? = null): KeywordQuery {
        val (from, to) = range(period, today)
        return KeywordQuery(terms, from, to, order, mode, cursor)
    }

    /** 더 보기(웹 search(true)): 같은 조건 + 커서 */
    fun more(query: KeywordQuery, cursor: String): KeywordQuery = query.copy(cursor = cursor)

    /** 웹 `[...new Map([...items, ...data.items].map(e => [e.id, e])).values()]` — 뒤에 온 같은 id가 이기고 처음 순서를 지킨다 */
    fun merge(shown: List<TimelineEvent>, next: List<TimelineEvent>): List<TimelineEvent> {
        val byId = LinkedHashMap<String, TimelineEvent>(shown.size + next.size)
        for (event in shown) byId[event.id] = event
        for (event in next) byId[event.id] = event
        return byId.values.toList()
    }

    /** 웹 render()의 출처 걸러내기: http · https만 보인다(그 밖 스킴은 누를 수 없게 아예 빼기) */
    fun sources(event: TimelineEvent): List<TimelineSource> = event.sources.filter { Web.originOf(it.url) != null }

    /** 웹 render(): 근거가 없으면 "관련 보도" */
    fun reasonText(event: TimelineEvent): Msg =
        if (event.reasons.isEmpty()) Msg.Res(Str.KW_REASON_DEFAULT) else Msg.Server(event.reasons.joinToString(" · "))

    /**
     * 풀 상태 글(웹 loadPool의 note) — 목록이 있으면 개수, 없으면 **빈 이유 네 가지를 가른다**(AC-17-4).
     * 순서도 웹과 같다: 저장된 뉴스 없음 → 기간에 이슈 없음 → 검색어 안 붙음 → 여러 날 오른 키워드 없음.
     */
    fun poolStatus(pool: KeywordPool, updatedAt: String?): List<Msg> {
        val first = pool.firstDate
        return when {
            pool.items.isNotEmpty() -> buildList {
                add(Msg.Res(Str.KW_POOL_COUNT, listOf(pool.days, pool.items.size)))
                if (updatedAt != null) add(Msg.Res(Str.KW_UPDATED, listOf(Msg.At(updatedAt))))
            }
            first == null -> listOf(Msg.Res(Str.KW_POOL_NO_NEWS))
            pool.events == 0 -> listOf(Msg.Res(Str.KW_POOL_NO_ISSUES, listOf(pool.days, first, pool.lastDate ?: first)))
            pool.taggedEvents == 0 -> listOf(Msg.Res(Str.KW_POOL_NO_TERMS, listOf(pool.days)))
            else -> listOf(Msg.Res(Str.KW_POOL_SINGLE_DAY, listOf(pool.days)))
        }
    }

    /** 풀 항목 아래 줄: "3일 랭킹 · 사건 4건 · 정치 · IT·과학"(섹션 이름은 화면이 넣는다) */
    fun poolMeta(item: PoolKeyword, sectionNames: String): Msg =
        Msg.Res(Str.KW_POOL_META, listOf(item.days, item.events, sectionNames))

    /** 저장 범위 줄(웹 #kwCoverage) */
    fun coverage(result: TimelineResult, updatedAt: String?): List<Msg> {
        val first = result.firstDate ?: return listOf(Msg.Res(Str.KW_POOL_NO_NEWS))
        return buildList {
            add(Msg.Res(Str.KW_COVERAGE, listOf(first, result.lastDate ?: first)))
            if (updatedAt != null) add(Msg.Res(Str.KW_UPDATED, listOf(Msg.At(updatedAt))))
        }
    }

    /**
     * 검색 상태 글(웹 search()의 message 조립 그대로): 건수 → (주요 기준에 맞는 게 없으면) 안내 → 결과 없음,
     * 그 뒤에 저장 시작일 이전 안내 · 기간 주변 수집 실패 안내를 덧붙인다.
     */
    fun searchStatus(result: TimelineResult, shown: Int, query: KeywordQuery): List<Msg> = buildList {
        when {
            result.total > 0 && query.mode == KeywordMode.ALL -> add(Msg.Res(Str.KW_TOTAL_ALL, listOf(result.total, shown)))
            result.total > 0 -> add(Msg.Res(Str.KW_TOTAL_MAJOR, listOf(result.total, shown)))
            result.relatedCount > 0 -> add(Msg.Res(Str.KW_NO_MAJOR))
            else -> add(Msg.Res(Str.KW_NO_MATCH))
        }
        val first = result.firstDate
        if (first != null && query.from < first) add(Msg.Res(Str.KW_BEFORE_FIRST))
        if (result.failedCollections.isNotEmpty()) {
            add(Msg.Res(Str.KW_FAILED_COLLECTIONS, listOf(result.failedCollections.joinToString(", "))))
        }
    }
}
