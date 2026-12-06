# 제작 보고 — O15 A단계 키워드 풀 + 과거 검색어 메우기

2026-12-06. 기준: `plan/PLAN_ops_O15_keyword_analysis.md`(A단계) · PLAN.md D42 · SPEC US-17/AC-17-1~5.
사용자 지시: "A단계부터 시작해줘, 과거 terms 메우기도 포함해서".
**커밋 · 푸시 · 배포 0 · 운영 DB 쓰기 0 · newsdata 0 · OpenAI 실제 호출 0.**

## 1. 무엇을 만들었나

| # | 내용 | 파일 |
|---|---|---|
| ① | `issue_terms` 표(migration 0009) | `ex12/server/db/schema.ts` · `drizzle/0009_issue_terms.sql` · `drizzle/meta/0009_snapshot.json` · `_journal.json` |
| ② | 묶기가 만든 terms를 같은 트랜잭션에 저장 | `server/grouping.ts`(`GroupIssue.terms`) · `server/db/store.ts` |
| ③ | 풀 집계 순수 규칙 | `server/keyword-pool.ts`(새 파일) |
| ④ | `GET /api/keyword-pool` | `server/db/keywords.ts`(`pool`) · `server/keyword-store.ts` · `server/routes/keywords.ts` · `server/app.ts` · `openapi.yaml` |
| ⑤ | 키워드 화면 첫 목록 | `public/keywords.js` · `public/keywords.css` |
| ⑥ | 과거 메우기 | `server/terms-backfill.ts`(새 파일) · `server/ai.ts`(`extractTerms`) · `tools/backfill-terms.ts` · `.github/workflows/backfill-terms.yml` |
| ⑦ | 0009 적용 가드 | `server/terms-migration.ts` · `tools/migrate-terms.ts` · `.github/workflows/migrate-terms.yml` |
| ⑧ | 시험 5개 파일 | `test/keyword-pool.test.ts` · `keyword-pool-ui.test.ts` · `terms-backfill.test.ts` · `terms-migration.test.ts` + 기존 3개 보강 |

변경 규모: 수정 17파일(+270 −21) · 새 파일 15개. 기존 기능 삭제 0.

## 2. 계획과 달라진 것(그리고 왜)

1. **표기 합치기를 넣었다.** 계획 초안은 `group_no=0 · pos=0`만 쓰려 했는데, SPEC AC-17-2가 "표기 변형은 한 항목으로 합친다"를 요구한다. 그래서 **같은 이슈의 같은 그룹에 함께 쓰인 표기**(예 `미국`·`美`)를 합집합으로 묶고, 표시 이름은 많이 쓰인 표기, 합쳐진 목록은 `variants`로 함께 내려 사람이 확인할 수 있게 했다. 글자 비슷함·뜻 추정으로는 합치지 않는다. 합침이 이어질 수 있는 위험(A~B, B~C)은 남아 있어 `variants`를 응답에 둔 이유가 그것이다.
2. **표기 길이 상한 40자를 더했다.** 기존 코드에는 terms 길이 제한이 없어 300자짜리 "검색어"도 그대로 들어온다(group 시험 ⑦(나) ④가 실제로 그런 입력을 쓴다). 그런 말은 키워드가 아니므로 `termRows`에서 버린다. 상한은 관심 키워드 저장 상한(2~40자)과 같게 맞췄다.
3. **빈 이유를 가를 값을 응답에 더했다.** `events`(기간 안 상위 이슈 수) · `taggedEvents`(그중 검색어가 붙은 수). 이 둘이 없으면 화면이 "자료 없음"과 "아직 메우기 전"을 구별할 수 없다(AC-17-4).
4. **풀은 화면에 들어올 때 한 번만 부른다.** 처음에는 파일을 읽을 때 불렀는데, 그러면 **랭킹만 보는 방문자도 30일 이슈 조회를 일으킨다.** `keywordUI.entered()`로 옮겨 키워드 화면에 들어올 때 한 번만 부르고, 그 뒤에는 기간 단추로만 다시 부른다.
5. **화면 문구는 "3일 랭킹"으로 적었다.** 집계 기준이 `issues.date`(수집일)이라 "3일 보도"는 보도일로 읽힐 수 있다. 타임라인(O14)이 보도일 기준이라 더 헷갈린다. SPEC AC-17-2도 "랭킹에 오른 날수(수집일 기준)"로 고쳤다.
6. **0008 가드를 한 줄 고쳤다.** `readKeywordMigration`이 journal 항목 수를 9로 못 박고 있어 0009가 생기면 던진다. **0008까지만 잘라 보도록** 바꿨다(기준선 0000~0007 · 적용 대상 0008은 그대로). 0009가 이미 적용된 DB라면 이력 불일치로 거절해 실패 쪽으로 닫힌다. 0008 시험 3개는 그대로 통과하며, `terms-migration.test.ts`가 이 동작을 따로 못 박는다.
7. **"현재 스키마 = 최신 snapshot" 검사를 0009 파일로 옮겼다.** 최신이 0009가 됐기 때문이다. 0008 시험에는 대신 "0008 snapshot에 뒤에 생긴 표가 없다"(과거 기록 소급 수정 금지)를 넣었다.
8. **메우기 지시문은 묶기 지시문에서 잘라 쓴다.** `TERMS_RULES = METADATA_SYSTEM.slice('- terms는' … '- importance는')`. 검색어 규칙을 베껴 적으면 두 곳이 어긋나므로 같은 글자를 쓰게 했고, 시험이 잘린 내용과 "섹션·중요도 규칙은 없음"을 확인한다.

