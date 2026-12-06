// 과거 검색어 메우기 규칙(O15 A단계 · AC-17-5 · 검증표 줄7·8): 대상 고르기 · 입력 줄 · 응답 검사 · 출력 꼴.
// AI · DB를 부르지 않는다(실제 실행은 사용자 줄의 Actions).
import { readFileSync } from 'node:fs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { aiClient, MODEL } from '../server/ai';
import { backfillLines, backfillTargets, checkBackfillTerms, parseBackfillArgs, type BackfillIssue } from '../server/terms-backfill';
import { poolIssue } from './helpers/keyword-fixture';

const issue = (id: string, extra: Partial<BackfillIssue> = {}): BackfillIssue =>
  ({ ...poolIssue(id), title: `제목 ${id}`, summary: ['한 줄', '두 줄', '세 줄'], ...extra });

describe('메우기 대상(AC-17-5)', () => {
  it('날짜마다 랭킹 상위5개 중 검색어가 없는 이슈만, 최근 날짜부터 고른다', () => {
    const issues = [
      ...Array.from({ length: 7 }, (_, i) => issue(`2026-10-07-eco-${i + 1}`, { date: '2026-10-07', articleCount: 10 - i })),
      issue('2026-10-05-eco-1', { date: '2026-10-05' }),
      issue('2026-10-06-eco-1', { date: '2026-10-06' }),
    ];
    const days = backfillTargets(issues, []);
    expect(days.map(d => d.date)).toEqual(['2026-10-07', '2026-10-06', '2026-10-05']);
    expect(days[0].issues).toHaveLength(5); // 7개 중 상위5개만
    expect(days[0].issues.map(i => i.id)).toEqual([1, 2, 3, 4, 5].map(n => `2026-10-07-eco-${n}`));
  });

  it('이미 검색어가 붙은 이슈는 건드리지 않고, 그 날 전체가 끝났으면 날짜도 빠진다', () => {
    const issues = [issue('a'), issue('b'), issue('c', { date: '2026-10-06' })];
    expect(backfillTargets(issues, ['a']).map(d => d.issues.map(i => i.id))).toEqual([['b'], ['c']]);
    expect(backfillTargets(issues, ['a', 'b']).map(d => d.date)).toEqual(['2026-10-06']);
    expect(backfillTargets(issues, ['a', 'b', 'c'])).toEqual([]);
  });

  it('id의 숫자 부분을 수로 보고 줄을 세운다(…-9 다음이 …-10)', () => {
    const issues = [10, 9, 2].map(n => issue(`2026-10-07-pol-${n}`, { section: 'pol', articleCount: 5 }));
    expect(backfillTargets(issues, [])[0].issues.map(i => i.id)).toEqual(['2026-10-07-pol-2', '2026-10-07-pol-9', '2026-10-07-pol-10']);
  });
});

describe('메우기 입력 줄', () => {
  it('`번호 [섹션] 제목 | 요약` 꼴이며 이슈 id를 AI에 보내지 않는다', () => {
    const day = { date: '2026-10-07', issues: [issue('2026-10-07-eco-1', { title: ' 삼성전자  실적 ', section: 'eco' })] };
    const { ids, lines, idOf } = backfillLines(day);
    expect(ids).toEqual(['e01']);
    expect(lines).toEqual(['e01 [eco] 삼성전자 실적 | 한 줄 두 줄 세 줄']);
    expect(lines[0]).not.toContain('2026-10-07-eco-1');
    expect(idOf.get('e01')).toBe('2026-10-07-eco-1');
  });

  it('요약이 없으면 제목만 쓰고, 긴 요약은200자까지만 쓴다', () => {
    const day = { date: '2026-10-07', issues: [issue('a', { summary: null }), issue('b', { summary: ['가'.repeat(300)] })] };
    const { lines } = backfillLines(day);
    expect(lines[0]).toBe('e01 [eco] 제목 a');
    expect([...lines[1].split(' | ')[1]]).toHaveLength(200);
  });
});

