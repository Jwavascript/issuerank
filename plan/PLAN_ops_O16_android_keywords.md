# PLAN_ops_O16 — Android 앱 키워드 탭(웹 O13·O14·O15 따라잡기)

사용자 지시(2026-12-07): "안드로이드 어플이 웹 진도만큼 나가지 않았다면 안드로이드 어플도 업데이트 해줘" →
범위 질문에 **"키워드 탭 전체"** 선택. 근거 US-15(Android 앱) · US-16(관심 키워드 타임라인) · US-17(키워드 풀).

## 측정한 격차

| 웹 | 앱 | 판정 |
|---|---|---|
| 탭 4개(이슈맵 · 랭킹 · 북마크 · **키워드**) | 3개(`View` = MAP · LIST · BOOKMARKS) | **키워드 탭 없음** |
| `/api/keyword-pool` · `/api/timeline` · `/api/keywords(/{id})` | 안 씀 | **기능 없음** |
| `/api/push/subscriptions` · `/api/keywords/device` (웹푸시) | 안 씀 · FCM 없음 | B단계(아래) |
| `/api/card*` | 안 씀 | 운영자용 — 앱에 넣지 않음 |

## 이번 범위 (A단계)

- **키워드 풀**: 최근 7일 · 30일 단추, 항목(이름 · 랭킹 날수 · 사건 수 · 섹션), 누르면 비교에 넣기. 로그인 불필요.
- **타임라인 검색**: 키워드 최대 3개 비교, 기간 프리셋(7 · 30 · 90일), 순서(최신순 · 오래된 순), 보기(주요 보도 · 관련 보도 전체), `더 보기`(cursor), 저장 범위 · 수집 실패 안내.
- **관심 키워드**: 목록 · 저장(최대 5개) · 삭제 · 아침 알림 켜기/끄기. 로그인 필요.
- **서버 변경 0 · 새 패키지 0 · 새 권한 0 · 마이그레이션 0.** 기존 공개 · 세션 API만 그대로 부른다.

## 안 하는 것(이유)

| 안 하는 것 | 이유 |
|---|---|
| 네이티브 알림 전달(FCM) | Firebase 프로젝트 · `google-services.json`이 사용자 줄이고, 서버에 FCM 발송 경로를 새로 넣어야 한다. 앱에서는 알림 **켜기/끄기**만 서버에 보내고, 전달은 "웹에서 이 기기를 연결해 주세요"로 안내한다 → B단계 |
| 기간 `직접 선택`(시작 · 끝 날짜 입력) | 서버 상한 90일을 프리셋 3개가 덮는다. 모바일에서 날짜 2개 입력은 품이 크고 parity의 핵심이 아니다 |
| 키워드 색(웹 `--kw-color` 해시 색) | 웹은 저장 색(0~4) + 임시 해시 색을 쓴다. 앱은 **저장 색 0~4만** 쓰고 임시 키워드는 글자만(대비 규칙 `ThemeContrastTest`를 새 색으로 늘리지 않으려고) |
| 출처 목록 펼치기 안의 링크 색 · `fingerprints` 표시 | 웹도 화면에 쓰지 않는다(중복 판정용) |

## 규칙과 구현 기준

| 항목 | 확정 기준 |
|---|---|
| 화면 | `View.KEYWORDS("keywords")` 추가. 머리 보기 전환의 **세 번째 탭 `키워드`**(웹 `.switch` 3번째 단추와 같은 자리, 웹처럼 아이콘 없음). 뒤로 = 이슈맵 |
| 첫 조회 | 키워드 탭에 **처음 들어올 때 한 번만** 풀을 부른다(웹 `keywordUI.entered()` + `poolLoaded`). 다른 탭만 보는 사람에게 조회를 일으키지 않는다 |
| 풀 기간 | 7 · 30만(서버가 그 둘만 받음). 기본 30 |
| 빈 이유 | 응답의 `firstDate` · `events` · `taggedEvents` · `items`로 **4가지를 구별**해 서로 다른 글을 보인다(AC-17-4와 같은 순서) |
| 키워드 고르기 | 2~40자 · 제어문자 금지 · 정규화(NFKC + 소문자 + 공백 하나) 중복 금지 · 최대 3개. 넘치면 웹과 같은 글 |
| 검색 | `q` 여러 개 + `from` · `to` · `order` · `mode`(+ `cursor`). 응답 `items`를 **id로 합쳐** 중복 제거(웹 `new Map`과 같음) |
| 정렬·순서 | 서버 순서 그대로. 앱이 다시 정렬하지 않는다(D16과 같은 규칙) |
| 오래된 응답 | 풀 · 검색 각각 요청 번호(웹 `poolRequest` · `request`). 마지막 요청만 그린다 |
| 계정 바뀜 | 로그인 · 로그아웃이면 고른 키워드 · 결과 · 커서를 비운다(웹 `refreshUser`). 저장 목록은 `personal()` 규칙(401 = 로그아웃 + "로그인이 필요합니다") |
| 쓰기 | 저장 `POST /api/keywords` · 알림 `PATCH /api/keywords/{id}` · 삭제 `DELETE /api/keywords/{id}`. **`PATCH`도 `Origin`을 붙인다**(서버가 GET이 아닌 모든 요청에 같은 출처를 요구) |
| 저장 상한 | 서버 409(5개 · 중복)의 글을 그대로 토스트한다(앱이 따로 셈하지 않음) |
| 알림 안내 | 앱에만 있는 글 1개: 알림을 받으려면 웹에서 이 기기를 연결해야 한다는 안내(`strings_app.xml`) |
| 문구 | 그 밖 모든 글은 **`ex12/public/keywords.js`의 글자 그대로**. `WebStringsTest`의 대조 원본에 `keywords.js`를 더한다(위젯 때 `widget.js`를 더한 C9와 같은 처리) |

