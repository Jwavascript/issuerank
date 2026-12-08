// 키워드 해설 화면(O15 B단계 · AC-17-9 · 검증표 줄7): keywords.js의 loadBrief를 떼어 VM에서 돌려
// 언제 부르는지 · 안내 구분 · 배경 칸 꼬리표 · escape · 근거 단추를 본다(브라우저 없이 확인할 수 있는 범위).
import { readFileSync } from 'node:fs';
import { createContext, runInContext } from 'node:vm';
import { describe, expect, it } from 'vitest';

const script = readFileSync('public/keywords.js', 'utf8');
const slice = script.slice(script.indexOf('  // 키워드 해설(O15 B단계'), script.indexOf('  async function subscription'));

type Box = { textContent: string; innerHTML: string; hidden: boolean; value: string; toggled: boolean | null };
const box = (value = ''): Box => ({ textContent: '', innerHTML: '', hidden: false, value, toggled: null });

function harness(response: unknown, terms: string[] = [], period = '30') {
  const nodes: Record<string, Box> = {
    kwBrief: box(), kwBriefBody: box(), kwBriefMeta: box(), kwBriefStatus: box(), kwPeriod: box(period),
  };
  const calls: string[] = [];
  const context = createContext({
    $: (id: string) => {
      const n = nodes[id];
      return {
        get textContent() { return n.textContent; }, set textContent(v: string) { n.textContent = v; },
        get innerHTML() { return n.innerHTML; }, set innerHTML(v: string) { n.innerHTML = v; },
        get hidden() { return n.hidden; }, set hidden(v: boolean) { n.hidden = v; },
        get value() { return n.value; },
        classList: { toggle: (_: string, on: boolean) => { n.toggled = on; } },
      };
    },
    api: async (path: string) => { calls.push(path); if (response instanceof Error) throw response; return response; },
    escape: (value: unknown) => String(value ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]!)),
    norm: (s: string) => s.normalize('NFKC').toLocaleLowerCase('ko').replace(/\s+/g, ' ').trim(),
    SEC: { pol: { name: '정치' }, it: { name: 'IT·과학' } },
    terms, briefRequest: 0, briefKey: '',
    Number, String, Boolean, Date, Set, Error, encodeURIComponent,
  });
  runInContext(slice, context);
  return { nodes, calls, run: async () => { await runInContext('loadBrief()', context); }, set: (next: string[]) => runInContext(`terms = ${JSON.stringify(next)}`, context) };
}

const brief = (overrides: Record<string, unknown> = {}) => ({
  createdAt: '2026-10-07T20:00:00.000Z', model: 'gpt-6.1-terra', days: 30, from: '2026-09-08', to: '2026-10-07',
  chars: 740, stats: { days: 3, events: 5, sources: 4, sections: ['pol', 'it'] }, eventIds: ['ev1', 'ev2'],
  headline: { text: '누리호 후속 사업이 확정 단계에 들어갔다.', eventIds: ['ev1'] },
  background: ['발사체는 위성을 우주로 올리는 로켓이다.'],
  glossary: [{ term: '발사체', plain: '위성을 올려 보내는 로켓이다.' }],
  stages: [{ label: '발사 성공', text: '3차 발사가 성공했다.', eventIds: ['ev1'] }, { label: '사업 확정', text: '후속 사업이 확정됐다.', eventIds: ['ev2'] }],
  issues: [{ text: '예산 규모를 두고 의견이 갈린다.', eventIds: ['ev2'] }],
  unconfirmed: [{ text: '다음 발사 시점은 정해지지 않았다.', eventIds: ['ev2'] }],
  ...overrides,
});
const response = (item: unknown, days = 30) => ({ keyword: '누리호', days, from: '2026-09-08', to: '2026-10-07', item });

