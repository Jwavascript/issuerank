package io.github.jwavascript.issuerank

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.jwavascript.issuerank.data.AddKeyword
import io.github.jwavascript.issuerank.data.ApiResult
import io.github.jwavascript.issuerank.data.AppRoutes
import io.github.jwavascript.issuerank.data.AuthUser
import io.github.jwavascript.issuerank.data.Bookmark
import io.github.jwavascript.issuerank.data.BookmarkView
import io.github.jwavascript.issuerank.data.DateLine
import io.github.jwavascript.issuerank.data.ErrorKind
import io.github.jwavascript.issuerank.data.Folder
import io.github.jwavascript.issuerank.data.GoogleCredentials
import io.github.jwavascript.issuerank.data.GoogleSignInResult
import io.github.jwavascript.issuerank.data.Inputs
import io.github.jwavascript.issuerank.data.Issue
import io.github.jwavascript.issuerank.data.IssueLink
import io.github.jwavascript.issuerank.data.IssueRankApi
import io.github.jwavascript.issuerank.data.KeywordMode
import io.github.jwavascript.issuerank.data.KeywordOrder
import io.github.jwavascript.issuerank.data.KeywordPeriod
import io.github.jwavascript.issuerank.data.KeywordPool
import io.github.jwavascript.issuerank.data.KeywordRules
import io.github.jwavascript.issuerank.data.KstDate
import io.github.jwavascript.issuerank.data.Messages
import io.github.jwavascript.issuerank.data.Msg
import io.github.jwavascript.issuerank.data.PersonalFailure
import io.github.jwavascript.issuerank.data.Ranking
import io.github.jwavascript.issuerank.data.RankingLoad
import io.github.jwavascript.issuerank.data.SavedKeyword
import io.github.jwavascript.issuerank.data.SectionKey
import io.github.jwavascript.issuerank.data.ShortcutOutcome
import io.github.jwavascript.issuerank.data.Str
import io.github.jwavascript.issuerank.data.TimelineEvent
import io.github.jwavascript.issuerank.data.Toast
import io.github.jwavascript.issuerank.data.View
import io.github.jwavascript.issuerank.data.loadRanking
import io.github.jwavascript.issuerank.data.signInWithGoogle
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock

/** 본문 상태: 받기 전 · 랭킹 있음 · 없는 날(404)과 그 밖 오류(웹은 둘 다 ranking = null → 빈 화면) · 네트워크 실패(오프라인 안내) */
enum class Content { LOADING, READY, NO_DATA, OFFLINE }

/**
 * 로그인 창(웹 #authDialog 546~558 · setAuthMode 1398~1410). 웹 폼처럼 닫아도 이름 · 이메일은 남고, 비밀번호는 열기 · 닫기 · 전환 · 제출 뒤 비움.
 * busy = 제출 · Google 진행 중(단추 · 닫기 · Esc 막힘). issueId = 북마크하려던 이슈(웹 authIssue — Google 로그인 뒤 그 상세).
 * revision = 창이 입력 칸 값을 스스로 바꾼 횟수: 화면 입력 칸은 이 값이 바뀔 때만 다시 읽음(입력 중에는 화면이 바로 그림 — 늦게 오는 상태 흐름이 글자를 되돌리지 않게).
 */
data class AuthForm(
    val open: Boolean = false,
    val signUp: Boolean = false,
    val name: String = "",
    val email: String = "",
    val password: String = "",
    val error: Str? = null,
    val busy: Boolean = false,
    val issueId: String? = null,
    val revision: Int = 0,
) {
    // 입력 값(비밀번호 · 이메일)은 글로 남기지 않음
    override fun toString(): String = "AuthForm(open=$open, signUp=$signUp, busy=$busy, error=$error, revision=$revision)"
}

/** 폴더 고르기 창(웹 #pop · popFor 953~964): 북마크할 이슈 + "새 폴더 이름" 입력(16자 — 웹 maxlength) */
data class FolderPicker(val issueId: String, val name: String = "")

/** 폴더 삭제 확인 창(웹 #folderDialog 1035~1088): 대상 폴더(개수 = 그 칩 숫자) · 보내는 중 */
data class FolderDelete(val folder: Folder, val busy: Boolean = false)

/**
 * 키워드 화면 상태(웹 keywords.js의 모듈 변수들). 개인 목록 · 검색 결과는 **메모리에만** 두고 SavedStateHandle에 넣지 않는다.
 * 문구는 키(Msg)로만 — 글자는 strings_web.xml에 있다.
 */
data class KeywordsState(
    /** 풀을 한 번이라도 불렀나(웹 poolLoaded) — 키워드 탭에 처음 들어올 때만 부른다 */
    val poolLoaded: Boolean = false,
    val poolDays: Int = KeywordRules.DEFAULT_POOL_DAYS,
    val pool: KeywordPool? = null,
    val poolStatus: List<Msg> = emptyList(),
    val poolError: Boolean = false,
    /** 검색창 입력(웹 #kwInput — maxlength 40) */
    val input: String = "",
    /** 창이 입력 값을 스스로 바꾼 횟수(비움) — 화면 입력 칸은 이 값이 바뀔 때만 다시 읽음(AuthForm.revision과 같은 규칙) */
    val inputRevision: Int = 0,
    /** 함께 보는 키워드(최대 3개, 웹 terms) */
    val terms: List<String> = emptyList(),
    val period: KeywordPeriod = KeywordPeriod.MONTH,
    val order: KeywordOrder = KeywordOrder.DESC,
    val mode: KeywordMode = KeywordMode.MAJOR,
    val items: List<TimelineEvent> = emptyList(),
    /** 다음 쪽 커서(null = 더 볼 것 없음) */
    val cursor: String? = null,
    val coverage: List<Msg> = emptyList(),
    val status: List<Msg> = emptyList(),
    val statusError: Boolean = false,
    val searching: Boolean = false,
    /** 내 관심 키워드(로그인 때만) */
    val saved: List<SavedKeyword> = emptyList(),
    /** 이 계정으로 저장 목록을 한 번이라도 불렀나 — 풀과 같은 규칙으로 키워드 화면에서만 부른다 */
    val savedLoaded: Boolean = false,
    /** "관심 키워드 · 알림 설정" 펼침 */
    val settingsOpen: Boolean = false,
) {
    val hasMore: Boolean get() = cursor != null

    fun isSelected(name: String): Boolean = KeywordRules.isSelected(terms, name)

    /** 저장 색(0~4) 또는 null = 아직 저장하지 않은 키워드 */
    fun colorOf(name: String): Int? = KeywordRules.colorOf(saved, name)

    /** 고른 키워드 중 아직 저장하지 않은 것(웹 kwSave의 pending) */
    val pendingSaves: List<String>
        get() = terms.filter { term -> saved.none { KeywordRules.normalize(it.name) == KeywordRules.normalize(term) } }

    // 개인 키워드 · 검색 결과는 글로 남기지 않음
    override fun toString(): String = "KeywordsState(poolDays=$poolDays, terms=${terms.size}, items=${items.size}, saved=${saved.size})"
}

