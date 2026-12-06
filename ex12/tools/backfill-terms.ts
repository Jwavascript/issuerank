// Actions 전용 과거 검색어 메우기(O15 A단계 · AC-17-5). DB · OpenAI Secret은 env로만 받고
// stdout/stderr에는 `TERMS_BACKFILL_<코드>[=<수|boolean>]` 고정 꼴만 쓴다(키 · 제목 · 키워드 · 오류 원문을 찍지 않는다).
//
// 쓰기는 issue_terms INSERT뿐이다. issues · articles · 북마크 · 요약은 읽기만 한다.
// 사용: node --import tsx tools/backfill-terms.ts --dry-run   (AI · 쓰기 0, 대상 수만)
//       node --import tsx tools/backfill-terms.ts --days 1    (최근 날짜부터 하루씩, 하루 = AI 1회)
import postgres from 'postgres';
import { aiClient } from '../server/ai';
import { backfillLines, backfillTargets, checkBackfillTerms, parseBackfillArgs, type BackfillIssue } from '../server/terms-backfill';

type Sql = ReturnType<typeof postgres>;
const output = (code: string, value?: number | boolean) => console.log('TERMS_BACKFILL_' + code + (value === undefined ? '' : '=' + value));

async function main() {
  const parsed = parseBackfillArgs(process.argv.slice(2));
  if (!parsed) { output('ARGUMENT_INVALID'); return 2; }
  if (!process.env.DATABASE_URL || process.env.GITHUB_ACTIONS !== 'true') { output('ACTIONS_CONFIG_REQUIRED'); return 2; }
  const apiKey = process.env.OPENAI_API_KEY ?? '';
  if (!parsed.dryRun && !apiKey) { output('AI_KEY_REQUIRED'); return 2; }

  let client: Sql | undefined;
  let days: ReturnType<typeof backfillTargets> = [];
  try {
    client = postgres(process.env.DATABASE_URL, { prepare: false, max: 1, connect_timeout: 15, idle_timeout: 5, onnotice: () => {} });
    const [table] = await client<{ ok: boolean }[]>`select true as ok from pg_tables where schemaname='public' and tablename='issue_terms'`;
    if (!table?.ok) { output('TABLE_MISSING'); return 2; }
    const rows = await client<{ id: string; date: string; section: string; title: string; summary: string[] | null; article_count: number; importance: number; latest_published_at: Date }[]>`
      select id, date::text as date, section, title, summary, article_count, importance, latest_published_at from public.issues`;
    const tagged = await client<{ issue_id: string }[]>`select distinct issue_id from public.issue_terms`;
    const issues: BackfillIssue[] = rows.map(r => ({ id: r.id, date: r.date, section: r.section as BackfillIssue['section'], title: r.title,
      summary: r.summary, articleCount: r.article_count, importance: r.importance, latestPublishedAt: r.latest_published_at.toISOString() }));
    days = backfillTargets(issues, tagged.map(t => t.issue_id));
    output('ISSUES_READ', issues.length);
    output('PENDING_DAYS', days.length);
    output('PENDING_ISSUES', days.reduce((n, d) => n + d.issues.length, 0));
  } catch {
    output('DB_ERROR');
    await client?.end({ timeout: 5 }).catch(() => {});
    return 2;
  }

  if (parsed.dryRun) {
    output('DRY_RUN', true);
    output('DONE', true);
    await client.end({ timeout: 5 }).catch(() => {});
    return 0;
  }

  const { extractTerms } = aiClient(apiKey);
  let saved = 0, skipped = 0, inserted = 0, tokensIn = 0, tokensOut = 0;
  const targets = days.slice(0, parsed.days);
  for (const day of targets) {
    const { ids, lines, idOf } = backfillLines(day);
    let reply: Awaited<ReturnType<typeof extractTerms>>;
    try {
      reply = await extractTerms(lines);
    } catch {
      // 외부 오류 원문 · 키를 남기지 않는다. 실패한 날은 다음 실행에서 다시 대상이 된다
      skipped++;
      continue;
    }
    tokensIn += reply.usage.input;
    tokensOut += reply.usage.output;
    const termRows = reply.refusal ? null : checkBackfillTerms(reply.output, ids, idOf);
    if (!termRows?.length) { skipped++; continue; }
    try {
      const written = await client.begin(async tx => {
        await tx`set local lock_timeout = '15s'`;
        await tx`set local statement_timeout = '60s'`;
        const values = termRows.map(r => ({ issue_id: r.issueId, group_no: r.groupNo, pos: r.pos, term: r.term }));
        const done = await tx`insert into public.issue_terms ${tx(values, 'issue_id', 'group_no', 'pos', 'term')} on conflict do nothing returning issue_id`;
        return done.length;
      });
      saved++;
      inserted += written;
    } catch {
      skipped++;
    }
  }
  output('DAYS_TRIED', targets.length);
  output('DAYS_SAVED', saved);
  output('DAYS_SKIPPED', skipped);
  output('ROWS_INSERTED', inserted);
  output('TOKENS_IN', tokensIn);
  output('TOKENS_OUT', tokensOut);
  output('REMAINING_DAYS', days.length - saved);
  output('DONE', true);
  await client.end({ timeout: 5 }).catch(() => {});
  return skipped > 0 ? 1 : 0;
}
main().then(code => { process.exitCode = code; }).catch(() => { output('FAILED'); process.exitCode = 2; });