## 3. 안전하게 만든 부분

- **쓰기는 추가 전용.** `issue_terms` INSERT뿐이고 `issues` · `articles` · `bookmarks` · `summary`를 바꾸는 코드는 없다. 이슈를 지우면 FK cascade로 함께 지워진다.
- **재실행 안전.** terms가 **나오는** 이슈만 지우고 다시 넣는다(`termWrites`). 규칙 경로(AI 실패 · `--ai 0`)는 지우지도 넣지도 않으므로 **전에 받아 둔 검색어를 규칙 경로 재실행이 지우지 않는다.** 메우기는 검색어가 하나도 없는 이슈만 대상으로 하고 `on conflict do nothing`을 쓴다.
- **부분 저장 없음.** 메우기 응답이 규칙에 어긋나면 그 날짜 전체를 건너뛴다(`checkBackfillTerms` → null). 다음 실행에서 다시 대상이 된다.
- **출력에 비밀값·개인 자료 없음.** 두 실행기는 `TERMS_MIGRATION_*` / `TERMS_BACKFILL_*` 고정 코드 + 숫자 · boolean만 찍는다. 날짜 · 제목 · 키워드 · 오류 원문 · 키를 찍지 않고, 워크플로가 같은 정규식과 Secret 포함 여부로 한 번 더 막는다. 시험이 원본 소스에서 `console.log`가 `output()` 하나뿐인지, `catch (e)`로 오류를 받지 않는지 확인한다.
- **호출 예산.** 자동 daily의 AI 호출 수는 **그대로**다(이미 받는 값을 저장만 함). 늘어나는 호출은 메우기 1회뿐이고 `--dry-run`(호출 0) → `--days 1`(1회) → 전체 순서로만 쓰도록 워크플로 입력이 되어 있다.
- **동시 실행.** 두 워크플로는 daily와 같은 `concurrency: group: daily`이고, 0009 적용은 daily · 0008과 같은 advisory lock 번호를 쓴다.

## 4. 검증 결과