describe('메우기 응답 검사', () => {
  const day = { date: '2026-10-07', issues: [issue('one'), issue('two')] };
  const { ids, idOf } = backfillLines(day);
  const ok = { terms: { e01: [['누리호'], ['발사']], e02: [['삼성전자', '삼성'], ['실적']] } };

  it('규칙에 맞으면 저장할 행을 돌려준다(이슈 id로 되돌림)', () => {
    const rows = checkBackfillTerms(ok, ids, idOf);
    expect(rows).toEqual([
      { issueId: 'one', groupNo: 0, pos: 0, term: '누리호' },
      { issueId: 'one', groupNo: 1, pos: 0, term: '발사' },
      { issueId: 'two', groupNo: 0, pos: 0, term: '삼성전자' },
      { issueId: 'two', groupNo: 0, pos: 1, term: '삼성' },
      { issueId: 'two', groupNo: 1, pos: 0, term: '실적' },
    ]);
  });

  it('어긋나면 null = 그 날짜를 건너뛴다(부분 저장 없음)', () => {
    const bad: unknown[] = [
      null, {}, { terms: null }, { terms: [] },
      { terms: { e01: [['누리호'], ['발사']] } },                                  // 번호 빠짐
      { terms: { ...ok.terms, e03: [['더'], ['많음']] } },                          // 모르는 번호
      { terms: { ...ok.terms, e01: [['누리호']] } },                               // 그룹1개
      { terms: { ...ok.terms, e01: [['누리호'], ['발사'], ['추가']] } },             // 그룹3개
      { terms: { ...ok.terms, e01: [[], ['발사']] } },                             // 빈 그룹
      { terms: { ...ok.terms, e01: [['하나', '둘', '셋', '넷'], ['발사']] } },       // 말4개
      { terms: { ...ok.terms, e01: [[12], ['발사']] } },                           // 문자열 아님
      { terms: { ...ok.terms, e01: [['  '], ['발사']] } },                          // 다듬으면 빈 그룹
      { terms: { ...ok.terms, e01: [['ㄱ'.repeat(41)], ['발사']] } },               // 40자 넘는 말만 → 빈 그룹
    ];
    for (const output of bad) expect(checkBackfillTerms(output, ids, idOf)).toBeNull();
  });

  it('40자 넘는 말은 버리고 같은 그룹의 쓸 수 있는 표기는 남긴다', () => {
    const rows = checkBackfillTerms({ terms: { ...ok.terms, e01: [['ㄱ'.repeat(41), '누리호'], ['발사']] } }, ids, idOf);
    expect(rows!.filter(r => r.issueId === 'one').map(r => r.term)).toEqual(['누리호', '발사']);
  });
});

describe('메우기 AI 호출(기존 모델·규칙 그대로)', () => {
  const KEY = 'test-openai-key';
  const reply = (text: string) => ({
    id: 'resp_test', object: 'response', status: 'completed', usage: { input_tokens: 1234, output_tokens: 56 },
    output: [{ id: 'msg_test', type: 'message', role: 'assistant', status: 'completed', content: [{ type: 'output_text', text, annotations: [] }] }],
  });
  const stub = (body: unknown) => {
    const mock = vi.fn<typeof fetch>().mockImplementation(async () => new Response(JSON.stringify(body), { status: 200, headers: { 'content-type': 'application/json' } }));
    vi.stubGlobal('fetch', mock);
    return mock;
  };
  afterEach(() => vi.unstubAllGlobals());

  it('검색어 규칙은 묶기 지시문에서 잘라 쓰고 섹션·중요도 규칙은 넣지 않으며 토큰 수를 돌려준다', async () => {
    const net = stub(reply(JSON.stringify({ terms: { e01: [['누리호'], ['발사']] } })));
    const result = await aiClient(KEY).extractTerms(['e01 [it] 누리호 발사 | 성공']);
    expect(result).toEqual({ refusal: false, output: { terms: { e01: [['누리호'], ['발사']] } }, usage: { input: 1234, output: 56 } });
    const request = JSON.parse(String(net.mock.calls[0][1]?.body));
    expect(request).toMatchObject({ model: MODEL, input: 'e01 [it] 누리호 발사 | 성공', store: false, text: { format: { name: 'event_terms', strict: true } } });
    // METADATA_SYSTEM에서 잘라 온 부분(두 곳이 어긋나면 여기서 깨진다)
    expect(request.instructions).toContain('띄어쓰기 없는 한 낱말');
    expect(request.instructions).toContain('표기 변형을 동의어');
    expect(request.instructions).toContain('["미국","美"]');
    // 섹션 · 중요도는 메우기 대상이 아니다
    expect(request.instructions).not.toContain('importance는');
    expect(request.instructions).not.toContain('pol 정치');
    expect(request.instructions).toContain('섹션 · 중요도 · 제목을 바꾸지 않습니다');
  });

  it('번호 꼴이 아니면 부르지 않고, 빈 입력은 호출 0으로 끝낸다', async () => {
    const net = stub(reply('{}'));
    expect(await aiClient(KEY).extractTerms([])).toEqual({ refusal: false, output: { terms: {} }, usage: { input: 0, output: 0 } });
    expect(await aiClient(KEY).extractTerms(['a000 [it] 번호 꼴이 다름'])).toEqual({ refusal: false, output: null, usage: { input: 0, output: 0 } });
    expect(await aiClient(KEY).extractTerms(['e01 [it] 하나', 'e01 [it] 중복 번호'])).toEqual({ refusal: false, output: null, usage: { input: 0, output: 0 } });
    expect(net).not.toHaveBeenCalled();
  });
});

