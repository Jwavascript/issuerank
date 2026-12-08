// 해설 만들기 실행(O15 B단계 · AC-17-7 · 검증표 줄3·4): 상한 · 건너뜀 · 재료 부족 · 실패 · 토큰 기록 · 출력에 남기는 것.
// 가짜 AI와 메모리 저장소만 쓴다(OpenAI · DB 호출 0).
import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import type { WriteBrief } from '../server/ai';
import { runBriefs } from '../server/brief-run';
import type { BriefReply } from '../server/brief';
import { article, memoryKeywords, poolIssue, poolSnapshot, poolTerms, snapshot } from './helpers/keyword-fixture';
import type { TimelineArticle, TimelineIssue } from '../server/timeline';

const NOW = Date.parse('2026-10-07T03:00:00+09:00');

let seq = 0;
function event(title: string, date: string): { articles: TimelineArticle[]; issue: TimelineIssue } {
  const id = `i${++seq}`;
  const at = `${date}T01:00:00.000Z`;
  return {
    articles: [
      article(seq * 10, { issueId: id, title, sourceId: 'one', publishedAt: at, link: `https://news.example/${seq}-a` }),
      article(seq * 10 + 1, { issueId: id, title: `${title} 관련`, sourceId: 'two', publishedAt: at, link: `https://news.example/${seq}-b` }),
    ],
    issue: { id, title, summary: [`${title} 요약`, '둘', '셋'] },
  };
}
const events = (titles: [string, string][]) => titles.map(([title, date]) => event(title, date));
const world = (list: { articles: TimelineArticle[]; issue: TimelineIssue }[]) =>
  snapshot(list.flatMap(e => e.articles), { issues: list.map(e => e.issue) });

// 풀: 서로 다른 두 날에 랭킹에 오른 '누리호'(MIN_DAYS 2를 넘어야 목록에 남는다)
const pool = () => poolSnapshot(
  [poolIssue('p1', { date: '2026-10-05', section: 'it' }), poolIssue('p2', { date: '2026-10-06', section: 'it' })],
  [...poolTerms('p1', [['누리호'], ['발사']]), ...poolTerms('p2', [['누리호'], ['점검']])],
);
const THREE: [string, string][] = [['누리호 3차 발사 성공', '2026-10-01'], ['누리호 후속 사업 확정', '2026-10-03'], ['누리호 발사장 점검', '2026-10-05']];

const reply = (overrides: Partial<BriefReply> = {}): BriefReply => ({
  headline: { text: '누리호 사업이 다음 단계로 넘어갔다.', events: ['e2'] },
  background: ['발사체는 위성을 올리는 로켓이다.'],
  glossary: [{ term: '발사체', plain: '위성을 올려 보내는 로켓이다.' }],
  stages: [{ label: '발사 성공', text: '3차 발사가 성공했다.', events: ['e1'] }],
  issues: [{ text: '예산을 두고 의견이 갈린다.', events: ['e2'] }],
  unconfirmed: [],
  ...overrides,
});

function fakeAi(answer: (keyword: string) => BriefReply | null | Error = () => reply()) {
  const calls: { keyword: string; lines: string[] }[] = [];
  const writeBrief: WriteBrief = async (keyword, lines) => {
    calls.push({ keyword, lines });
    const result = answer(keyword);
    if (result instanceof Error) throw result;
    return { refusal: false, output: result, usage: { input: 4000, output: 2000 } };
  };
  return { writeBrief, calls };
}

const run = (options: { count: number; ai?: ReturnType<typeof fakeAi>; timeline?: ReturnType<typeof world> }) => {
  const fixture = memoryKeywords(options.timeline ?? world(events(THREE)), pool());
  const ai = options.ai ?? fakeAi();
  return { fixture, ai, result: runBriefs({ store: fixture.store, writeBrief: ai.writeBrief, model: 'gpt-6.1-terra', count: options.count, now: NOW }) };
};

