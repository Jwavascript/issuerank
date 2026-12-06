// 과거 사건 검색어 메우기 규칙(O15 A단계 · AC-17-5): 대상 고르기 · AI 입력 줄 · 응답 검사.
// DB · 환경 변수 · 네트워크를 읽지 않는 순수 규칙만 둔다. 실제 실행은 Actions 전용 tools/backfill-terms.ts
import { rankedIssues, termRows, type PoolIssue, type PoolTerm } from './keyword-pool';

/** 메우기가 보는 이슈 한 행 = 순위 재료(PoolIssue) + 입력에 쓸 제목 · 요약 */
export type BackfillIssue = PoolIssue & { title: string; summary: string[] | null };
export type BackfillDay = { date: string; issues: BackfillIssue[] };

const MAX_SUMMARY = 200; // 입력에 넣는 요약 길이(코드 포인트). 기사 본문은 쓰지 않고 저장된 요약만 쓴다
const ID = /^e\d{2,}$/;
export const MAX_BACKFILL_DAYS = 70; // 한 번에 돌릴 수 있는 날 수 상한(저장 범위보다 크게 잡을 이유가 없다)

/** 명령 인수: `--dry-run`(AI · 쓰기 0) 또는 `--days N`(1~70). 그 밖은 null = ARGUMENT_INVALID */
export function parseBackfillArgs(args: string[]): { days: number; dryRun: boolean } | null {
  if (args.length === 1 && args[0] === '--dry-run') return { days: 0, dryRun: true };
  if (args.length === 2 && args[0] === '--days') {
    const days = Number(args[1]);
    if (Number.isInteger(days) && days >= 1 && days <= MAX_BACKFILL_DAYS) return { days, dryRun: false };
  }
  return null;
}

/**
 * 메우기 대상: 날짜마다 랭킹 상위 5개(D16) 중 **검색어 행이 하나도 없는** 이슈.
 * 이미 붙어 있는 이슈는 건드리지 않는다(재실행 안전 · AC-17-5). 날짜는 최근 것부터 — 부분 실행도 지금 화면을 먼저 채운다.
 */
export function backfillTargets(issues: BackfillIssue[], tagged: Iterable<string>): BackfillDay[] {
  const has = new Set(tagged);
  const byDate = new Map<string, BackfillIssue[]>();
  for (const issue of rankedIssues(issues) as BackfillIssue[]) {
    if (has.has(issue.id)) continue;
    byDate.set(issue.date, [...(byDate.get(issue.date) ?? []), issue]);
  }
  return [...byDate.entries()]
    .map(([date, list]) => ({ date, issues: [...list].sort((a, b) => a.id.localeCompare(b.id, 'en', { numeric: true })) }))
    .sort((a, b) => b.date.localeCompare(a.date));
}

/**
 * 하루 대상 → AI 입력. 줄은 `e01 [섹션] 제목 | 요약`이고 요약이 없으면 제목만 쓴다.
 * 번호는 입력 안에서만 쓰는 임시 이름이라 이슈 id를 AI에 보내지 않는다.
 */
export function backfillLines(day: BackfillDay): { ids: string[]; lines: string[]; idOf: Map<string, string> } {
  const ids = day.issues.map((_, i) => `e${String(i + 1).padStart(2, '0')}`);
  const clean = (text: string) => text.replace(/\s+/g, ' ').trim();
  const lines = day.issues.map((issue, i) => {
    const summary = issue.summary?.length ? [...clean(issue.summary.join(' '))].slice(0, MAX_SUMMARY).join('') : '';
    return `${ids[i]} [${issue.section}] ${clean(issue.title)}${summary ? ` | ${summary}` : ''}`;
  });
  return { ids, lines, idOf: new Map(ids.map((id, i) => [id, day.issues[i].id])) };
}

/**
 * 응답 검사. 번호가 모두 있고 그룹이 정확히 2개, 각 그룹의 말이 1~3개 문자열이며
 * 다듬은 뒤에도 그룹마다 쓸 말이 남을 때만 저장할 행을 돌려준다. 하나라도 어긋나면 null = **그 날짜는 건너뛴다**(부분 저장 없음).
 */
export function checkBackfillTerms(output: unknown, ids: string[], idOf: Map<string, string>): PoolTerm[] | null {
  if (ids.some(id => !ID.test(id))) return null;
  const terms = (output as { terms?: unknown } | null)?.terms;
  if (!terms || typeof terms !== 'object' || Array.isArray(terms)) return null;
  const record = terms as Record<string, unknown>;
  if (Object.keys(record).length !== ids.length || ids.some(id => !Object.hasOwn(record, id))) return null;
  const rows: PoolTerm[] = [];
  for (const id of ids) {
    const groups = record[id];
    if (!Array.isArray(groups) || groups.length !== 2) return null;
    if (!groups.every(g => Array.isArray(g) && g.length >= 1 && g.length <= 3 && g.every(w => typeof w === 'string'))) return null;
    const mine = termRows(idOf.get(id)!, groups as string[][]);
    if (new Set(mine.map(r => r.groupNo)).size !== 2) return null; // 다듬은 뒤 한 그룹이 비면 검색어로 못 쓴다
    rows.push(...mine);
  }
  return rows;
}
