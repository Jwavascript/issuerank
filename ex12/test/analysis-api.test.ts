// 키워드 해설 조회 API(O15 B단계 · AC-17-8 · 검증표 줄6): 로그인 불필요 · 입력 검사 · 없으면 item null ·
// no-store · 개인 자료 0 · 정규화해 찾기. 생성(AI)은 이 경로에 없다.
import { describe, expect, it } from 'vitest';
import { createApp } from '../server/app';
import { memoryStore } from '../server/sample';
import type { BriefBody } from '../server/brief';
import type { BriefRow } from '../server/keyword-store';
import { memoryKeywords } from './helpers/keyword-fixture';

const body = (): BriefBody => ({
  headline: { text: '누리호 사업이 다음 단계로 넘어갔다.', eventIds: ['ev1'] },
  background: ['발사체는 위성을 올리는 로켓이다.'],
  glossary: [{ term: '발사체', plain: '위성을 올려 보내는 로켓이다.' }],
  stages: [{ label: '발사 성공', text: '3차 발사가 성공했다.', eventIds: ['ev1'] }],
  issues: [{ text: '예산을 두고 의견이 갈린다.', eventIds: ['ev2'] }],
  unconfirmed: [],
});
const row = (overrides: Partial<BriefRow> = {}): BriefRow => ({
  id: 'brief-1', keyword: '누리호', normalized: '누리호', days: 30, from: '2026-09-08', to: '2026-10-07',
  inputHash: 'hash-1', model: 'gpt-6.1-terra', body: body(), eventIds: ['ev1', 'ev2'], sections: ['it'],
  stats: { days: 3, events: 3, sources: 2, sections: ['it'] }, chars: 120, inputTokens: 4000, outputTokens: 2000,
  ...overrides,
});

function setup() {
  const fixture = memoryKeywords();
  const auth = { handler: async () => new Response(null, { status: 404 }), api: { getSession: async ({ headers }: { headers: Headers }) => headers.has('x-user') ? { user: { id: headers.get('x-user')! } } : null } };
  const app = createApp(memoryStore, auth, fixture.store);
  const call = (query: string, user: string | null = null) =>
    app.request('/api/analysis' + query, { headers: user ? { 'x-user': user } : {} });
  return { ...fixture, call };
}

describe('키워드 해설 조회', () => {
  it('로그인 없이 열리고 no-store이며 저장한 글을 그대로 내려준다', async () => {
    const { call, store } = setup();
    await store.saveBrief(row());
    const res = await call('?keyword=누리호');
    expect(res.status).toBe(200);
    expect(res.headers.get('Cache-Control')).toBe('no-store');
    const data = await res.json();
    expect(data).toMatchObject({ keyword: '누리호', days: 30, item: { model: 'gpt-6.1-terra', chars: 120 } });
    expect(data.item.headline.text).toBe('누리호 사업이 다음 단계로 넘어갔다.');
    expect(data.item.stages[0].label).toBe('발사 성공');
    expect(data.item.stats).toEqual({ days: 3, events: 3, sources: 2, sections: ['it'] });
  });

  it('아직 없으면 200 · item null(조회 실패와 구분된다)', async () => {
    const { call } = setup();
    const res = await call('?keyword=기준금리');
    expect(res.status).toBe(200);
    expect(await res.json()).toEqual({ keyword: '기준금리', days: 30, from: expect.any(String), to: expect.any(String), item: null });
  });

  it('기간은 7 · 30일만 받고 기간이 다르면 다른 글이다', async () => {
    const { call, store } = setup();
    await store.saveBrief(row({ id: 'b30', days: 30, chars: 300 }));
    await store.saveBrief(row({ id: 'b7', days: 7, chars: 700 }));
    expect((await (await call('?keyword=누리호&days=7')).json()).item.chars).toBe(700);
    expect((await (await call('?keyword=누리호&days=30')).json()).item.chars).toBe(300);
    expect((await call('?keyword=누리호&days=90')).status).toBe(400);
    expect((await call('?keyword=누리호&days=0')).status).toBe(400);
  });

  it('키워드가 없거나 2~40자가 아니면 400', async () => {
    const { call } = setup();
    expect((await call('')).status).toBe(400);
    expect((await call('?keyword=가')).status).toBe(400);
    expect((await call('?keyword=' + encodeURIComponent('가'.repeat(41)))).status).toBe(400);
  });

  it('표기가 달라도 정규화해 찾는다', async () => {
    const { call, store } = setup();
    await store.saveBrief(row({ keyword: 'ＡＩ 반도체', normalized: 'ai 반도체' }));
    expect((await (await call('?keyword=' + encodeURIComponent('AI  반도체'))).json()).item).not.toBeNull();
  });

  it('같은 키워드 · 기간에 글이 여럿이면 가장 최근 것만 보인다(옛 글은 지우지 않는다)', async () => {
    const { call, store, briefs } = setup();
    await store.saveBrief(row({ id: 'old', chars: 100 }));
    await store.saveBrief(row({ id: 'new', inputHash: 'hash-2', chars: 200 }));
    expect((await (await call('?keyword=누리호')).json()).item.chars).toBe(200);
    expect(briefs).toHaveLength(2);
  });

  it('응답에 정규화 키 · 입력 해시 · 토큰 수 · 개인 자료가 없다', async () => {
    const { call, store } = setup();
    await store.saveBrief(row());
    const text = await (await call('?keyword=누리호', 'one')).text();
    for (const secret of ['normalized', 'inputHash', 'hash-1', '4000', '2000', 'userId']) expect(text).not.toContain(secret);
  });

  it('로그인해도 같은 글이 보인다(개인별 글이 아니다)', async () => {
    const { call, store } = setup();
    await store.saveBrief(row());
    const anonymous = await (await call('?keyword=누리호')).text();
    const signedIn = await (await call('?keyword=누리호', 'one')).text();
    expect(signedIn).toBe(anonymous);
  });
});
