// 키워드 풀 화면(O15 A단계 · AC-17-4 · 검증표 줄6): keywords.js의 loadPool을 떼어 VM에서 돌려
// 목록 그리기 · 빈 이유 4종 구별 · escape · 기간 단추 상태를 본다(브라우저 없이 확인할 수 있는 범위).
import { readFileSync } from 'node:fs';
import { createContext, runInContext } from 'node:vm';
import { beforeEach, describe, expect, it } from 'vitest';

const script = readFileSync('public/keywords.js', 'utf8');
const slice = script.slice(script.indexOf('  async function loadPool'), script.indexOf('  async function subscription'));

type Box = { textContent: string; innerHTML: string; toggled: boolean | null; hidden: boolean | null; attrs: Record<string, string> };
const box = (): Box => ({ textContent: '', innerHTML: '', toggled: null, hidden: null, attrs: {} });

function harness(response: unknown, terms: string[] = []) {
  const nodes: Record<string, Box> = { kwPool: box(), kwPoolStatus: box(), kwPoolMore: box() };
  const buttons = [7, 30].map(days => ({ dataset: { kwPool: String(days) }, pressed: '', setAttribute(_: string, v: string) { this.pressed = v; } }));
  const calls: string[] = [];
  const context = createContext({
    root: { querySelectorAll: (selector: string) => (selector === '[data-kw-pool]' ? buttons : []) },
    $: (id: string) => ({
      get textContent() { return nodes[id].textContent; }, set textContent(v: string) { nodes[id].textContent = v; },
      get innerHTML() { return nodes[id].innerHTML; }, set innerHTML(v: string) { nodes[id].innerHTML = v; },
      get hidden(): boolean { return nodes[id].hidden === true; }, set hidden(v: boolean) { nodes[id].hidden = v; },
      setAttribute: (name: string, value: string) => { nodes[id].attrs[name] = value; },
      classList: { toggle: (_: string, on: boolean) => { nodes[id].toggled = on; } },
    }),
    api: async (path: string) => { calls.push(path); if (response instanceof Error) throw response; return response; },
    escape: (value: unknown) => String(value ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]!)),
    norm: (s: string) => s.normalize('NFKC').toLocaleLowerCase('ko').replace(/\s+/g, ' ').trim(),
    SEC: { pol: { name: '정치' }, eco: { name: '경제' }, it: { name: 'IT·과학' } },
    terms, poolDays: 30, poolRequest: 0, poolList: [], poolOpen: false,
    Number, String, Boolean, Date, Set, Error,
  });
  runInContext(slice, context);
  return {
    nodes, buttons, calls,
    run: async () => { await runInContext('loadPool()', context); },
    toggle: () => runInContext('poolOpen = !poolOpen; renderPool()', context), // 더 보기 단추를 누른 것과 같다
  };
}

const pool = (items: unknown[], extra: Record<string, unknown> = {}) =>
  ({ days: 30, from: '2026-09-08', to: '2026-10-07', total: items.length, items, events: 10, taggedEvents: 10,
    firstDate: '2026-10-01', lastDate: '2026-10-07', updatedAt: '2026-10-07T06:30:00+09:00', ...extra });
const item = (name: string, extra: Record<string, unknown> = {}) =>
  ({ name, variants: [name], days: 3, events: 4, maxArticleCount: 7, sections: ['pol', 'it'], firstDate: '2026-10-05', lastDate: '2026-10-07', ...extra });

describe('키워드 풀 불러오는 때', () => {
  it('키워드 화면에 들어올 때 한 번만 부르고, 다른 화면만 보는 사람에게는 조회를 일으키지 않는다', () => {
    const calls = [...script.matchAll(/void loadPool\(\)/g)];
    expect(calls).toHaveLength(2); // 화면 진입 한 번 + 기간 단추
    expect(script).toContain('if (!poolLoaded) { poolLoaded = true; void loadPool(); }');
    expect(script).toContain("if (b.dataset.kwPool) { poolDays = Number(b.dataset.kwPool); void loadPool(); }");
    // 파일 끝(IIFE 시작 시점)에서는 부르지 않는다
    expect(script.slice(script.indexOf('  selected(); void refreshUser();'))).not.toContain('loadPool');
  });

  it('첫 화면에 풀 목록이 검색창보다 먼저 온다', () => {
    expect(script.indexOf('id="kwPool"')).toBeLessThan(script.indexOf('id="kwSearch"'));
    expect(script).toContain('최근 주요 뉴스 키워드');
    expect(script).toContain('이슈랭크가 수집한 뉴스의 랭킹에서 뽑은 키워드입니다');
  });
});