/**
 * 화면 상태 하나(웹 state + ranking — index.html 619~633). 돌리기에는 ViewModel이 남고, 날짜 · 탭은 SavedStateHandle로 다시 열기에도 남음.
 * user · bookmarks · folders = 계정 상태(웹 loggedIn · bookmarks · folders), 창 3개(로그인 · 폴더 고르기 · 폴더 삭제) = A4.
 */
data class UiState(
    val view: View = View.MAP,
    /** 화면 날짜(웹 state.date). 첫 응답 전 = KST 오늘 */
    val date: String,
    /** 마지막 요청 때 KST 오늘(날짜 줄 · 달력 최대) */
    val today: String,
    val ranking: Ranking? = null,
    val content: Content = Content.LOADING,
    /** 목록 섹션 탭(null = 전체) */
    val section: SectionKey? = null,
    /** 이슈맵 확대 섹션(null = 전체) */
    val zoom: SectionKey? = null,
    /** 요약 펼치기(기본 켬) */
    val expanded: Boolean = true,
    /** 상세(ModalBottomSheet)에 연 이슈 id — 지금 랭킹에 있을 때만 보임 */
    val selectedId: String? = null,
    /** 로그인 사용자(get-session · 가입 · 로그인 · Google) */
    val user: AuthUser? = null,
    /** 내 북마크: 카드 · 타일 · 상세의 북마크 표시, 머리 숫자, 북마크 화면 */
    val bookmarks: List<Bookmark> = emptyList(),
    /** 내 폴더(서버 순서 · 개수) — 폴더 고르기 · 칩 */
    val folders: List<Folder> = emptyList(),
    /** 북마크 화면 폴더 칩(BookmarkView.ALL 또는 폴더 id) */
    val folderFilter: String = BookmarkView.ALL,
    val auth: AuthForm = AuthForm(),
    val picker: FolderPicker? = null,
    val folderDelete: FolderDelete? = null,
    /** 키워드 화면(O16 A단계) */
    val keywords: KeywordsState = KeywordsState(),
) {
    val dateLine: DateLine get() = DateLine(date, today, view, ranking)
    val selected: Issue? get() = selectedId?.let { ranking?.issueById(it) }
    val bookmarkBadge: Int? get() = BookmarkView.badge(user != null, bookmarks)
    fun isBookmarked(issueId: String): Boolean = BookmarkView.find(bookmarks, issueId) != null

    /** 고른 칩의 폴더가 없어졌으면 전체(웹 renderBookmarks 862) */
    val effectiveFilter: String get() = BookmarkView.effectiveFilter(folderFilter, folders)
}

/**
 * 토스트 하나(웹 toast(msg, action, fn)) — 한 번만 소비(Snackbar 하나). 단추 글 = toast.action, 누르면 onAction.
 * 단추 종류는 [BUTTONS](계획 1절 "되돌리기" · "북마크 보기" · "로그인")만.
 */
class Notice(val toast: Toast, val onAction: (() -> Unit)? = null) {
    init {
        require(toast.action == null || toast.action in BUTTONS) { "toast button ${toast.action}" }
    }

    companion object {
        val BUTTONS = setOf(Str.TOAST_UNDO, Str.TOAST_VIEW_BOOKMARKS, Str.LOGIN)
    }
}

/**
 * 화면 상태 + 동작(웹 start · loadRanking · setDate · go · openDrawer · toast · 로그인 창 · 북마크 · 폴더). 데이터는 A2 data 층 그대로, 문구는 키(Str/Msg)로만.
 * 오래된 응답 버리기: 랭킹 = 요청 순서(loadSeq — 마지막 요청만 그림), 개인 API = authVersion(웹 api() · save · unsave · deleteFolder · loadBookmarks),
 * get-session = authVersion(restoreSession). 로그인 응답은 버리지 않음 — 그 Set-Cookie가 이미 기기 세션이라 버리면 화면 계정 ≠ 세션(대신 바쁜 동안 창이 닫히지 않음).
 */
