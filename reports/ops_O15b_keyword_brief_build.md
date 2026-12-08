# 제작 보고 — ops O15 B단계 키워드 해설글 (2026-12-07)

기준: `plan/PLAN_ops_O15b_keyword_brief.md` · SPEC US-17/AC-17-6~9 · PLAN.md 운영 D44 · 초안 `plan/PRODUCT_PROPOSAL_keyword_analysis.md`.
사용자 지시: "수치 그래프보다 그 키워드에 대한 전문가적인 분석을 쉽게 풀어쓴 글이 읽고 싶은거야" + 결정 4건(배경 지식 칸 분리 허용 · 모델 `gpt-6.1-terra` · 600~900자 · B 먼저).

## 1. 무엇을 만들었나

| 갈래 | 파일 | 한 줄 |
|---|---|---|
| 순수 규칙 | `ex12/server/brief.ts`(새) | 근거 고르기 · 재료 부족 판정 · 입력 줄 · 응답 검증 · 숫자 계산 · 길이 · 대상 차례 · 조회 입력 · 내려줄 모양 |
| AI 호출 | `ex12/server/ai.ts` | `BRIEF_MODEL = 'gpt-6.1-terra'` · 해설 전용 지시문 · zod 스키마 · `writeBrief`(토큰 수 함께 돌려줌) |
| 실행 묶기 | `ex12/server/brief-run.ts`(새) | 풀 조회 → 대상 차례 → 입력 → 호출 → 검증 → 저장, 상한 · 건너뜀 · 실패 격리 |
| 명령 | `ex12/server/analyze.ts`(새) · `package.json` | `npm run analyze [-- --count N]`(0~30, **기본 0**) |
| 하루 실행 | `ex12/server/steps.ts` | 네 번째 단계 `analyze`(옵션 `--count`), 맨 뒤 |
| 저장 | `ex12/server/db/schema.ts` · `drizzle/0010_keyword_analyses.sql` · `ex12/server/db/keywords.ts` · `ex12/server/keyword-store.ts` | 추가 전용 · 불변 표 `keyword_analyses` + 읽기 1 · 있는지 1 · 넣기 1 |
| 조회 | `ex12/server/routes/keywords.ts` · `ex12/server/app.ts` · `ex12/openapi.yaml`(0.9.0 → 0.10.0) | 공개 `GET /api/analysis?keyword=&days=7\|30` |
| 화면 | `ex12/public/keywords.js` · `keywords.css` | 검색 결과 위 해설 칸 · 근거 단추 → 아래 그 보도 |
| 0010 적용 | `ex12/server/analyses-migration.ts`(새) · `ex12/tools/migrate-analyses.ts`(새) · `.github/workflows/migrate-analyses.yml`(새) | 0008 · 0009와 같은 절차의 수동 워크플로 |
| 시험 | `test/brief.test.ts` · `brief-run.test.ts` · `analysis-api.test.ts` · `brief-ui.test.ts` · `analyses-migration.test.ts`(모두 새) + `daily.test.ts` · `terms-migration.test.ts` · `helpers/keyword-fixture.ts` 보강 | +78 |

해설 한 편의 칸: **현황 한 줄 · 이 주제 알아두기(배경 2~3문장 + 용어 풀이 0~3) · 흐름 3~5단계 · 쟁점 0~3 · 아직 확인되지 않은 것 0~3 · 숫자 한 줄 · 한계 한 줄**.

## 2. 초안·계획에서 바꾼 것과 이유

