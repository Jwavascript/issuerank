# 검토 보고 — O16 Android 앱 키워드 탭(A단계)

2026-12-07. 대상: `plan/PLAN_ops_O16_android_keywords.md` · `reports/ops_O16_android_keywords_build.md`와 그 코드.
**이 글은 같은 세션에서 만든 사람이 이어 한 순차 검토이며 독립 심사가 아니다**(독립 심사는 새 세션 · `agent_prompts/3_judge_agent.md`).
판정: **A단계 코드 완료 · 기기 줄 미확인**. 확정 위반 0 · 검토에서 고친 것 3 · 권고 7 · 남은 위험 5.

## 1. 계획 대조

| 계획 항목 | 코드 | 판정 |
|---|---|---|
| `View.KEYWORDS` + 머리 보기 전환 세 번째 탭(웹처럼 아이콘 없음) | `Models.kt` · `Header.kt`(`SwitchTab(icon: ImageVector?)`) | OK |
| 뒤로 = 이슈맵 | `App.kt` `BackHandler(enabled = state.view != View.MAP)` — 새 화면에도 그대로 | OK |
| 탭에 처음 들어올 때만 풀 조회 | `setView` → `enterKeywords()` + `poolLoaded`, `start()`의 되살린 탭 포함 | OK(시험 3) |
| 풀 기간 7 · 30, 기본 30 | `KeywordRules.POOL_DAYS` · `DEFAULT_POOL_DAYS` · 그 밖 값은 요청 0 | OK |
| 빈 이유 4종 구별(AC-17-4 순서) | `KeywordRules.poolStatus` | OK(시험 2 — 웹 글자와 맞댐) |
| 2~40자 · 제어문자 · 정규화 중복 · 최대 3개 | `KeywordRules.add`(길이 → 중복 → 상한) | OK |
| `q` 여러 개 + from · to · order · mode(+cursor) · id로 합치기 | `KeywordQuery.search()` · `KeywordRules.merge` | OK |
| 서버 순서 그대로 | 앱에 정렬 코드 없음(`items`를 그대로 씀) | OK |
| 풀 · 검색 각각 요청 번호 | `poolSeq` · `searchSeq` | OK(늦게 온 응답 시험) |
| 계정 바뀜 = 고른 키워드 · 결과 비움 · 저장 목록은 `personal()` | `applyUser`의 `switched` 분기 | OK |
| **PATCH도 Origin** | `Api.kt` `if (method != "GET")` | OK(시험 5) |
| 저장 상한 409 글 그대로 | `Messages.statusText` | OK |
| 알림 안내 = 앱 전용 글 1개 | `strings_app.xml` `kw_device_note` | OK |
| 그 밖 모든 글 = `keywords.js` 그대로 + `WebStringsTest` 원본에 추가 | 68개 전수 대조 · 기존 133개 대조 유지 · `알림` 허용 범위 못 박음 | OK |
| 서버 · 마이그레이션 · 패키지 · 권한 변경 0 | `git status`에 `ex12/` · `AndroidManifest` · `build.gradle.kts` 변경 없음 | OK |

## 2. 검토에서 고친 것

1. **`search()`가 '찾는 중'을 남겨 둘 수 있었다.** 검색이 돌고 있는 동안 키워드를 모두 빼면 새 요청은 안 나가고(안내만) 앞 응답은 번호가 달라 버려지므로 `searching`이 참으로 굳었다. 더 보기 단추를 막는 값이라 영향은 작지만, 안내로 끝나는 길에서 `searching = false`로 내리고 시험 한 줄을 더했다.
2. **`KwChip`의 인자 순서**(lint `ModifierParameter`): `modifier`가 첫 선택 인자여야 한다. 고쳐서 lint 새 지적 0.
3. **`WebStringsTest`의 주석 "그 세 문구"**가 실제 다섯 개와 어긋나 있었다 — 글자만 맞춤(단정은 그대로).
4. (코드 밖) **PLAN.md D42의 설명 문구 "보도일수 순"**을 "랭킹에 오른 날수(수집일 기준) 순"으로 맞췄다 — O15 검토에서 openapi · 화면 · 계획서를 고칠 때 빠진 자리다. 사용자 지시 인용은 그대로 두었고 동작 변경 0.

## 3. 직접 다시 확인한 것(보고를 믿지 않고)

- `gradlew clean testDebugUnitTest lintDebug assembleDebug` 재실행 — **195/195 · lint 8건(모두 기존) · APK 생성**. 시험 수는 `test-results/*.xml`의 `<testcase>`를 세어 확인했다.
- `compileDebugAndroidTestKotlin` 통과 — 계측 시험이 새 `View` 값 때문에 깨지지 않았다.
- 공개 경로 쿠키 0: `IssueRankApiTest`가 **로그인한 뒤** 풀 · 타임라인을 불러 `Cookie` · `Origin`이 없음을 본다(머리 목록을 눈으로도 확인).
- 개인 자료 흘림: `KeywordsState.toString()`은 개수만 찍고, `SavedStateHandle`에 들어가는 값은 `view` · `date`뿐임을 `MainViewModel`에서 확인.
- 문구: `strings_web.xml` 202 = `Str` 202 = `StrRes` 202(`StrResTest` · `strEnumAndXmlHaveTheSameNames`). 키워드 68개는 `keywords.js` 없이는 대조에 실패하는 것까지 확인(원본을 넓힌 것이 기존 대조를 느슨하게 만들지 않았다).