class MainViewModel(
    private val saved: SavedStateHandle,
    private val api: IssueRankApi,
    private val clock: Clock,
) : ViewModel() {
    companion object {
        /** SavedStateHandle 칸: 탭(View.hash) · 화면 날짜 */
        const val KEY_VIEW = "view"
        const val KEY_DATE = "date"

        fun factory(graph: AppGraph): ViewModelProvider.Factory = viewModelFactory {
            initializer { MainViewModel(createSavedStateHandle(), graph.api, graph.clock) }
        }
    }

    private val _state = MutableStateFlow(
        KstDate.today(clock).let { today ->
            UiState(view = View.of(saved[KEY_VIEW]) ?: View.MAP, date = saved[KEY_DATE] ?: today, today = today)
        },
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val _notices = Channel<Notice>(Channel.BUFFERED)

    /** 한 번만 소비되는 토스트(화면이 모아 Snackbar로) */
    val notices: Flow<Notice> = _notices.receiveAsFlow()

    private var started = false
    private var loadJob: Job? = null
    private var loadSeq = 0
    private var sessionJob: Job? = null
    private var sessionKnown = false

    /** 계정이 바뀔 때마다 +1(웹 authVersion). 개인 API 응답 앞뒤로 currentAccount(version) 확인 */
    private var authVersion = 0

    /** 웹 authBusy: 제출 · Google · 로그아웃이 같이 씀(그동안 로그인 창 열기 · 다시 제출 · 로그아웃 무시) */
    private var authBusy = false

    /** get-session이 네트워크로 실패함 — 그 랭킹이 오프라인 안내면 안내가 대신, 아니면 웹처럼 토스트(load가 정함) */
    private var sessionUnreachable = false

    /** 네트워크로 실패한 요청 — '다시 시도' = 같은 요청(웹 offline.html = 그 주소 새로 고침) */
    private var failed: Request? = null

    /** 키워드 풀 · 타임라인 요청 순서(웹 poolRequest · request): 마지막 요청만 그린다 */
    private var poolSeq = 0
    private var searchSeq = 0

    /** 키워드 설정 쓰기 중(웹 keywords.js busy): 그동안 저장 · 삭제 · 알림 토글을 받지 않는다 */
    private var keywordBusy = false

    private data class Request(val date: String?, val shortcut: IssueLink?)

    // ── 시작 · 앱 경로 ──

    /**
     * MainActivity.onCreate에서 부름(두 번째부터는 무시 — 돌리기). path = 새로 열 때의 앱 경로(위젯), 없으면
     * 저장된 날짜 · 탭(다시 만들기) 또는 첫 화면(이슈맵 · 최근 수집일). 웹 start(): 랭킹 · 로그인 확인을 같이, 바로가기 상세는 둘 다 끝난 뒤.
     */
    fun start(path: String?) {
        if (started) return
        started = true
        sessionJob = viewModelScope.launch { restoreSession() }
        if (path != null) {
            open(path)
        } else {
            // 되살린 탭이 키워드면 들어온 것으로 본다(setView를 거치지 않는 길 — 프로세스가 죽었다 살아난 경우)
            if (_state.value.view == View.KEYWORDS) enterKeywords()
            load(saved[KEY_DATE], null)
        }
    }

    /** onNewIntent의 앱 경로(떠 있는 화면 — 위젯을 다시 누름): 새로 열 때와 같은 처리(그 날짜 랭킹 → 상세 / 목록 / 첫 화면) */
    fun openPath(path: String) {
        if (!started) return start(path)
        open(path)
    }

    private fun open(path: String) {
        val route = AppRoutes.parse(path, KstDate.today(clock))
        setView(route.view)
        load(route.issue?.date, route.issue)
    }

    // ── 랭킹 · 날짜 ──

    /**
     * 웹 loadRanking + setDate(오늘 이후 = 오늘). 응답이 올 때까지 이전 화면 그대로, 오면 날짜 · 랭킹을 한 번에 바꾸고 상세를 닫음.
     * 늦게 온 앞 요청은 버림. 404 = 빈 화면(토스트 0) · 400/5xx = 빈 화면 + 서버 글 토스트 · 네트워크 = 오프라인 안내.
     * 로그인 확인이 진행 중이면 그것까지 끝난 뒤 그림(웹 start의 Promise.all — 늦게 온 로그인 결과가 막 연 상세를 닫지 않게).
     */
    private fun load(date: String?, shortcut: IssueLink?) {
        val seq = ++loadSeq
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val today = KstDate.today(clock)
            val requested = date?.let { KstDate.clampToToday(it, today) }
            val load = api.loadRanking(requested)
            sessionJob?.join()
            if (seq != loadSeq) return@launch
            val offline = load is RankingLoad.Failed && load.error.kind == ErrorKind.NETWORK
            failed = if (offline) Request(requested, shortcut) else null
            _state.update { s ->
                s.copy(
                    date = load.dateAfter(requested, s.date),
                    today = today,
                    ranking = (load as? RankingLoad.Loaded)?.ranking,
                    content = when {
                        load is RankingLoad.Loaded -> Content.READY
                        offline -> Content.OFFLINE
                        else -> Content.NO_DATA
                    },
                    selectedId = null,
                )
            }
            saved[KEY_DATE] = _state.value.date
            // 웹 restoreSession 실패 토스트(1446): 네트워크 실패여도 화면이 랭킹을 그렸으면 토스트, 오프라인 안내면 안내가 대신(offline.html에 없음)
            if (sessionUnreachable) {
                sessionUnreachable = false
                if (!offline) notify(Messages.sessionFailed)
            }
            if (load is RankingLoad.Failed && !offline) notify(Messages.toast(load.error))
            if (shortcut == null) return@launch
            when (val o = AppRoutes.outcome(shortcut, load)) {
                is ShortcutOutcome.Open -> _state.update { it.copy(selectedId = o.issue.id) }
                ShortcutOutcome.NotFound -> notify(AppRoutes.notFoundToast)
                ShortcutOutcome.None -> Unit // 5xx 토스트 · 오프라인 안내 그대로(D25)
            }
        }
    }

    fun prevDay() = load(KstDate.addDays(_state.value.date, -1), null)

    fun nextDay() {
        val s = _state.value
        if (s.dateLine.nextEnabled) load(KstDate.addDays(s.date, 1), null)
    }

    /** "오늘" 단추 · "오늘 랭킹 보기": 웹 setDate(TODAY) — 오늘 수집 전이면 404 빈 화면(웹과 같음) */
    fun goToday() = load(KstDate.today(clock), null)

    /** 달력(오늘 이후는 달력이 막고, 여기서도 오늘로) */
    fun pickDate(date: String) {
        if (date != _state.value.date) load(date, null)
    }

    /** 오프라인 안내 '다시 시도': 실패한 요청 그대로 + (아직 모르면) 로그인 확인 */
    fun retry() {
        if (!sessionKnown && sessionJob?.isActive != true) sessionJob = viewModelScope.launch { restoreSession() }
        val r = failed ?: Request(_state.value.date, null)
        load(r.date, r.shortcut)
    }

    // ── 화면 ──

    /** 탭(웹 go): 상세 · 폴더 고르기를 닫음 */
    fun selectView(view: View) = setView(view)

    private fun setView(view: View) {
        saved[KEY_VIEW] = view.hash
        _state.update { it.copy(view = view, selectedId = null, picker = null) }
        // 웹 go() → view === 'keywords'면 keywordUI.entered()(index.html 1382)
        if (view == View.KEYWORDS) enterKeywords()
    }

    /** 이슈맵 확대(null = 전체) — 웹 data-zoom: 상세를 닫음 */
    fun zoom(section: SectionKey?) = _state.update { it.copy(zoom = section, selectedId = null) }

    /** 목록 섹션 탭(null = 전체) */
    fun selectSection(section: SectionKey?) = _state.update { it.copy(section = section) }

    fun setExpanded(expanded: Boolean) = _state.update { it.copy(expanded = expanded) }

    /** 상세 열기(웹 openDrawer — 지금 랭킹에 없으면 무시) */
    fun openIssue(issueId: String) {
        if (_state.value.ranking?.issueById(issueId) != null) _state.update { it.copy(selectedId = issueId) }
    }

    fun closeIssue() = _state.update { it.copy(selectedId = null) }

    // ── 계정(웹 restoreSession · applyUser · 로그인 창 · Google · signOut) ──

    /**
     * 웹 restoreSession(1443~1447): get-session → applyUser. 실패 = "로그인 상태를 확인하지 못했습니다".
     * 네트워크 실패는 load가 정함(그 랭킹이 오프라인 안내면 안내가 대신 — offline.html에 토스트 없음, 랭킹을 그렸으면 웹처럼 토스트).
     */
    private suspend fun restoreSession() {
        val version = authVersion
        when (val r = api.session()) {
            is ApiResult.Ok -> {
                sessionKnown = true
                if (authVersion == version) applyUser(r.value)
            }
            is ApiResult.Fail -> if (r.error.kind == ErrorKind.NETWORK) sessionUnreachable = true else notify(Messages.sessionFailed)
        }
    }

    /**
     * 웹 applyUser(1434~1442): 계정이 바뀜 → authVersion +1 · 북마크 · 폴더 비움 · 폴더 칩 전체 · 상세 · 폴더 고르기 · 폴더 삭제 창 닫기.
     * 로그인이면 로그인 창도 닫고(보내는 중이면 그 응답이 닫음) 북마크 · 폴더를 받은 뒤 돌아옴(웹 await loadBookmarks — 첫 그림 · 로그인 토스트가 그 뒤).
     */
    private suspend fun applyUser(user: AuthUser?) {
        authVersion++
        // 웹 refreshUser(1116~1121): 쓰던 계정이 **다른 계정으로 바뀌면** 고른 키워드 · 결과를 비우고 진행 중 검색을 버린다
        val switched = _state.value.user?.let { it.id != user?.id } == true
        if (switched) searchSeq++
        _state.update { s ->
            s.copy(
                user = user, bookmarks = emptyList(), folders = emptyList(), folderFilter = BookmarkView.ALL,
                selectedId = null, picker = null, folderDelete = null,
                auth = if (user != null && s.auth.open && !s.auth.busy) s.auth.closed() else s.auth,
                keywords = if (switched) {
                    s.keywords.copy(
                        saved = emptyList(), savedLoaded = false, terms = emptyList(), items = emptyList(), cursor = null,
                        coverage = emptyList(), searching = false,
                        status = listOf(Msg.Res(Str.KW_NEED_TERMS)), statusError = false,
                    )
                } else {
                    s.keywords.copy(saved = emptyList(), savedLoaded = false)
                },
            )
        }
        if (user != null) {
            loadBookmarks()
            // 저장 목록은 키워드 화면을 보고 있을 때만(다른 탭만 보는 사람에게 개인 조회를 일으키지 않음 — 풀과 같은 규칙)
            if (_state.value.view == View.KEYWORDS) refreshSavedKeywords()
        }
    }

    /** 웹 currentAccount(version): 응답 때 그 계정이 그대로인지 */
    private fun currentAccount(version: Int): Boolean = _state.value.user != null && authVersion == version

    /** 머리 계정 단추(웹 #userBtn): 비로그인 = 로그인 창, 로그인 = 로그아웃 */
    fun onAccount() {
        if (_state.value.user == null) requestLogin(null) else signOut()
    }

    /**
     * 로그아웃(웹 signOut 1448~1455 · 640 이하 북마크 화면 "{이름} · 로그아웃"): sign-out → 기기 세션 지움(서버가 실패해도 — 계획 3절 · A2 7절 2) →
     * 로그아웃 상태 + "로그아웃했습니다". 보내는 동안 다시 누름 · 로그인 창 열기는 무시(웹 authBusy).
     */
    fun signOut() {
        if (authBusy || _state.value.user == null) return
        authBusy = true
        viewModelScope.launch {
            try {
                api.signOut()
            } finally {
                authBusy = false
            }
            applyUser(null)
            notify(Messages.signedOut)
        }
    }

    /**
     * 로그인 창 열기(웹 openAuth 1413~1419 → setAuthMode('sign-in')): 로그인 모드 · 비밀번호 · 오류 비움(이름 · 이메일은 남음 — 웹 폼).
     * issueId = 북마크하려던 이슈(웹 authIssue — Google 로그인 뒤 그 상세). 보내는 중(제출 · Google · 로그아웃)이면 무시.
     */
    fun requestLogin(issueId: String? = null) {
        if (authBusy) return
        _state.update { s ->
            s.copy(auth = s.auth.copy(open = true, signUp = false, password = "", error = null, busy = false, issueId = issueId, revision = s.auth.revision + 1))
        }
    }

    /** "닫기" · 뒤로(웹 authClose · cancel — 보내는 중이면 막힘): 비밀번호 비움 */
    fun closeAuth() {
        if (authBusy) return
        _state.update { s -> if (s.auth.open) s.copy(auth = s.auth.closed()) else s }
    }

    /** "회원가입" ↔ "로그인으로 전환"(웹 setAuthMode): 이름 칸 · 비밀번호 · 오류 비움(보내는 중이면 단추가 막힘) */
    fun switchAuthMode() {
        if (authBusy) return
        _state.update { s ->
            if (!s.auth.open) s else s.copy(auth = s.auth.copy(signUp = !s.auth.signUp, password = "", error = null, revision = s.auth.revision + 1))
        }
    }

    /** 입력 칸(웹 maxlength: 이름 100 · 비밀번호 128 · 이메일 없음) */
    fun setAuthName(value: String) = editAuth { it.copy(name = Inputs.limit(value, Inputs.NAME_MAX)) }

    fun setAuthEmail(value: String) = editAuth { it.copy(email = value) }

    fun setAuthPassword(value: String) = editAuth { it.copy(password = Inputs.limit(value, Inputs.PASSWORD_MAX)) }

    private fun editAuth(change: (AuthForm) -> AuthForm) = _state.update { s -> if (s.auth.open) s.copy(auth = change(s.auth)) else s }

    /**
     * 이메일 가입 · 로그인 제출(웹 authForm submit 1456~1475): 가입인데 이름이 비면 "이름을 입력해 주세요"(요청 0) → 보내는 동안 단추 막음 →
     * 성공 = 창 닫기 → applyUser(북마크 · 폴더까지) → "로그인했습니다", 실패 = 창 안 오류 줄(authMessage). 끝나면 늘 비밀번호 비움.
     */
    fun submitAuth() {
        val a = _state.value.auth
        if (!a.open || authBusy) return
        Inputs.authError(a.signUp, a.name)?.let { e ->
            _state.update { it.copy(auth = it.auth.copy(error = e)) }
            return
        }
        authBusy = true
        _state.update { it.copy(auth = it.auth.copy(busy = true, error = null)) }
        val email = Inputs.email(a.email)
        viewModelScope.launch {
            var user: AuthUser? = null
            try {
                val r = if (a.signUp) api.signUpEmail(Inputs.name(a.name), email, a.password) else api.signInEmail(email, a.password)
                when (r) {
                    is ApiResult.Ok -> user = r.value
                    is ApiResult.Fail -> _state.update { it.copy(auth = it.auth.copy(error = Messages.auth(r.error, signingIn = !a.signUp))) }
                }
            } finally {
                authBusy = false
                finishAuth(signedIn = user != null, clearPassword = true)
            }
            user?.let { signedIn(it, issueId = null) }
        }
    }

    /**
     * "Google로 계속하기"(웹 googleSignIn 1500~1518 → 앱 = Credential Manager ID 토큰 한 번, D35 · A2 signInWithGoogle): 단추 막음 → 계정 창 → sign-in/social.
     * 성공 = 이메일 로그인과 같은 뒤처리 + 북마크하려던 이슈 상세(웹 Google 돌아옴 1614~1618 — 지금 랭킹에 있으면), 실패 = 그 문구를 창 안 오류 줄에.
     * credentials = 화면 Activity로 만든 걸이(AppGraph.googleCredentials) — 계정 창이 떠 있는 동안 돌려도 이어지게 ViewModel에서 돎.
     */
    fun googleSignIn(credentials: GoogleCredentials) {
        val a = _state.value.auth
        if (!a.open || authBusy) return
        authBusy = true
        _state.update { it.copy(auth = it.auth.copy(busy = true, error = null)) }
        viewModelScope.launch {
            var user: AuthUser? = null
            try {
                when (val r = signInWithGoogle(credentials, api)) {
                    is GoogleSignInResult.SignedIn -> user = r.user
                    is GoogleSignInResult.Error -> _state.update { it.copy(auth = it.auth.copy(error = r.message)) }
                }
            } finally {
                authBusy = false
                finishAuth(signedIn = user != null, clearPassword = false)
            }
            user?.let { signedIn(it, a.issueId) }
        }
    }

    /** 보내기 끝(웹 finally · 성공이면 authDialog.close()): 단추 풂, 성공이면 창 닫기 · 이메일 제출이면 비밀번호 비움 */
    private fun finishAuth(signedIn: Boolean, clearPassword: Boolean) = _state.update { s ->
        s.copy(
            auth = when {
                signedIn -> s.auth.closed()
                clearPassword -> s.auth.copy(busy = false, password = "", revision = s.auth.revision + 1)
                else -> s.auth.copy(busy = false)
            },
        )
    }

    /** 로그인 뒤(웹: 창 닫기 → await applyUser → (Google 돌아옴이면 그 이슈 상세) → "로그인했습니다") */
    private suspend fun signedIn(user: AuthUser, issueId: String?) {
        applyUser(user)
        if (issueId != null) openIssue(issueId)
        notify(Messages.signedIn)
    }

    private fun AuthForm.closed() = copy(open = false, password = "", error = null, busy = false, issueId = null, revision = revision + 1)

    // ── 북마크 · 폴더(웹 api() 개인 경로 · loadBookmarks · save · unsave · createFolderAndSave · deleteFolder) ──

    /**
     * 웹 api()의 개인 경로 규칙(586~599): 응답 때 계정이 바뀌었으면 버림(null), 401이면 로그아웃 상태 + "로그인이 필요합니다"(단추 "로그인") 뒤 null.
     * 그 밖은 결과 그대로(실패 토스트는 부른 쪽 — 그 계정일 때만).
     */
    private suspend fun <T> personal(call: suspend () -> ApiResult<T>): ApiResult<T>? {
        val version = authVersion
        val r = call()
        if (version != authVersion) return null
        if (r is ApiResult.Fail && Messages.personal(r.error) == PersonalFailure.LoginRequired) {
            applyUser(null)
            notify(Messages.loginRequired) { requestLogin(null) }
            return null
        }
        return r
    }

    /** 개인 API 쓰기 결과: 성공 + 그 계정 그대로면 true, 실패면(그 계정일 때) 서버 글 토스트(웹 catch: toast(e.message)) */
    private fun done(r: ApiResult<Unit>?, version: Int): Boolean = when (r) {
        null -> false
        is ApiResult.Fail -> {
            if (currentAccount(version)) notify(Messages.toast(r.error))
            false
        }
        is ApiResult.Ok -> currentAccount(version)
    }

    /** 웹 loadBookmarks(649~657): 북마크 · 폴더를 같이 받아 둘 다 오면(그 계정 그대로일 때) 바꿈, 하나라도 실패면 토스트 */
    private suspend fun loadBookmarks() {
        if (_state.value.user == null) return
        val version = authVersion
        val (bookmarks, folders) = coroutineScope {
            val b = async { personal { api.bookmarks() } }
            val f = async { personal { api.folders() } }
            b.await() to f.await()
        }
        if (bookmarks is ApiResult.Ok && folders is ApiResult.Ok) {
            if (currentAccount(version)) _state.update { it.copy(bookmarks = bookmarks.value, folders = folders.value) }
            return
        }
        val error = ((bookmarks as? ApiResult.Fail) ?: (folders as? ApiResult.Fail))?.error ?: return
        if (version == authVersion) notify(Messages.toast(error))
    }

    /**
     * 카드 · 상세의 북마크 단추(웹 1535~1540): 비로그인 = "북마크하려면 로그인이 필요합니다" + "로그인"(그 이슈로 로그인 창),
     * 이미 북마크면 해제(+ "되돌리기"), 아니면 폴더 고르기(같은 이슈로 열려 있으면 닫기).
     */
    fun onBookmark(issue: Issue) {
        val s = _state.value
        if (s.user == null) {
            notify(Messages.bookmarkNeedsLogin) { requestLogin(issue.id) }
            return
        }
        if (s.isBookmarked(issue.id)) {
            closePicker()
            unsave(issue.id)
            return
        }
        _state.update { it.copy(picker = if (it.picker?.issueId == issue.id) null else FolderPicker(issue.id)) }
    }

    /** 폴더 고르기 닫기(바깥 · 뒤로 — 웹 closePop) */
    fun closePicker() = _state.update { it.copy(picker = null) }

    /** "새 폴더 이름"(웹 maxlength 16 — 17번째 글자부터는 안 들어감) */
    fun setFolderName(value: String) = _state.update { s ->
        s.picker?.let { s.copy(picker = it.copy(name = Inputs.limit(value, Inputs.FOLDER_NAME_MAX))) } ?: s
    }

    /** 폴더 고르기의 폴더 하나(웹 data-save) */
    fun saveToFolder(folderId: String) {
        val p = _state.value.picker ?: return
        save(p.issueId, folderId)
    }

    /** "만들기"(웹 newFolder submit 1556~1562): 앞뒤 공백을 뺀 1~16자 → 폴더를 만들고 거기에 저장. 비면 아무것도 안 함 · 17자 이상은 거절(요청 0) */
    fun createFolder() {
        val p = _state.value.picker ?: return
        if (_state.value.user == null) return requestLogin(null)
        val name = Inputs.folderName(p.name) ?: return
        if (name.length > Inputs.FOLDER_NAME_MAX) return
        createFolderAndSave(name, p.issueId)
    }

    /** 웹 createFolderAndSave(1006~1013): 만들기 실패면 고르기 창은 그대로 + 토스트 */
    private fun createFolderAndSave(name: String, issueId: String) {
        val version = authVersion
        if (!currentAccount(version)) return
        viewModelScope.launch {
            when (val r = personal { api.createFolder(name) }) {
                null -> Unit
                is ApiResult.Fail -> if (currentAccount(version)) notify(Messages.toast(r.error))
                is ApiResult.Ok -> if (currentAccount(version)) save(issueId, r.value.id)
            }
        }
    }

    /** 웹 save(969~984): 고르기 닫기 → 저장 → 다시 받기 → "‘폴더’에 저장했습니다" + "북마크 보기"(그 폴더 칩으로 북마크 화면) */
    private fun save(issueId: String, folderId: String) {
        if (_state.value.user == null) return requestLogin(null)
        val version = authVersion
        closePicker()
        viewModelScope.launch {
            if (!done(personal { api.saveBookmark(issueId, folderId) }, version)) return@launch
            loadBookmarks()
            if (!currentAccount(version)) return@launch
            val folder = BookmarkView.folderName(_state.value.folders, folderId)
            notify(Toast(Msg.Res(Str.TOAST_SAVED, listOf(folder)), Str.TOAST_VIEW_BOOKMARKS)) {
                if (currentAccount(version)) {
                    _state.update { it.copy(folderFilter = folderId) }
                    setView(View.BOOKMARKS)
                }
            }
        }
    }

    /** 웹 unsave(985~1005): 해제 → 다시 받기 → "북마크를 해제했습니다" + "되돌리기"(지운 북마크의 폴더로 다시 저장) */
    private fun unsave(issueId: String) {
        val version = authVersion
        val hit = BookmarkView.find(_state.value.bookmarks, issueId) ?: return
        viewModelScope.launch {
            if (!done(personal { api.deleteBookmark(issueId) }, version)) return@launch
            loadBookmarks()
            if (!currentAccount(version)) return@launch
            notify(Toast(Msg.Res(Str.TOAST_UNSAVED), Str.TOAST_UNDO)) { undo(issueId, hit.folderId, version) }
        }
    }

    /** "되돌리기"(웹 995~1003): 그 계정 그대로면 같은 폴더(folderId)로 다시 저장 → 다시 받기(토스트 없음) */
    private fun undo(issueId: String, folderId: String, version: Int) {
        if (!currentAccount(version)) return
        viewModelScope.launch {
            if (!done(personal { api.saveBookmark(issueId, folderId) }, version)) return@launch
            loadBookmarks()
        }
    }

    /** 북마크 화면 폴더 칩(웹 data-folder) */
    fun selectFolder(folderId: String) = _state.update { it.copy(folderFilter = folderId) }

    /** 칩 줄 끝 "폴더 삭제"(웹 openFolderDelete 1035~1045): 그 폴더가 있고 창이 닫혀 있을 때만 */
    fun requestFolderDelete(folderId: String) {
        val s = _state.value
        val folder = s.folders.firstOrNull { it.id == folderId } ?: return
        if (s.folderDelete != null) return
        _state.update { it.copy(folderDelete = FolderDelete(folder)) }
    }

    /** "취소" · 뒤로 · 바깥(웹 cancelFolderDelete): 요청 0, 보내는 중이면 무시 */
    fun cancelFolderDelete() = _state.update { s -> if (s.folderDelete?.busy == true) s else s.copy(folderDelete = null) }

    /**
     * "삭제"(웹 deleteFolder 1052~1088): 두 단추 막음 → DELETE 1번 → 응답이 오면 먼저 창을 닫음 → 계정이 바뀌었거나 401이면 끝 →
     * 실패 = 서버 글 토스트(404면 다시 받기) · 성공 = 그 폴더 · 그 폴더 북마크를 바로 빼고 전체 칩 → 다시 받기 → "‘이름’ 폴더를 삭제했습니다".
     */
    fun confirmFolderDelete() {
        val d = _state.value.folderDelete ?: return
        if (d.busy) return
        val version = authVersion
        val sending = d.copy(busy = true)
        _state.update { it.copy(folderDelete = sending) }
        viewModelScope.launch {
            val r = personal { api.deleteFolder(d.folder.id) }
            _state.update { if (it.folderDelete === sending) it.copy(folderDelete = null) else it }
            if (r == null || !currentAccount(version)) return@launch
            if (r is ApiResult.Fail) {
                notify(Messages.toast(r.error))
                if (r.error.kind == ErrorKind.NOT_FOUND) loadBookmarks()
                return@launch
            }
            _state.update { s ->
                s.copy(
                    folders = s.folders.filter { it.id != d.folder.id },
                    bookmarks = s.bookmarks.filter { it.folderId != d.folder.id },
                    folderFilter = BookmarkView.ALL,
                )
            }
            loadBookmarks()
            if (currentAccount(version)) notify(Toast(Msg.Res(Str.TOAST_FOLDER_DELETED, listOf(d.folder.name))))
        }
    }

    // ── 키워드 화면(웹 keywords.js — 풀 · 타임라인 · 관심 키워드). 알림 전달(웹푸시 기기 연결)은 앱에 없음(PLAN_ops_O16 B단계) ──

    private fun editKeywords(change: (KeywordsState) -> KeywordsState) = _state.update { it.copy(keywords = change(it.keywords)) }

    /** 상태 줄 한 번에(웹 status(text, error)) */
    private fun keywordStatus(error: Boolean, vararg parts: Msg) =
        editKeywords { it.copy(status = parts.toList(), statusError = error) }

    /** 키워드 탭에 들어올 때(웹 keywordUI.entered): 풀은 처음 한 번만 · 고른 키워드가 없으면 안내 */
    private fun enterKeywords() {
        if (!_state.value.keywords.poolLoaded) {
            editKeywords { it.copy(poolLoaded = true) }
            loadPool()
        }
        if (!_state.value.keywords.savedLoaded && _state.value.user != null) refreshSavedKeywords()
        if (_state.value.keywords.terms.isEmpty()) keywordStatus(false, Msg.Res(Str.KW_PROMPT))
    }

    /** 저장 목록 첫 조회(이 계정으로 한 번만 — 실패해도 다시 부르지 않는다, 웹 refreshUser와 같음) */
    private fun refreshSavedKeywords() {
        editKeywords { it.copy(savedLoaded = true) }
        viewModelScope.launch { loadSavedKeywords() }
    }

    /** 기간 단추 7 · 30(웹 data-kw-pool): 같은 기간을 다시 누르면 조회하지 않는다 */
    fun setPoolDays(days: Int) {
        if (days !in KeywordRules.POOL_DAYS || days == _state.value.keywords.poolDays) return
        editKeywords { it.copy(poolDays = days) }
        loadPool()
    }

    /**
     * 웹 loadPool(): 기간 단추 상태 → "키워드를 불러오고 있습니다…" → 목록 · 상태 글.
     * 실패면 목록을 비우고 서버 글(없으면 웹 문구) + "기간 단추로 다시 시도해 주세요."
     */
    private fun loadPool() {
        val seq = ++poolSeq
        val days = _state.value.keywords.poolDays
        editKeywords { it.copy(poolStatus = listOf(Msg.Res(Str.KW_POOL_LOADING)), poolError = false) }
        viewModelScope.launch {
            val result = api.keywordPool(days)
            if (seq != poolSeq) return@launch
            when (result) {
                is ApiResult.Ok -> editKeywords {
                    it.copy(pool = result.value, poolError = false, poolStatus = KeywordRules.poolStatus(result.value, result.value.updatedAt))
                }
                is ApiResult.Fail -> editKeywords {
                    it.copy(
                        pool = null, poolError = true,
                        poolStatus = listOf(Messages.statusText(result.error, Str.KW_POOL_FAIL), Msg.Res(Str.KW_POOL_RETRY)),
                    )
                }
            }
        }
    }

    /** 검색창 입력(웹 maxlength 40) */
    fun setKeywordInput(value: String) = editKeywords { it.copy(input = Inputs.limit(value, KeywordRules.NAME_MAX)) }

    /** "키워드 추가"(웹 kwSearch submit): 입력 칸은 늘 비우고, 넣을 수 없으면 그 이유를 보인다 */
    fun submitKeyword() {
        val input = _state.value.keywords.input
        editKeywords { it.copy(input = "", inputRevision = it.inputRevision + 1) }
        addKeyword(input)
    }

    /** 풀 항목 · 저장 칩 누름(웹 data-kw-select): 이미 고른 것이면 빼고, 아니면 넣는다 */
    fun toggleKeyword(name: String) {
        if (_state.value.keywords.isSelected(name)) removeKeyword(name) else addKeyword(name)
    }

    private fun addKeyword(input: String) {
        when (val judged = KeywordRules.add(_state.value.keywords.terms, input)) {
            is AddKeyword.Ok -> {
                editKeywords { it.copy(terms = it.terms + judged.name) }
                search(more = false)
            }
            // 웹 add(): 길이 · 상한은 오류 색, 중복은 보통 글
            else -> judged.message?.let { keywordStatus(judged != AddKeyword.Duplicate, Msg.Res(it)) }
        }
    }

    /** 칩 × (웹 data-kw-remove): 관심 저장은 그대로 두고 비교에서만 뺀다 */
    fun removeKeyword(name: String) {
        editKeywords { it.copy(terms = KeywordRules.remove(it.terms, name)) }
        search(more = false)
    }

    fun setKeywordPeriod(period: KeywordPeriod) {
        if (period == _state.value.keywords.period) return
        editKeywords { it.copy(period = period) }
        search(more = false)
    }

    fun setKeywordOrder(order: KeywordOrder) {
        if (order == _state.value.keywords.order) return
        editKeywords { it.copy(order = order) }
        search(more = false)
    }

    fun setKeywordMode(mode: KeywordMode) {
        if (mode == _state.value.keywords.mode) return
        editKeywords { it.copy(mode = mode) }
        search(more = false)
    }

    /** "검색" 단추(웹 #kwRun) */
    fun runKeywordSearch() = search(more = false)

    /** "이전 보도 더 보기"(웹 #kwMore — 커서가 있을 때만). 찾는 중에는 무시(웹은 그동안 단추를 막음) */
    fun loadMoreKeywordNews() {
        if (_state.value.keywords.searching) return
        search(more = true)
    }

    /**
     * 웹 search(more): 새 검색이면 결과 · 커서 · 저장 범위를 먼저 비우고, 고른 키워드가 없으면 안내만.
     * 늦게 온 앞 응답은 버리고(요청 번호), 더 보기는 같은 조건 + 커서로 받아 **같은 id는 뒤에 온 것으로 합친다**.
     */
    private fun search(more: Boolean) {
        val seq = ++searchSeq
        val before = _state.value.keywords
        if (!more) editKeywords { it.copy(items = emptyList(), cursor = null, coverage = emptyList()) }
        if (before.terms.isEmpty()) {
            // 앞 검색이 아직 돌고 있었다면 그 응답은 번호가 달라 버려지므로 '찾는 중'도 여기서 끝낸다
            editKeywords { it.copy(searching = false, status = listOf(Msg.Res(Str.KW_NEED_TERMS)), statusError = false) }
            return
        }
        val cursor = if (more) before.cursor ?: return else null
        val query = KeywordRules.query(before.terms, before.period, before.order, before.mode, KstDate.today(clock), cursor)
        editKeywords { it.copy(searching = true, status = listOf(Msg.Res(Str.KW_SEARCHING)), statusError = false) }
        viewModelScope.launch {
            val result = api.timeline(query)
            if (seq != searchSeq) return@launch
            when (result) {
                is ApiResult.Ok -> {
                    val value = result.value
                    val items = if (more) KeywordRules.merge(_state.value.keywords.items, value.items) else value.items
                    editKeywords {
                        it.copy(
                            items = items, cursor = value.nextCursor, searching = false, statusError = false,
                            coverage = KeywordRules.coverage(value, value.updatedAt),
                            status = KeywordRules.searchStatus(value, items.size, query),
                        )
                    }
                }
                is ApiResult.Fail -> editKeywords {
                    it.copy(
                        searching = false, statusError = true,
                        status = listOf(Messages.statusText(result.error, Str.KW_SEARCH_FAIL), Msg.Res(Str.KW_SEARCH_RETRY)),
                    )
                }
            }
        }
    }

    /** 웹 refreshUser의 목록 부분: 로그인 상태면 관심 키워드를 받고, 실패면(그 계정일 때) 상태 글 */
    private suspend fun loadSavedKeywords() {
        if (_state.value.user == null) return
        val version = authVersion
        when (val result = personal { api.keywords() }) {
            null -> Unit
            is ApiResult.Ok -> if (currentAccount(version)) editKeywords { it.copy(saved = result.value) }
            is ApiResult.Fail -> if (currentAccount(version)) keywordStatus(true, Messages.statusText(result.error, Str.KW_SAVED_FAIL))
        }
    }

    /**
     * 웹 mutate(task): 보내는 중이면 무시 · 비로그인은 로그인 창 · 끝나면 목록을 다시 받고 결과 글.
     * 실패는 서버 글(없으면 "설정을 저장하지 못했습니다"), 401 · 계정 바뀜은 personal()이 처리하므로 글 없이 끝낸다.
     */
    private fun keywordMutate(done: Msg, task: suspend () -> ApiResult<Any?>?) {
        if (keywordBusy) return
        if (_state.value.user == null) {
            requestLogin(null)
            return
        }
        val version = authVersion
        keywordBusy = true
        viewModelScope.launch {
            try {
                val result = task()
                if (result is ApiResult.Fail) {
                    if (currentAccount(version)) keywordStatus(true, Messages.statusText(result.error, Str.KW_MUTATE_FAIL))
                    return@launch
                }
                if (result == null) return@launch
                loadSavedKeywords()
                if (currentAccount(version)) keywordStatus(false, done)
            } finally {
                keywordBusy = false
            }
        }
    }

    /**
     * "선택한 키워드 저장"(웹 #kwSave): 아직 저장하지 않은 것만 하나씩 저장한다.
     * 저장할 게 없으면 그 이유만, 5개를 넘기면 요청 없이 거절(서버 409와 같은 글).
     */
    fun saveSelectedKeywords() {
        val k = _state.value.keywords
        if (_state.value.user == null) {
            requestLogin(null)
            return
        }
        val pending = k.pendingSaves
        if (pending.isEmpty()) {
            keywordStatus(false, Msg.Res(if (k.terms.isEmpty()) Str.KW_ADD_FIRST else Str.KW_ALREADY_SAVED))
            return
        }
        if (k.saved.size + pending.size > KeywordRules.MAX_SAVED) {
            keywordStatus(true, Msg.Res(Str.KW_SAVE_MAX))
            return
        }
        keywordMutate(Msg.Res(Str.KW_SAVE_DONE)) {
            var result: ApiResult<SavedKeyword>? = null
            for (name in pending) {
                result = personal { api.saveKeyword(name) }
                if (result !is ApiResult.Ok) break
            }
            result
        }
    }

    /** 저장 키워드의 "아침 알림" 토글(웹 data-kw-alert). 전달 기기 연결은 웹에서 한다(화면 안내 kw_device_note) */
    fun setKeywordAlert(id: String, alerts: Boolean) =
        keywordMutate(Msg.Res(if (alerts) Str.KW_ALERTS_ON else Str.KW_ALERTS_OFF)) { personal { api.setKeywordAlert(id, alerts) } }

    /** 저장 키워드 삭제(웹 data-kw-delete) */
    fun deleteSavedKeyword(id: String) = keywordMutate(Msg.Res(Str.KW_DELETED)) { personal { api.deleteKeyword(id) } }

    /** "관심 키워드 · 알림 설정" 펼치기 · 접기(웹 <details>) */
    fun toggleKeywordSettings() = editKeywords { it.copy(settingsOpen = !it.settingsOpen) }

    /** 토스트 하나(웹 toast) */
    fun notify(toast: Toast, onAction: (() -> Unit)? = null) {
        _notices.trySend(Notice(toast, onAction))
    }
}