| 줄 | 근거 | 결과 | 비고 |
|---|---|---|---|
| 1 | AC-17-1 | **OK** | `group.test.ts` ⑨ 새로 추가: AI 묶음은 terms 그대로(변형 2개 포함) · 빠진 기사 17건 · 규칙 경로 · AI 거절은 모두 빈 배열. `keyword-pool.test.ts`가 `termWrites`의 "쓸 행이 나오는 이슈만 교체"를 못 박음 |
| 2 | AC-17-1 | **OK** | `terms-migration.test.ts`: 0008→0009 차이가 표 1개뿐 · 기존 표 정의 동일 · DROP/DELETE/TRUNCATE/ALTER COLUMN 0 · RLS 켜짐 · cascade FK · PK · CHECK 2개 · 현재 스키마 = 0009 snapshot |
| 3 | AC-17-2 | **OK** | 상위 5개 밖 제외 · 1일 제외 · 표기 합침 · 그룹2 제외 · 섹션 화면 순서 · 정렬 4단 · 60개 자르기 |
| 4 | AC-17-2 | **OK** | 보도량은 합계가 아니라 최대값(4·9 → 13 아님 9) |
| 5 | AC-17-3 | **OK** | `keywords-api.test.ts`: 비로그인 200 · no-store · 기본 30일 · `days=7` · 잘못된 days 4종 400 · 응답에 `baseline` 없음 |
| 6 | AC-17-4 | **OK** | `keyword-pool-ui.test.ts`: 목록이 검색창보다 먼저 · 항목/날수/사건/섹션 표시 · 고른 키워드 눌린 상태 · escape(`<img` 안 들어감) · **빈 이유 4종 + 조회 실패 5가지 문구가 서로 다름** · 기간 단추 aria-pressed · 진입 때 한 번만 호출 |
| 7 | AC-17-5 | **OK** | `terms-backfill.test.ts`: 상위 5개만 · 이미 붙은 이슈 제외 · 날짜 최근순 · id 숫자 정렬 · 입력 줄 꼴(이슈 id를 AI에 보내지 않음) · 요약 없음/200자 자르기 · 응답 어긋남 13가지 모두 null · 40자 넘는 말만 버리고 나머지 표기 유지 |
| 8 | 보안 | **OK** | 출력 코드 전부가 워크플로 정규식을 통과 · `console.log` 1곳 · 오류 객체 미사용 · 워크플로 2개의 검사기 · Secret 포함 검사 · concurrency |
| 9 | 회귀 | **OK** | `npm.cmd test` **444/444**(기존 409 → 신규 35) · `npm.cmd run build` 통과(`next build` 0 · `tsc --noEmit` 0) |
| 10 | DB | **SKIP** | 이 PC에 `ex12/.env` · 로컬 PostgreSQL이 없다. 0009 적용은 사용자 줄(`migrate-terms` 워크플로 check → apply). **운영 연동 PASS가 아니다** |
| 11 | 실제 실행 | **SKIP** | 메우기 실제 실행(`--dry-run` → `--days 1` 토큰 기록 → 전체)과 풀 목록 사람 확인은 사용자 줄 |

## 5. 겪은 문제

1. **Next.js 보안 경고가 빌드를 한 번 끊는다.** `npm run build`가 `SecurityFatalError`로 멈추고 "retry the same command"를 안내한 뒤, 다시 돌리면 통과한다(격번으로 반복). 제품 결함이 아니고 **기존 미해결 경고**(HANDOFF 11-17)다. 업그레이드 권고는 사용자 결정 사항이라 그대로 두었고, 보고 끝에 안내한다.
2. **vitest가 새 시험 파일을 더한 직후 한 번 "failed to find the runner"로 전부 실패한다.** `node_modules/.vite` 캐시 문제이며 같은 명령을 다시 돌리면 통과한다(실제로 매번 그랬다). 제품 코드와 무관한 실행 환경 문제이고, 최종 결과는 두 번째 실행의 444/444다. O14에서 기록한 `.data` 수집 문제와 같은 계열이다.
3. **drizzle-kit이 쓴 0009 SQL의 빈 줄이 API 출력과 달라** "파일 = 생성 명령" 시험이 처음 깨졌다. 파일을 `generateMigration` 결과 그대로 다시 써서 맞췄다(검사를 느슨하게 하지 않았다).
4. **group 시험의 `state()` 비교에 terms가 섞여** ⑦(나) ④가 깨졌다. 그 시험의 뜻은 "이슈·링크가 같다"이므로 `state()`에서 terms를 빼고, terms는 새 ⑨에서 따로 본다.

## 6. 남은 것 · 권고

- **사용자 줄**: ① `migrate-terms` 워크플로 `check` → `apply`로 0009 적용(기존 자료 해시 전후 대조 · 무변경 재실행) ② `backfill-terms` `dry-run`으로 대상 수 확인 ③ `--days 1`로 토큰 실측·기록 ④ 승인되면 나머지 날짜 ⑤ 배포 후 키워드 화면에서 목록 품질 확인.
- **코드만 먼저 배포해도 안전하다**(풀 API는 표가 없으면 빈 목록이 아니라 DB 오류가 되므로 **0009를 먼저 적용**할 것). 0008 때와 같은 순서를 지킨다.
- 권고(이번 범위 밖): `issues.date` 인덱스가 없어 풀 조회가 범위 스캔이다. 지금 자료량(61일)에서는 문제가 없지만 B단계에서 분석 배치가 같은 조회를 쓰므로 그때 판단할 것.
- 권고: 표기 합침이 이어지는 사례(A~B, B~C)가 실제로 나오는지 `variants`를 보고 확인할 것. 과하게 합쳐지면 "같은 이슈에서 2회 이상 함께 쓰인 쌍만 합치기"로 좁힐 수 있다.
- B(분석) · C(분석 북마크) · D(Android · 섹션 브리핑) · 분석용 모델 선택은 이번 승인 범위가 아니다.