## 4. 권고(다음 세션 · 사용자 줄)

1. **실기기 `PATCH`가 이번 범위의 유일한 '시험으로 못 막는 길'이다.** JVM `HttpURLConnection`은 PATCH를 거절하므로 단위 시험은 가짜 전송으로만 지난다. 기기에서 알림 토글 한 번이 200으로 돌아오는지 꼭 보고, 실패하면 `X-HTTP-Method-Override` 같은 우회가 아니라 `HttpTransport` 구현 교체로 다루는 게 맞다(서버는 PATCH만 받는다).
2. **머리 넘침.** 탭이 2개 → 3개가 됐다. 폭 360에서 로고 글자가 숨고 계정 단추도 숨지만(`narrow`), 전환 알약 3개 + 북마크 알약이 한 줄에 들어가는지는 기기로 봐야 한다. 넘치면 `tiny`/`narrow`의 좌우 여백(10 · 12dp)을 먼저 줄일 것.
3. **마이그레이션 0009 전에는 풀 API가 DB 오류**다. 앱은 오류 글을 보이지만 사용자는 "앱이 고장났다"로 읽는다 → 0009 적용(O15 사용자 줄, daily 전)을 앱 배포보다 먼저 하는 게 좋다.
4. **저장 목록 새로고침 시점.** 지금은 계정당 한 번 + 쓰기 뒤다. 웹에서 저장 · 삭제한 것이 앱에 바로 보이지 않는다(탭을 다시 열어도 그대로). 웹과 같게 하려면 '화면에 들어올 때마다'로 바꿔야 하는데 그만큼 개인 조회가 는다 — B단계에서 사용자에게 물어 정할 것.
5. **풀 항목 `variants`를 화면에 쓰지 않는다**(웹도 안 쓴다). 표기 합치기가 엉뚱하게 묶였을 때 앱에서는 알 수 없으니, 품질 확인은 웹이나 API 응답으로 할 것.
6. **계측 시험이 아직 키워드 화면을 전혀 돌리지 않는다.** 넘침 검사(`textWidthOverflow`)도 이 화면을 보지 않는다 — 기기 줄을 돌릴 때 함께 더하는 것이 가장 값싸다.
7. **`KW_SOURCES`의 개수는 걸러내기 전 수**(웹과 같음). `javascript:` 같은 출처가 섞이면 "출처 · 원문 2건"인데 목록에 1건만 보인다. 서버가 그런 URL을 주지 않으므로 그대로 뒀지만, 기기에서 숫자와 목록이 어긋나 보이면 이 자리다.

## 5. 남은 위험

- **기기에서만 드러날 것**(판정 SKIP): PATCH · 머리 넘침 · 다크에서 칩 색 5개 · 글자 배율 1.3에서 단추 줄 넘침 · 풀 목록이 60개일 때 스크롤 길이.
- **웹이 바뀌면 조용히 어긋날 곳**: `keywords.js`의 글자를 고치면 `WebStringsTest`가 바로 잡아내지만, **동작**(예: 상한 3 → 5, 기간 프리셋 추가)이 바뀌면 앱은 모른다. 숫자는 `KeywordRules`의 상수 한 곳에 모아 뒀다.
- **`days` 최소값**: openapi `minimum: 2`를 해석에서 막지 않는다(제작 보고 5절 ⑤). 서버가 1을 주면 앱은 "1일 랭킹"으로 그린다 — 거절보다 낫다고 판단한 것이고, 판단이 바뀌면 `ApiJson.poolKeyword` 한 줄이다.
- **빈 입력으로 "키워드 추가"**를 누르면 앱은 상태 줄에 "키워드는 2~40자로 입력해 주세요"를 보인다. 웹은 브라우저가 `required`로 막아 아무 글도 보이지 않는다 — 글은 웹 것이지만 보이는 때가 다르다.
- **대비**: 칩 색 점 5개는 '장식'으로 봤다(이름 글자가 바로 옆에 있다 — 섹션 범례 점과 같은 결). 이 판단이 틀리면 `ThemeContrastTest`에 3:1 줄을 더하고 `Contrast.reach`로 보정해야 한다.

## 6. 판정

- **PASS 보류** — 줄 1~7 OK · 줄 8(기기) SKIP. 기기 줄이 OK면 A단계 완료로 본다.
- 커밋 · 푸시 · 배포는 사용자 요청 때만(이번 세션에서 하지 않음).
