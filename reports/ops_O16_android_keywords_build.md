# 제작 보고 — O16 Android 앱 키워드 탭(A단계)

2026-12-07. 기준: `plan/PLAN_ops_O16_android_keywords.md` · SPEC US-15/US-16/US-17 · PLAN.md D43.
사용자 지시: "안드로이드 어플이 웹 진도만큼 나가지 않았다면 안드로이드 어플도 업데이트 해줘" → 범위 질문에 **"키워드 탭 전체"** 선택.
**커밋 · 푸시 · 배포 0 · 운영 서버 호출 0 · 실기기 실행 0**(모든 시험은 가짜 전송). 서버 · 마이그레이션 · 새 패키지 · 새 권한 변경 0.

## 1. 무엇을 만들었나

| # | 내용 | 파일 |
|---|---|---|
| ① | 키워드 세 응답 모델 · 해석 | `data/Models.kt`(`PoolKeyword` · `KeywordPool` · `TimelineSource` · `TimelineEvent` · `TimelineResult` · `SavedKeyword`, `View.KEYWORDS`) · `data/ApiJson.kt` · `data/Json.kt`(`bool` · `strings`) |
| ② | 호출 6개 | `data/Api.kt`: `keywordPool` · `timeline`(공개 GET — 쿠키 0) · `keywords` · `saveKeyword` · `setKeywordAlert`(PATCH) · `deleteKeyword`. Origin 조건을 `method != "GET"`으로 일반화 |
| ③ | 순수 규칙(새 파일) | `data/KeywordRules.kt` 204줄: 고르기 검증 · 정규화 · 기간 프리셋 · 질의 꼴 · 결과 합치기 · 출처 걸러내기 · **빈 이유 4종** · 상태 글 |
| ④ | 화면 상태 · 동작 | `MainViewModel.kt`(+325줄): `KeywordsState` · `poolSeq` · `searchSeq` · `keywordBusy` + 동작 18개 |
| ⑤ | 화면(새 파일) | `ui/KeywordsScreen.kt` 510줄 + `ui/App.kt`(탭 내용) · `ui/Header.kt`(보기 전환 세 번째 탭) · `ui/Actions.kt`(동작 14개) · `ui/TestTags.kt`(이름 37개) |
| ⑥ | 문구 68 + 앱 전용 1 | `data/Texts.kt`(`Str` KW_*) · `res/values/strings_web.xml`(134 → 202) · `platform/StrRes.kt`(202 쌍) · `strings_app.xml`(`kw_device_note`) |
| ⑦ | 시각 · 오류 글 도우미 | `data/Dates.kt`(`KstDate.fmtMoment` — UTC `updatedAt`을 KST로) · `data/Texts.kt`(`Msg.At`) · `data/Messages.kt`(`statusText`) |
| ⑧ | 칩 색 5개 | `res/values/colors.xml`(`kw_color_0~4` = 웹 `.kw-color-0~4`) |
| ⑨ | 시험 3파일 + 기존 3파일 보강 + fixture 3개 | `ApiJsonKeywordTest` · `KeywordRulesTest` · `MainViewModelKeywordTest` / `IssueRankApiTest` · `WebStringsTest` · `ThemeContrastTest` / `keyword-pool.json` · `timeline.json` · `keywords.json` |

변경 규모: 수정 21파일(+885 −21, `MainViewModel.kt` +325 포함) · 새 파일 9개(제품 2 · 시험 3 · fixture 3 · 계획 1). 기존 기능 삭제 0.

## 2. 웹과 다르게 한 것(그리고 왜)