| # | 초안/계획 | 이번 구현 | 이유 |
|---|---|---|---|
| 1 | "숫자가 중심, AI는 숫자에 설명만"(초안 2절) | **글이 중심**, 숫자는 코드가 센 한 줄 | 사용자 지시. 숫자를 AI가 말하지 못하게 하는 금지는 그대로 지켰다 |
| 2 | 입력은 수집 자료뿐(초안 7절 1항) | 배경 · 용어 칸만 모델의 일반 지식 허용 | 사용자 결정. 대신 그 칸은 **숫자 든 문장을 코드가 버리고** 꼬리표를 붙여 격리했다 |
| 3 | 분석 앞단에 `verifyRelated` AI 판정(초안 7절 2항) | **사건 제목 일치**라는 코드 규칙 | 호출·비용이 키워드마다 2배가 된다. 초안이 든 혼입 사례(`삼성전자` → `학교 비정규직 총파업`)는 설명문 일치가 원인이라 제목 규칙으로 막힌다. 실측에서 이 규칙으로 안 걸리는 혼입이 보이면 그때 넣는다(권고) |
| 4 | 안내 4종(계획) | **3종**(아직 없음 · 조회 실패 · 키워드 2개 이상) | "재료 부족"을 따로 알리려면 로그인 없는 공개 조회마다 30일 기사를 다시 읽어야 한다. 한 문구에 `근거가 3건 미만이면 만들지 않습니다`를 넣어 거짓말하지 않으면서 합쳤다 |
| 5 | `daily.yml`에 `--count 0` 넣기(계획) | **워크플로를 고치지 않음** | 인수를 주지 않으면 `analyze` 기본값이 0이다. 운영 워크플로를 건드리지 않는 쪽이 안전하고, 켜는 것은 한 줄 추가다(주석만 갱신) |
| 6 | (계획에 없던 것) | 0010 적용 가드 + `migrate-analyses` 워크플로 | 없으면 사용자가 0010을 올릴 안전한 길이 없다. 0009 가드를 **대상만 바꿔** 그대로 옮겼다 |
| 7 | 현황(headline)은 다른 칸과 같은 취급 | 현황이 없거나 근거가 없으면 **저장하지 않음** | 현황 한 줄이 없는 해설은 읽을 수 없다. 계획의 "흐름 전멸이면 저장 안 함"보다 한 단계 엄격하다 |

## 3. 안전하게 만든 부분

- **비용**: `--count`가 그 실행의 AI 호출 상한이자 저장 상한이고 **기본값 0**이다. `input_hash`가 같으면 호출 0. 근거 3건 미만이면 호출 0. `gpt-6.1-terra`는 `BRIEF_MODEL`에만 있고 묶기·요약·메우기는 `gpt-6-luna` 그대로다(시험으로 고정).
- **환각**: 글 칸 네 개는 항목마다 근거 사건 번호를 요구하고, 입력에 없는 번호가 붙은 항목은 **그 항목만** 버린다. 배경·용어 칸은 숫자 든 문장을 버린다. 숫자는 AI 출력에서 받지 않는다.
- **비밀값 · 개인 자료**: 실행 출력은 키워드 이름 · 기간 · 상태 · 글자 수 · 근거 수 · 토큰 수뿐이고 오류 객체 · 환경 변수 · 글 본문 · 기사 제목을 찍지 않는다. 조회 응답에 정규화 키 · 입력 해시 · 토큰 수가 없다. 해설은 계정과 무관하다(개인 자료 0).
- **DB**: 0010은 표 하나 + RLS + 인덱스 하나이고 **FK가 없다**(이슈가 지워져도 글이 남는다). 행을 UPDATE · DELETE 하는 코드가 없고 `onConflictDoNothing`으로 넣기만 한다. 적용은 기존 표를 잠그고 내용 해시를 전후 대조한 뒤에만 이력을 남긴다.
- **화면**: AI 글 전부 escape, `AI가 작성한 해설입니다 … 앞으로의 전망·투자 판단은 담지 않습니다`를 늘 보인다.

## 4. 검증 결과

| 줄 | 근거 | 방법 | 결과 |
|---|---|---|---|
| 1 | AC-17-6 | `test/brief.test.ts` 근거 고르기 · 순서 · 기간 · 재료 부족 · 번호 · 입력 줄 · 숫자 · 해시 | **PASS**(25) |
| 2 | AC-17-6 | 같은 파일의 응답 검증(없는 번호 · 전멸 · 현황 없음 · 숫자 든 배경 · 상한 · 중복 id · 길이) | **PASS** |
| 3 | AC-17-7 | `test/brief-run.test.ts` 가짜 AI로 상한 · 30일 먼저 · 재실행 호출 0 · 재료 부족 · 실패 격리 · 토큰 합 | **PASS**(14) |
| 4 | 보안 | 같은 파일의 `analyze.ts` 출력 꼴 검사 + 결과 줄 필드 검사 | **PASS** |
| 5 | AC-17-7 | `test/analyses-migration.test.ts` 0009↔0010 snapshot 대조 · SQL · 가드 · 워크플로 출력 | **PASS**(10) |
| 6 | AC-17-8 | `test/analysis-api.test.ts` 기본값 · days · 400 · item null · no-store · 정규화 · 최신 1건 · 비공개 칸 | **PASS**(8) |
| 7 | AC-17-9 | `test/brief-ui.test.ts` 부르는 때 · 캐시 · 그리기 · 꼬리표 · escape · 안내 3종 · 근거 단추 · CSS 줄바꿈 | **PASS**(21) |
| 8 | 회귀 | `npx vitest run` → **523/523**, `npm run build`(next build + tsc) | **PASS** |
| 9 | 모델 | 기존 `MODEL` 사용처 불변 · 해설만 `BRIEF_MODEL` | **PASS**(시험으로 고정) |
| 9-1 | 회귀(앱) | `keywords.js`에 글이 늘어 Android `WebStringsTest`가 깨지지 않는지 — `cleanTestDebugUnitTest testDebugUnitTest`(Gradle이 그 파일을 입력으로 추적하지 않아 강제 재실행) | **PASS** — Android 단위 195/195 · 실패 0 |
| 10 | DB | 0010을 실제 PostgreSQL에 적용 | **SKIP** — 이 PC에 DB 없음(`ex12/.env`는 빈 파일). 사용자 줄 |
| 11 | 실제 생성 | `analyze --count 1` 토큰 · 금액 · 글 품질 실측 | **SKIP** — OpenAI 키 없음. 사용자 줄 |
| 12 | 선행 | 0009 적용 + 과거 terms 메우기 | **SKIP** — O15 A단계 사용자 줄이 아직 남아 있음 |