describe('해설을 부르는 때', () => {
  it('키워드가 없으면 칸을 숨기고 조회하지 않는다', async () => {
    const h = harness(response(brief()), []);
    await h.run();
    expect(h.calls).toEqual([]);
    expect(h.nodes.kwBrief.hidden).toBe(true);
  });

  it('키워드가 2개 이상이면 조회하지 않고 하나만 고르라고 알린다', async () => {
    const h = harness(response(brief()), ['누리호', '반도체']);
    await h.run();
    expect(h.calls).toEqual([]);
    expect(h.nodes.kwBrief.hidden).toBe(false);
    expect(h.nodes.kwBriefStatus.textContent).toContain('하나만');
  });

  it('키워드가 하나면 그 키워드 · 기간으로 조회한다', async () => {
    const h = harness(response(brief()), ['누리호']);
    await h.run();
    expect(h.calls).toEqual(['/analysis?keyword=%EB%88%84%EB%A6%AC%ED%98%B8&days=30']);
  });

  it('기간은 7 · 30일 단추를 따르고 90일 · 직접 선택에서는 30일로 본다', async () => {
    for (const [period, days] of [['7', 7], ['30', 30], ['90', 30], ['custom', 30]] as const) {
      const h = harness(response(brief()), ['누리호'], period);
      await h.run();
      expect(h.calls[0]).toContain(`days=${days}`);
    }
  });

  it('같은 키워드 · 기간을 다시 보려 해도 두 번 조회하지 않는다', async () => {
    const h = harness(response(brief()), ['누리호']);
    await h.run();
    await h.run();
    expect(h.calls).toHaveLength(1);
  });

  it('키워드가 바뀌면 다시 조회한다', async () => {
    const h = harness(response(brief()), ['누리호']);
    await h.run();
    h.set(['반도체']);
    await h.run();
    expect(h.calls).toHaveLength(2);
  });
});

describe('그리기', () => {
  it('현황 · 흐름 · 쟁점 · 확인되지 않은 것과 코드가 센 숫자를 보여 준다', async () => {
    const h = harness(response(brief()), ['누리호']);
    await h.run();
    const html = h.nodes.kwBriefBody.innerHTML;
    expect(html).toContain('누리호 후속 사업이 확정 단계에 들어갔다.');
    expect(html).toContain('<b>발사 성공</b>');
    expect(html).toContain('예산 규모를 두고 의견이 갈린다.');
    expect(html).toContain('아직 확인되지 않은 것');
    expect(html).toContain('근거 사건 5건 · 보도된 날 3일 · 출처 4곳 · 정치 · IT·과학');
    expect(h.nodes.kwBriefMeta.textContent).toContain('2026-09-08 ~ 2026-10-07');
    expect(h.nodes.kwBriefStatus.textContent).toBe('');
  });

  it('배경 칸에는 수집한 보도에 없는 설명이라는 꼬리표를 붙인다', async () => {
    const h = harness(response(brief()), ['누리호']);
    await h.run();
    expect(h.nodes.kwBriefBody.innerHTML).toContain('수집한 보도에 없는 일반 배경 설명입니다.');
    expect(h.nodes.kwBriefBody.innerHTML).toContain('이 주제 알아두기');
  });

  it('배경 · 용어가 모두 버려졌으면 그 칸과 꼬리표를 넣지 않는다', async () => {
    const h = harness(response(brief({ background: [], glossary: [] })), ['누리호']);
    await h.run();
    expect(h.nodes.kwBriefBody.innerHTML).not.toContain('이 주제 알아두기');
    expect(h.nodes.kwBriefBody.innerHTML).not.toContain('수집한 보도에 없는');
  });

  it('빈 칸은 제목도 넣지 않는다', async () => {
    const h = harness(response(brief({ issues: [], unconfirmed: [] })), ['누리호']);
    await h.run();
    expect(h.nodes.kwBriefBody.innerHTML).not.toContain('쟁점');
    expect(h.nodes.kwBriefBody.innerHTML).not.toContain('아직 확인되지 않은 것');
  });

  it('항목마다 근거 단추를 달고 사건 id를 담는다', async () => {
    const h = harness(response(brief()), ['누리호']);
    await h.run();
    expect(h.nodes.kwBriefBody.innerHTML).toContain('data-kw-cite="ev1"');
    expect(h.nodes.kwBriefBody.innerHTML).toContain('>근거 1건</button>');
  });

  it('AI가 쓴 글도 모두 escape한다', async () => {
    const h = harness(response(brief({
      headline: { text: '<img src=x onerror=alert(1)>', eventIds: ['ev1'] },
      background: ['<script>bad()</script>'],
      glossary: [{ term: '<b>말</b>', plain: "'풀이'" }],
    })), ['누리호']);
    await h.run();
    const html = h.nodes.kwBriefBody.innerHTML;
    expect(html).not.toContain('<img');
    expect(html).not.toContain('<script>');
    expect(html).toContain('&lt;img');
    expect(html).toContain('&lt;b&gt;말&lt;/b&gt;');
  });
});