1. **기간 · 순서 · 보기를 `<select>` 대신 단추 줄로.** 글자는 웹 그대로(`최근 7일` · `최신순` · `주요 보도` …)이고 고른 값만 진한 알약으로 보인다. 모바일에서 `<select>` 대역은 Material 메뉴가 되는데, 그러면 웹에 없는 부품 · 색이 늘어난다.
2. **기간 `직접 선택`(날짜 2개 입력) 없음.** 계획 '안 하는 것'. 서버 상한 90일을 프리셋 3개가 덮는다.
3. **키워드 색은 저장 색 0~4만.** 저장하지 않은 임시 키워드는 점 없이 글자만(웹은 해시 색 `--kw-color`를 더 쓴다).
4. **고르지 않은 칩을 흐리게 하지 않고(웹 `opacity .55`) 고른 칩에 진한 테두리를 준다.** 투명한 글자를 새로 만들면 `ThemeContrastTest`의 "투명도는 잰 것만" 목록이 늘어난다(C11). 고름 여부는 `semantics { selected }`로도 읽힌다.
5. **오류 글은 웹 `.kw-error`(#b42318) 대신 Material `error` 색.** 이미 대비를 재고 있는 색이라 새 색 토큰을 들이지 않았다(이 보고 4절 줄 6에 `error/bg` 줄을 더함). 밝게 색은 #B3261E로 웹과 거의 같다.
6. **타임라인 날짜를 늘 카드 위에.** 웹은 넓은 화면에서 왼쪽 여백에 날짜 · 세로줄을 둔다(`.kw-timeline::before`). 앱은 웹 640 이하 배치 하나만 쓴다(태블릿 세로에서도 760 래퍼라 왼쪽 100px 여백이 아깝다).
7. **설정 판의 "로그아웃" 단추 없음.** 머리 계정 단추(640 초과) · 북마크 화면 "{이름} · 로그아웃"(640 이하)으로 이미 두 곳에 있고, 웹에 있는 글자(`로그아웃` 단독)를 새로 넣지 않아도 된다. 계정 줄은 `{이름}의 관심 키워드`만 보인다.
8. **알림 전달 기기 연결 UI 없음(앱 전용 안내 한 줄).** 계획 '안 하는 것' — 전달은 웹푸시라 FCM이 B단계다. 앱은 켜기 · 끄기만 `PATCH`로 보낸다.
9. **저장 목록(`GET /api/keywords`)도 키워드 화면에서만 부른다.** 웹은 로그인하면 바로 부르지만, 그러면 **키워드 탭을 열지 않는 사람에게 개인 조회가 생긴다**. 풀과 같은 규칙(계정당 한 번)으로 맞췄다. 기존 `MainViewModelAccountTest`의 "로그인 뒤 요청 = 북마크 · 폴더" 기대가 그대로 유지된다.
10. **되살린 탭이 키워드면 `start()`에서도 들어온 것으로 본다.** 프로세스가 죽었다 살아나면 `setView`를 거치지 않아 풀이 비어 있었다.

## 2.1 앱에만 있는 문구(`strings_app.xml` 규칙)

| 리소스 | 글 | 왜 웹에 없나 |
|---|---|---|
| `kw_device_note` | 알림 받을 기기는 웹 이슈랭크에서 연결해 주세요. 앱은 켜기·끄기만 저장합니다. | 전달이 웹푸시(`/api/keywords/device`)라 앱에는 연결할 구독이 없다. 앱은 `PATCH`로 켜기 · 끄기만 보낸다 — FCM은 B단계 |

그 밖 키워드 글 68개는 모두 `ex12/public/keywords.js`(탭 글 `키워드`만 `index.html`)에 그대로 있고 `WebStringsTest`가 조각마다 대조한다.

## 3. 안전하게 만든 부분

- **쓰기는 세 개뿐**(`POST /api/keywords` · `PATCH /api/keywords/{id}` · `DELETE /api/keywords/{id}`)이고 모두 `Origin`을 붙인다. 서버는 GET이 아닌 모든 요청에 같은 출처를 요구한다 — 조건을 `method != "GET"`으로 바꿔 PATCH가 403이 되지 않게 했고, 그 규칙을 `IssueRankApiTest`가 길마다 확인한다.
- **공개 두 경로에는 쿠키를 보내지 않는다**(`session = false`). 로그인한 뒤에도 풀 · 타임라인 요청에 `Cookie`가 없다(위젯과 같은 규칙).
- **개인 자료는 메모리에만.** `KeywordsState`는 `SavedStateHandle`에 들어가지 않고(저장되는 것은 날짜 · 탭뿐), `toString()`은 개수만 찍는다(저장 키워드 이름 · 검색어 · 결과 제목 0).
- **URL · 본문에 넣는 값은 모두 인코딩.** 키워드 이름은 `encodeURIComponent`로 쿼리에, id는 경로 조각에 넣는다(`k/1 2` → `k%2F1%202`).
- **오래된 응답 버리기.** 풀 · 검색 각각 요청 번호(`poolSeq` · `searchSeq`)를 쓰고, 개인 API는 기존 `authVersion` + `personal {}` 규칙을 그대로 탄다(401 = 로그아웃 + "로그인이 필요합니다").
- **상한을 앞에서 막는다.** 2~40자 · 최대 3개는 요청 전에, 저장 5개는 요청 전에 거절(서버 409 글과 같은 글). 서버가 보낸 409 글은 그대로 보인다.
- **요청 수.** 탭에 처음 들어올 때 풀 1 + (로그인했으면) 저장 목록 1. 같은 기간 단추를 다시 눌러도 0, 같은 필터 값을 다시 골라도 0. 검색 · 더 보기는 누름 1회 = 요청 1회.

## 4. 검증 결과

| 줄 | 방법 | 결과 |
|---|---|---|
| 1 | `ApiJsonKeywordTest`(7) — 풀 · 타임라인 · 저장 키워드 해석, 모르는 섹션 버림, `summary` null, 칸 빠짐 · 형식 틀림 31가지 | **OK** |
| 2 | `KeywordRulesTest`(8) — 고르기 판정 순서 · 정규화(NBSP · 전각 · 제어문자) · 기간 셈 · 질의 꼴 · 합치기 · 출처 걸러내기 · 빈 이유 4종 · 상태 글(웹 글자와 맞댐) | **OK** |
| 3 | `MainViewModelKeywordTest`(8) — 탭 진입 1회 · 재진입 0 · 해시 · 되살린 탭 · 기간 단추 · 늦게 온 응답 버림 · 검색 · 더 보기 커서 · 실패 글 | **OK** |
| 4 | 같은 시험 — 비로그인 저장 = 로그인 창 · 201 뒤 목록 다시 받기 · 409 서버 글 · 알림 PATCH · 삭제 204 · 401 로그아웃 토스트 · 계정 바뀜 비움 | **OK** |
| 5 | `IssueRankApiTest` 새 줄 — PATCH Origin · 공개 경로 쿠키 0 · 세션 경로 쿠키 · 이름 · id 인코딩 · 본문 칸 | **OK** |
| 6 | `WebStringsTest` · `StrResTest` — 키워드 글 68개가 `keywords.js`에 그대로, 기존 133개 대조와 금지 낱말(`알림`만 허용) 유지 | **OK** |
| 7 | `gradlew clean testDebugUnitTest lintDebug assembleDebug` | **OK — 단위 195/195 · lint 새 지적 0(기존 8건 그대로) · debug APK 생성** |
| 8 | 계측 · 실기기(폭 360/태블릿 · 다크 · 탭 3개 넘침 · 실제 PATCH) | **SKIP — 기기 줄(사용자)** |

- 단위 시험은 O16 전 171개 → **195개**(+24). `compileDebugAndroidTestKotlin`도 통과(계측 시험은 기기가 있어야 돌아가므로 실행은 안 함).
- lint 8건은 모두 기존 항목(`OldTargetApi` · `DataExtractionRules` · `UnusedResources` badge.png · `NotShrinkingResources` · `UseKtx` 4)이고 오류 0. 작업 중 새로 생긴 `ModifierParameter` 1건은 `KwChip`의 인자 순서를 고쳐 없앴다.

## 5. 겪은 문제

1. **풀 · 타임라인의 `updatedAt`은 UTC(`toISOString()`)인데 랭킹은 `+09:00`.** 기존 `fmtUpdated`에 그대로 넣으면 9시간 틀린 시각을 보인다(웹은 `toLocaleString`이 옮겨 준다). `KstDate.fmtMoment` + `Msg.At`을 더해 글로 만들 때 한 번만 옮긴다 — 시험이 "마지막 갱신 12.7 오후 1:31"로 고정한다.
2. **`KstDate.addDays`가 `Long`을 받아 컴파일 실패.** `-(period.days - 1).toLong()`.
3. **로그인 뒤 `GET /api/keywords`가 늘어 기존 계정 시험이 깨졌다.** 기대값을 고치는 대신(요청이 는 것 자체가 문제) 저장 목록 조회를 키워드 화면으로 미뤘다(2절 ⑨).
4. **`ThemeContrastTest`가 투명도 쓰임을 목록으로 못 박고 있어** 더 보기 단추의 `alpha(0.5)`와 칩 흐림 두 곳이 걸렸다. 투명도를 쓰지 않는 쪽으로 바꿨다(2절 ④ · 더 보기는 찾는 중이면 ViewModel이 무시).
5. **항목 `days` 최소값 판정.** openapi는 `minimum: 2`(하루만 오른 키워드는 서버가 뺀다)지만 해석에서는 `>= 1`만 본다 — 업무 규칙이 B단계에서 느슨해질 때 앱이 목록 전체를 거절하는 쪽이 더 나쁘다. 시험에 그 이유를 적었다.
6. **널 수 있는 칸은 "없음"과 "null"을 구별하지 않는다**(`firstDate` · `lastDate` · `updatedAt` · `nextCursor`). 웹 `data.firstDate`와 같은 처리라 그대로 뒀고, 시험의 '칸 빠짐' 사례는 필수 칸(`events`)으로 바꿨다.

## 6. 남은 것 · 권고

- **기기 줄(사용자)**: ① 폭 360 · 태블릿 가로에서 탭 3개 + 북마크 + 계정이 머리에 들어가는지(넘치면 `Header`의 `narrow` 간격을 손봐야 한다) ② 다크 ③ 키워드 칩 색 5개가 어둡게에서 보이는지 ④ **실기기에서 `PATCH`**(JVM `HttpURLConnection`은 PATCH를 막지만 Android는 OkHttp 기반이라 된다 — 가짜 전송으로는 확인할 수 없는 유일한 길) ⑤ 풀 목록 품질.
- **운영 쪽 선행 조건**: 마이그레이션 0009가 운영 DB에 적용되기 전에는 `GET /api/keyword-pool`이 DB 오류를 낸다 → 앱은 "키워드를 불러오지 못했습니다 + 기간 단추로 다시 시도해 주세요."를 보인다(정상 동작). 0009 적용 · 배포 · 메우기는 O15의 사용자 줄이다.
- **B단계 후보**: FCM 알림 전달, 기간 직접 선택, 임시 키워드 색, 저장 목록 자동 새로고침(지금은 계정당 한 번 + 쓰기 뒤).
- **계측 시험 추가 후보**: 키워드 탭 진입 → 풀 목록 → 칩 추가 → 결과 · 더 보기, 저장 · 알림 · 삭제, 넘침 검사(`AccountTestSupport.textWidthOverflow`)에 키워드 화면 포함.