describe('호출 상한', () => {
  it('--count 0이면 AI도 DB도 부르지 않는다(자동 실행 기본값)', async () => {
    const ai = fakeAi();
    const fixture = memoryKeywords(world(events(THREE)), pool());
    let reads = 0;
    const watched = { ...fixture.store, pool: async (from: string, to: string) => { reads++; return fixture.store.pool(from, to); }, snapshot: async (from: string, to: string) => { reads++; return fixture.store.snapshot(from, to); } };
    const result = await runBriefs({ store: watched, writeBrief: ai.writeBrief, model: 'm', count: 0, now: NOW });
    expect(ai.calls).toHaveLength(0);
    expect(reads).toBe(0);
    expect(result).toMatchObject({ targets: 0, requests: 0, saved: 0, code: 0 });
  });

  it('상한보다 대상이 많으면 그만큼만 만들고 나머지는 다음 실행으로 넘긴다', async () => {
    const { ai, result, fixture } = run({ count: 1 });
    const done = await result;
    expect(ai.calls).toHaveLength(1);
    expect(done).toMatchObject({ targets: 2, requests: 1, saved: 1 });
    expect(fixture.briefs.map(b => b.days)).toEqual([30]); // 30일을 먼저
  });

  it('상한 안이면 기간 2종을 모두 만든다', async () => {
    const { result, fixture } = run({ count: 10 });
    const done = await result;
    expect(done).toMatchObject({ targets: 2, requests: 2, saved: 2, failed: 0, insufficient: 0 });
    expect(fixture.briefs.map(b => `${b.keyword}/${b.days}`)).toEqual(['누리호/30', '누리호/7']);
  });
});

describe('다시 만들지 않기', () => {
  it('입력이 같으면 호출 0으로 건너뛴다', async () => {
    const timeline = world(events(THREE));
    const first = run({ count: 10, timeline });
    await first.result;
    const again = await runBriefs({ store: first.fixture.store, writeBrief: first.ai.writeBrief, model: 'gpt-6.1-terra', count: 10, now: NOW });
    expect(first.ai.calls).toHaveLength(2); // 늘지 않았다
    expect(again).toMatchObject({ targets: 2, requests: 0, skipped: 2, saved: 0, code: 0 });
    expect(first.fixture.briefs).toHaveLength(2);
  });
});

describe('재료 부족', () => {
  it('근거가 3건 미만이면 AI를 부르지 않고 저장하지 않는다', async () => {
    const { ai, result, fixture } = run({ count: 10, timeline: world(events(THREE.slice(0, 2))) });
    const done = await result;
    expect(ai.calls).toHaveLength(0);
    expect(done).toMatchObject({ targets: 2, requests: 0, insufficient: 2, saved: 0, code: 0 });
    expect(fixture.briefs).toHaveLength(0);
  });
});

describe('실패', () => {
  it('근거가 없는 응답은 저장하지 않고 실패로 센다(종료 코드 1)', async () => {
    const { result, fixture } = run({ count: 10, ai: fakeAi(() => reply({ stages: [{ label: '단계', text: '글', events: ['e9'] }] })) });
    const done = await result;
    expect(done).toMatchObject({ requests: 2, saved: 0, failed: 2, code: 1 });
    expect(fixture.briefs).toHaveLength(0);
  });

  it('한 키워드가 던져도 다음 키워드로 넘어간다', async () => {
    let first = true;
    const ai = fakeAi(() => { if (first) { first = false; return new Error('timeout'); } return reply(); });
    const { result, fixture } = run({ count: 10, ai });
    const done = await result;
    expect(done).toMatchObject({ requests: 2, saved: 1, failed: 1, code: 1 });
    expect(fixture.briefs.map(b => b.days)).toEqual([7]);
  });

  it('모양이 어긋난 응답(null)도 실패로 둔다', async () => {
    const done = await run({ count: 10, ai: fakeAi(() => null) }).result;
    expect(done).toMatchObject({ saved: 0, failed: 2, code: 1 });
  });
});