외부 호출 0 · 운영 DB 쓰기 0 · 커밋 0 · 배포 0.

## 5. 겪은 문제

1. **실제 예산 버그를 시험이 잡았다.** AI 호출이 예외를 던지면 `result.requests++`가 `await` 뒤에 있어 세지 않았다. 연속 실패가 나면 `--count` 상한이 무너져 대상 전체로 호출이 번질 수 있었다 → 호출 **전에** 세도록 고쳤다(`brief-run.ts`).
2. `gpt-6.1-terra`는 설치된 openai 7.32.0의 `ChatModel` 열거에 없다(그 열거의 terra는 `gpt-5.6-terra`뿐). `ResponsesModel`이 `(string & {})`를 받아 `tsc`는 통과한다 — SDK 타입이 모델 목록보다 늦다. 공식 문서에는 있다(2026-12-07 확인: 입력 $1.00 · 출력 $5.00/100만, 추론 `none~max`, 컨텍스트 1.05M). **실제 호출 성공은 사용자 줄에서 확인해야 한다.**
3. drizzle-kit 명령이 쓴 0010 SQL과 `drizzle-kit/api` 출력이 구분선 앞뒤 빈 줄만 다르다 → 0009 시험의 글자 그대로 비교 대신 **명령 단위** 비교로 바꿨다.
4. 생성 파일 이름이 `0010_fancy_vector.sql`이라 `0010_keyword_analyses.sql`로 바꾸고 journal의 tag도 함께 고쳤다(0002 · 0009와 같은 관례).
5. 시험 fixture가 호출마다 새 기사 id를 만들어 "같은 입력이면 같은 해시"가 처음 실패했다 → 한 세계를 한 번만 만들어 두 번 읽게 고쳤다(제품 코드 문제 아님).
6. `KeywordStore`에 함수 3개를 더해 `test/helpers/keyword-fixture.ts`도 함께 채웠다(그 fixture를 쓰는 기존 시험은 그대로 통과).

## 6. 남은 것 · 권고

**사용자 줄(순서가 중요하다)**
1. `migrate-terms` → 0009 적용(O15 A단계) → 배포 → `backfill-terms`로 과거 terms 메우기 → 풀 목록 눈으로 확인
2. `migrate-analyses` `check` → `apply`로 **0010** 적용
3. `npm run analyze -- --count 1`로 1편 실측: 토큰 · 금액 · 글자 수 · **사람이 읽고 사실 확인**. 그 결과로 하루 상한을 정한다
4. 상한을 정하면 `daily.yml`의 `npm run daily`에 `-- --count N`을 한 줄로 더한다(지금은 자동 비용 0)

**권고**
- 제목 일치 규칙으로 안 걸리는 혼입이 보이면 초안 7절 2항의 `verifyRelated`를 분석 앞단에 넣는다(호출 2배).
- 600~900자를 넘는 글이 자주 나오면 지시문만 조절한다(코드로 자르면 문장이 깨진다 — 지금은 길이를 행과 보고에 기록만 한다).
- `issues.date` 인덱스가 여전히 없다(O15 A단계 권고). `analyze`가 하루 1회 30일 조회를 더 하므로 느려지면 그때 함께 본다.
- 분석 북마크(C단계)는 이 표가 불변이라 그대로 붙일 수 있다(`analysis_bookmarks` → `keyword_analyses.id`).
- Android 노출(D단계)은 웹에서 글 품질을 확인한 뒤에.