describe('안내 구분', () => {
  it('아직 없음 · 조회 실패 · 2개 이상이 서로 다른 문구다', async () => {
    const none = harness(response(null), ['누리호']);
    await none.run();
    const failed = harness(new Error('서버가 응답하지 않습니다'), ['누리호']);
    await failed.run();
    const many = harness(response(brief()), ['누리호', '반도체']);
    await many.run();

    const texts = [none.nodes.kwBriefStatus.textContent, failed.nodes.kwBriefStatus.textContent, many.nodes.kwBriefStatus.textContent];
    expect(new Set(texts).size).toBe(3);
    expect(texts[0]).toContain('아직 준비되지 않았습니다');
    expect(texts[0]).toContain('3건 미만'); // 재료 부족도 같은 자리에서 알린다
    expect(texts[1]).toContain('서버가 응답하지 않습니다');
    expect(none.nodes.kwBriefStatus.toggled).toBe(false);
    expect(failed.nodes.kwBriefStatus.toggled).toBe(true); // 실패만 빨간 글씨
  });

  it('실패한 뒤에는 다시 조회한다(캐시에 실패를 남기지 않는다)', async () => {
    const h = harness(new Error('끊김'), ['누리호']);
    await h.run();
    await h.run();
    expect(h.calls).toHaveLength(2);
  });
});

describe('좁은 화면 대비(CSS — 실제 360px 렌더링은 사용자 줄)', () => {
  const css = readFileSync('public/keywords.css', 'utf8');

  it('긴 낱말 · 주소가 칸을 넘지 않게 줄바꿈을 허용한다', () => {
    expect(css).toContain('.kw-brief p, .kw-brief li, .kw-brief dd { overflow-wrap: anywhere; }');
  });

  it('640px 이하에서 글자 · 들여쓰기를 줄인다', () => {
    const narrow = css.slice(css.indexOf('@media (max-width: 640px)'));
    expect(narrow).toContain('.kw-brief-head { font-size: 16px; }');
    expect(narrow).toContain('.kw-brief-stages, .kw-brief-list { padding-left: 18px; }');
  });

  it('근거 단추는 줄바꿈 없이 한 덩어리로 둔다', () => {
    expect(css).toContain('.kw-cite {');
    expect(css.slice(css.indexOf('.kw-cite {'))).toMatch(/^[^}]*white-space: nowrap/);
  });
});

describe('화면 붙는 자리', () => {
  it('검색할 때 함께 부르고 더 보기에서는 부르지 않는다', () => {
    expect(script).toContain("if (!more) { items = []; cursor = null; render(); $('kwCoverage').textContent = ''; void loadBrief(); }");
    expect([...script.matchAll(/void loadBrief\(\)/g)]).toHaveLength(2); // 검색 + 계정 바뀜
  });

  it('해설 칸은 검색 결과보다 위에 있다', () => {
    expect(script.indexOf('id="kwBrief"')).toBeLessThan(script.indexOf('id="kwResults"'));
  });

  it('타임라인 사건에 id를 붙여 근거 단추가 찾아갈 수 있다', () => {
    expect(script).toContain('id="kw-event-${escape(item.id)}"');
    expect(script).toContain("document.getElementById('kw-event-' + id)");
  });

  it('AI가 쓴 글임과 분석 범위 · 전망을 담지 않음을 늘 보여 준다', () => {
    expect(script).toContain('AI가 작성한 해설입니다. 이슈랭크가 수집한 뉴스에서만 분석하며 앞으로의 전망·투자 판단은 담지 않습니다.');
  });
});