describe('실행 인수와 출력 꼴(검증표 줄8)', () => {
  const source = readFileSync('tools/backfill-terms.ts', 'utf8');
  const allowed = /^TERMS_BACKFILL_[A-Z0-9_]+(?:=(?:true|false|[0-9]+))?$/; // 워크플로 검사기와 같은 규칙

  it('--dry-run 또는 --days 1~70만 받는다', () => {
    expect(parseBackfillArgs(['--dry-run'])).toEqual({ days: 0, dryRun: true });
    expect(parseBackfillArgs(['--days', '1'])).toEqual({ days: 1, dryRun: false });
    expect(parseBackfillArgs(['--days', '70'])).toEqual({ days: 70, dryRun: false });
    for (const bad of [[], ['--days'], ['--days', '0'], ['--days', '71'], ['--days', '1.5'], ['--days', 'x'], ['--dry-run', '--days', '1'], ['--apply']]) {
      expect(parseBackfillArgs(bad)).toBeNull();
    }
  });

  it('출력은 고정 코드 · 숫자 · boolean뿐이고 비밀값 · 제목 · 오류 원문을 찍지 않는다', () => {
    const codes = [...source.matchAll(/output\('([A-Z0-9_]+)'(?:, (true|false|[a-zA-Z.()[\] ]+))?\)/g)];
    expect(codes.length).toBeGreaterThan(10);
    for (const [, code] of codes) {
      expect(allowed.test('TERMS_BACKFILL_' + code)).toBe(true);
      expect(allowed.test('TERMS_BACKFILL_' + code + '=0')).toBe(true);
    }
    // 찍는 길은 output() 하나뿐
    expect(source.match(/console\.(log|error|warn|info)/g)).toEqual(['console.log']);
    // 오류 객체 · 환경 변수 값을 문자열로 만들지 않는다
    expect(source).not.toMatch(/catch\s*\(\s*[a-z]/);
    expect(source).not.toContain('error.message');
    expect(source).not.toContain('String(err');
  });

  it('워크플로는 같은 검사기로 막고 비밀값 포함 여부를 먼저 본다', () => {
    const workflow = readFileSync('../.github/workflows/backfill-terms.yml', 'utf8');
    expect(workflow).toContain('TERMS_BACKFILL_[A-Z0-9_]+(?:=(?:true|false|[0-9]+))?');
    expect(workflow).toContain('TERMS_BACKFILL_OUTPUT_BLOCKED');
    expect(workflow).toContain('secrets.some(secret => text.includes(secret))');
    expect(workflow).toContain('  group: daily'); // daily와 겹치지 않게 같은 그룹
    const migrate = readFileSync('../.github/workflows/migrate-terms.yml', 'utf8');
    expect(migrate).toContain('TERMS_MIGRATION_[A-Z0-9_]+(?:=(?:true|false|[0-9]+))?');
    expect(migrate).toContain('  group: daily');
  });
});