## 문구 시험 손보기(필요한 변경)

1. `WebStringsTest.SOURCES`에 `ex12/public/keywords.js` 추가 — 키워드 글의 원본.
2. `nonWidgetStrings_stillMatchTheFirstTwoPagesAlone`의 고정 수 `133`은 그대로 두고, 새 키워드 문구는 `KEYWORD_KEYS`로 빼서 "기존 133개 대조가 느슨해지지 않았다"를 **그대로 유지**한다.
3. `excludedTopicsAreNotHere`의 금지 낱말에서 **`알림`만 키워드 문구에 허용**한다(앱 v1에는 알림이 없었지만 이제 키워드 알림 토글이 있다). `앱 설치` · `카드를` · `위젯` · `Analytics` · `링크를 복사`는 **그대로 금지**.

## 구현 순서

1. `data/Models.kt` · `data/ApiJson.kt` · `data/Api.kt`(+ `Origin` 조건 `method != "GET"`) — 모델 · 해석 · 호출.
2. `data/KeywordRules.kt`(새 파일, 순수): 고르기 검증 · 정규화 · 기간 프리셋 · 결과 합치기 · 빈 이유 고르기 · 상태 글 고르기.
3. `MainViewModel` + `UiState`에 `KeywordsState` 한 칸(풀 · 고른 키워드 · 결과 · 필터 · 저장 목록 · 진행 상태).
4. `ui/KeywordsScreen.kt`(새 파일) + `Header`(세 번째 탭) + `App.kt`(화면 연결) + `TestTags`.
5. 문구: `Str` · `strings_web.xml` · `strings_app.xml` · `StrRes` + 위 문구 시험 손보기.
6. 단위 시험(JVM): `ApiJsonKeywordTest` · `KeywordRulesTest` · `MainViewModelKeywordTest` + 기존 `WebStringsTest` · `StrResTest` 통과.
7. `gradlew testDebugUnitTest` · `lintDebug` · `assembleDebug` → 제작 보고 → 같은 세션 검토 → SPEC AC-15-7 · 8 · PLAN D43 · HANDOFF 갱신.

## 검증 방법

| 줄 | 근거 | 방법 | 기대 |
|---|---|---|---|
| 1 | AC-15-7 | `ApiJsonKeywordTest`: 풀 · 타임라인 · 저장 키워드 응답을 openapi 예시 꼴로 해석 · 칸 빠짐 · 형식 틀림 · 모르는 섹션 · `summary` null | 계약대로 해석하고 틀린 모양은 `BAD_RESPONSE` |
| 2 | AC-15-7 | `KeywordRulesTest`: 2자 미만 · 41자 · 제어문자 · 중복(정규화) · 4번째 · 결과 합치기(같은 id) · 기간 프리셋 날짜 셈 · 빈 이유 4종 · 상태 글 | 웹 `keywords.js`와 같은 판정 |
| 3 | AC-15-7 | `MainViewModelKeywordTest`(가짜 전송): 탭 진입 1회 조회 · 재진입 0회 · 기간 단추 재조회 · 늦게 온 앞 응답 버림 · 검색 · 더 보기 커서 · 실패 토스트 | 웹과 같은 횟수 · 순서 |
| 4 | AC-15-8 | 같은 시험: 비로그인 저장 시도 = 로그인 창 · 저장 201 → 목록 다시 받기 · 409 글 토스트 · 알림 PATCH · 삭제 204 · 401이면 로그아웃 + "로그인이 필요합니다" · 로그아웃하면 고른 키워드 비움 | `personal()` 규칙과 같음 |
| 5 | 보안 | `IssueRankApiTest`에 줄 추가: `PATCH`에 `Origin` 있음 · 쿠키는 그 출처만 · 공개 두 경로는 쿠키 없이도 됨 · 키워드 이름이 URL 쿼리에 들어갈 때 인코딩 | 헤더 · 인코딩 규칙대로 |
| 6 | 문구 | `WebStringsTest` · `StrResTest` | 키워드 글 전부가 `keywords.js`에 그대로 있고, 기존 133개 대조와 금지 낱말(알림 제외)은 그대로 |
| 7 | 회귀 | `gradlew testDebugUnitTest` · `lintDebug` · `assembleDebug` | 기존 시험 전부 통과 · lint 0 · 빌드 통과 |
| 8 | 화면(기기) | 계측 시험 · 실제 기기 확인(폭 360/태블릿 · 다크 · 탭 3개 넘침) | **SKIP — 기기 줄(사용자)**. 이번 세션은 JVM 시험까지 |

## 실행 예산 · 환경

- 운영 서버 호출 **0**(모든 시험은 가짜 전송). newsdata · OpenAI · DB 쓰기 0. 커밋 · 푸시는 사용자 요청 때만.
- Windows · 기존 Gradle · SDK. 새 패키지 · 판 변경 없음.
- 보고: `reports/ops_O16_android_keywords_build.md` / `..._judge.md`. 같은 세션 순차 검토이며 **독립 심사로 표현하지 않는다**.