describe('저장하는 것과 기록', () => {
  it('글 · 근거 · 코드가 센 숫자 · 모델 · 토큰을 함께 넣는다', async () => {
    const { result, fixture } = run({ count: 1 });
    await result;
    const [row] = fixture.briefs;
    expect(row.model).toBe('gpt-6.1-terra');
    expect(row.stats).toEqual({ days: 3, events: 3, sources: 2, sections: ['it'] });
    expect(row.inputTokens).toBe(4000);
    expect(row.outputTokens).toBe(2000);
    expect(row.chars).toBeGreaterThan(40);
    expect(row.eventIds.length).toBeGreaterThan(0);
    expect(row.body.background).toEqual(['발사체는 위성을 올리는 로켓이다.']);
  });

  it('토큰 수를 실행 전체로 더한다', async () => {
    const done = await run({ count: 10 }).result;
    expect(done.usage).toEqual({ input: 8000, output: 4000 });
  });

  it('AI 입력에는 기사 본문 · 개인 자료가 없고 제목 · 요약 · 출처 수만 간다', async () => {
    const { ai, result } = run({ count: 1 });
    await result;
    const [call] = ai.calls;
    expect(call.keyword).toBe('누리호');
    expect(call.lines).toHaveLength(3);
    for (const line of call.lines) expect(line).toMatch(/^e\d+ \[\d{4}-\d{2}-\d{2}\] .+ \| .+ \| .+ · 출처 \d+곳$/);
  });

  it('실행 결과 줄에는 키워드 · 기간 · 상태 · 글자 수 · 근거 수만 담는다(글 본문 · 제목 없음)', async () => {
    const done = await run({ count: 10 }).result;
    for (const row of done.rows) expect(Object.keys(row).sort()).toEqual(['chars', 'days', 'events', 'keyword', 'state']);
  });
});

describe('명령 출력(보안)', () => {
  const source = readFileSync('server/analyze.ts', 'utf8');

  it('찍는 것은 고정 문구 · 키워드 · 숫자뿐이고 오류 객체 · 환경 변수를 찍지 않는다', () => {
    expect(source).not.toMatch(/console\.log\([^)]*process\.env/);
    expect(source).not.toMatch(/console\.(error|warn)/);
    expect(source).not.toMatch(/console\.log\([^)]*\berr\b/);
    expect(source).toContain('hide(');
    for (const banned of ['row.body', 'result.rows.map(JSON', 'JSON.stringify']) expect(source).not.toContain(banned);
  });

  it('수동 실행 워크플로는 편수를 받아 analyze만 돌리고 비밀값이 섞이면 요약에 붙이지 않는다', () => {
    const workflow = readFileSync('../.github/workflows/analyze.yml', 'utf8');
    expect(workflow).toContain('npm run --silent analyze -- --count "$COUNT"');
    expect(workflow).toContain('secrets.some(secret => text.includes(secret))');
    expect(workflow).toContain('ANALYZE_OUTPUT_BLOCKED');
    expect(workflow).toContain('  group: daily'); // 하루 실행과 겹치지 않게 같은 그룹
    // 뉴스 · 랭킹 단계는 돌지 않는다(뉴스 요청 0) · 사람이 누를 때만 돈다
    for (const banned of ['run daily', 'run collect', 'run summarize', 'schedule:']) expect(workflow).not.toContain(banned);
    // 하루 실행은 그대로 0편이다(켜는 결정은 따로) — 주석에는 켜는 방법이 적혀 있으므로 실행 줄만 본다
    const daily = readFileSync('../.github/workflows/daily.yml', 'utf8');
    expect(daily).toContain('npm run daily 2>&1 | tee');
    expect(daily).not.toMatch(/npm run daily\s+--/);
  });

  it('키가 없거나 상한이 범위를 벗어나면 DB에 접속하기 전에 멈춘다', () => {
    const guard = source.indexOf('connectDb()');
    expect(source.indexOf("OPENAI_API_KEY가 없습니다")).toBeLessThan(guard);
    expect(source.indexOf('--count는 0~30입니다')).toBeLessThan(guard);
    expect(source.indexOf('해설 상한 0 · 만들지 않음')).toBeLessThan(guard);
  });
});