describe('키워드 풀 화면', () => {
  let h: ReturnType<typeof harness>;
  beforeEach(() => { h = harness(pool([item('누리호')])); });

  it('기본 30일로 부르고 항목 · 랭킹 날수 · 사건 수 · 섹션 이름을 보여 준다', async () => {
    await h.run();
    expect(h.calls).toEqual(['/keyword-pool?days=30']);
    expect(h.nodes.kwPool.innerHTML).toContain('data-kw-select="누리호"');
    expect(h.nodes.kwPool.innerHTML).toContain('3일 랭킹 · 사건 4건 · 정치 · IT·과학');
    expect(h.nodes.kwPoolStatus.textContent).toContain('키워드 1개');
    expect(h.nodes.kwPoolStatus.textContent).toContain('마지막 갱신');
    expect(h.nodes.kwPoolStatus.toggled).toBe(false);
    expect(h.buttons.map(b => b.pressed)).toEqual(['false', 'true']);
  });

  it('이미 고른 키워드는 눌린 상태로 그린다', async () => {
    const chosen = harness(pool([item('누리호'), item('반도체')]), ['누리호']);
    await chosen.run();
    const marks = [...chosen.nodes.kwPool.innerHTML.matchAll(/aria-pressed="(true|false)"/g)].map(m => m[1]);
    expect(marks).toEqual(['true', 'false']);
  });

  it('키워드 이름을 그대로 넣지 않고 escape한다', async () => {
    const evil = harness(pool([item('<img src=x onerror=alert(1)>')]));
    await evil.run();
    expect(evil.nodes.kwPool.innerHTML).not.toContain('<img');
    expect(evil.nodes.kwPool.innerHTML).toContain('&lt;img');
  });

  it('빈 이유 네 가지를 서로 다르게 안내한다', async () => {
    const cases: [Record<string, unknown> | Error, string][] = [
      [pool([], { firstDate: null, lastDate: null, updatedAt: null, events: 0, taggedEvents: 0 }), '아직 저장된 뉴스가 없습니다.'],
      [pool([], { events: 0, taggedEvents: 0 }), '저장된 이슈가 없습니다'],
      [pool([], { events: 10, taggedEvents: 0 }), '아직 키워드가 붙어 있지 않습니다'],
      [pool([], { events: 10, taggedEvents: 10 }), '여러 날 이어 랭킹에 오른 키워드가 없습니다'],
      [new Error('조회 실패'), '조회 실패'],
    ];
    const seen = new Set<string>();
    for (const [response, expected] of cases) {
      const one = harness(response);
      await one.run();
      expect(one.nodes.kwPoolStatus.textContent).toContain(expected);
      expect(one.nodes.kwPool.innerHTML).toBe('');
      seen.add(one.nodes.kwPoolStatus.textContent);
      expect(one.nodes.kwPoolStatus.toggled).toBe(response instanceof Error);
    }
    expect(seen.size).toBe(cases.length); // 네 가지 빈 상태 + 실패가 모두 다른 문구
  });
});

// 2026-12-08 사용자 요청: "모바일에서 볼 때 키워드가 너무 많아서 숨김 펼침 탭이 있었으면 좋겠네"
// 모바일은 항목이 한 줄에 하나씩 쌓이므로(30일 = 60개) 처음 8개만 보이고 나머지는 더 보기로 펼친다.
describe('목록이 길 때 접어 두기', () => {
  const many = (n: number) => pool(Array.from({ length: n }, (_, i) => item('키워드' + (i + 1))));
  const drawn = (h: ReturnType<typeof harness>) => [...h.nodes.kwPool.innerHTML.matchAll(/class="kw-pool-item"/g)].length;

  it('처음에는 8개만 그리고 남은 수를 단추에 적는다', async () => {
    const h = harness(many(13));
    await h.run();
    expect(drawn(h)).toBe(8);
    expect(h.nodes.kwPool.innerHTML).toContain('data-kw-select="키워드8"');
    expect(h.nodes.kwPool.innerHTML).not.toContain('data-kw-select="키워드9"');
    expect(h.nodes.kwPoolMore).toMatchObject({ hidden: false, textContent: '키워드 5개 더 보기' });
    expect(h.nodes.kwPoolMore.attrs['aria-expanded']).toBe('false');
    expect(h.nodes.kwPoolStatus.textContent).toContain('키워드 13개'); // 안내는 접은 수가 아니라 전체 수를 말한다
  });

  it('펼치면 전부 보이고 다시 누르면 접힌다 — 펼치기는 조회를 일으키지 않는다', async () => {
    const h = harness(many(13));
    await h.run();
    h.toggle();
    expect(drawn(h)).toBe(13);
    expect(h.nodes.kwPoolMore).toMatchObject({ hidden: false, textContent: '키워드 접기' });
    expect(h.nodes.kwPoolMore.attrs['aria-expanded']).toBe('true');
    h.toggle();
    expect(drawn(h)).toBe(8);
    expect(h.calls).toEqual(['/keyword-pool?days=30']); // 조회는 처음 한 번뿐
  });

  it('8개 이하면 단추를 숨긴다', async () => {
    const h = harness(many(8));
    await h.run();
    expect(drawn(h)).toBe(8);
    expect(h.nodes.kwPoolMore.hidden).toBe(true);
  });

  it('기간을 바꿔 다시 부르면 접힌 상태로 돌아간다', async () => {
    const h = harness(many(13));
    await h.run();
    h.toggle();
    expect(drawn(h)).toBe(13);
    await h.run();
    expect(drawn(h)).toBe(8);
    expect(h.nodes.kwPoolMore.textContent).toBe('키워드 5개 더 보기');
  });

  it('단추는 기간 단추와 같은 꼴이고 모바일에서 한 줄을 다 쓴다', () => {
    expect(script).toContain('class="chip-btn kw-pool-more"');
    expect(script).toContain("else if (b.id === 'kwPoolMore') { poolOpen = !poolOpen; renderPool(); }");
    expect(readFileSync('public/keywords.css', 'utf8')).toContain('.kw-pool-item, .kw-pool-more { width: 100%; }');
  });
});
