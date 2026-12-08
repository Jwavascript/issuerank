// 키워드 해설 규칙(O15 B단계 · AC-17-6 · 검증표 줄1·2): 근거 고르기 · 재료 부족 · 응답 검증 · 숫자 계산.
// AI · DB · 네트워크 없이 fixture로만 본다.
import { describe, expect, it } from 'vitest';
import {
  BRIEF_DAYS, briefEventIds, briefEvents, briefId, briefInput, briefLength, briefLines, briefTargets,
  inputHash, parseBrief, publicBrief, validateBrief, type BriefReply,
} from '../server/brief';
import type { PoolItem } from '../server/keyword-pool';
import type { StoredBrief } from '../server/keyword-store';
import { article, snapshot } from './helpers/keyword-fixture';
import type { TimelineArticle, TimelineIssue } from '../server/timeline';

// 사건 하나 = 같은 issueId의 기사 2건(출처 2곳 → 주요 보도 선정 이유 '여러 매체 보도')
let seq = 0;
function event(title: string, date: string): { articles: TimelineArticle[]; issue: TimelineIssue } {
  const id = `i${++seq}`;
  const at = `${date}T01:00:00.000Z`;
  return {
    articles: [
      article(seq * 10, { issueId: id, title, sourceId: 'one', publishedAt: at, description: '본문 설명문', link: `https://news.example/${seq}-a` }),
      article(seq * 10 + 1, { issueId: id, title: `${title} 관련`, sourceId: 'two', publishedAt: at, description: '다른 설명문', link: `https://news.example/${seq}-b` }),
    ],
    issue: { id, title, summary: [`${title} 요약 1`, '요약 2', '요약 3'] },
  };
}
function world(events: { articles: TimelineArticle[]; issue: TimelineIssue }[]) {
  return snapshot(events.flatMap(e => e.articles), { issues: events.map(e => e.issue) });
}
const THREE = () => [event('누리호 3차 발사 성공', '2026-10-01'), event('누리호 후속 사업 확정', '2026-10-03'), event('누리호 발사장 점검', '2026-10-05')];
const item = (name: string, sections: PoolItem['sections'] = ['it']) => ({ name, sections });

describe('근거 사건 고르기', () => {
  it('사건 제목에 키워드가 있는 것만 근거로 쓴다(설명문만 일치한 사건은 빼서 혼입을 막는다)', () => {
    const mixed = world([
      ...THREE(),
      event('학교 비정규직 총파업', '2026-10-06'), // 제목에 키워드 없음
    ]);
    // 설명문에 키워드를 넣어도 들어오지 않는다
    mixed.articles.push(article(999, { issueId: 'i4', title: '학교 비정규직 총파업 2', sourceId: 'three', description: '누리호 발사와 무관한 기사', publishedAt: '2026-10-06T01:00:00.000Z', link: 'https://news.example/x' }));
    const titles = briefEvents(mixed, '누리호', '2026-09-20', '2026-10-07').map(e => e.title);
    expect(titles).toEqual(['누리호 3차 발사 성공', '누리호 후속 사업 확정', '누리호 발사장 점검']);
    expect(titles.some(t => t.includes('총파업'))).toBe(false);
  });

  it('오래된 것 → 새것 순으로 돌려준다(흐름을 쓰는 입력)', () => {
    const events = briefEvents(world(THREE()), '누리호', '2026-09-20', '2026-10-07');
    expect(events.map(e => e.date)).toEqual(['2026-10-01', '2026-10-03', '2026-10-05']);
  });

  it('기간 밖 사건은 넣지 않는다', () => {
    const events = briefEvents(world(THREE()), '누리호', '2026-10-03', '2026-10-07');
    expect(events.map(e => e.date)).toEqual(['2026-10-03', '2026-10-05']);
  });
});

describe('재료 부족', () => {
  it('근거 사건이 3건 미만이면 null — AI를 부르지 않는다', () => {
    const two = world([event('누리호 3차 발사 성공', '2026-10-01'), event('누리호 후속 사업 확정', '2026-10-03')]);
    expect(briefInput(two, item('누리호'), 30, '2026-09-08', '2026-10-07')).toBeNull();
  });

  it('3건이면 입력을 만든다', () => {
    const input = briefInput(world(THREE()), item('누리호'), 30, '2026-09-08', '2026-10-07');
    expect(input?.evidence).toHaveLength(3);
    expect(input?.normalized).toBe('누리호');
  });
});

describe('AI 입력', () => {
  // 한 세계를 두 번 읽어 해시가 같은지 보려면 fixture의 기사 id · 링크가 같아야 한다(세계를 한 번만 만든다)
  const fixed = world(THREE());
  const input = briefInput(fixed, item('누리호'), 7, '2026-10-01', '2026-10-07')!;

  it('사건마다 e1부터 번호를 붙인다', () => {
    expect(input.evidence.map(e => e.no)).toEqual(['e1', 'e2', 'e3']);
  });

  it('줄은 날짜 · 제목 · 저장된 요약 · 선정 이유 · 출처 수만 담는다(기사 본문 없음)', () => {
    const [first] = briefLines(input);
    expect(first).toBe('e1 [2026-10-01] 누리호 3차 발사 성공 | 누리호 3차 발사 성공 요약 1 요약 2 요약 3 | 여러 매체 보도 · 출처 2곳');
    expect(briefLines(input)).toHaveLength(3);
  });

  it('숫자 칸은 코드가 센다', () => {
    expect(input.stats).toEqual({ days: 3, events: 3, sources: 2, sections: ['it'] });
  });

  it('같은 입력이면 같은 해시 · 기사가 늘면 달라진다', () => {
    const again = briefInput(fixed, item('누리호'), 7, '2026-10-01', '2026-10-07')!;
    expect(again.inputHash).toBe(input.inputHash);
    expect(briefId(input.normalized, 7, input.inputHash)).toBe(briefId('누리호', 7, again.inputHash));
    expect(briefId(input.normalized, 30, input.inputHash)).not.toBe(briefId(input.normalized, 7, input.inputHash));
    const events = briefEvents(fixed, '누리호', '2026-10-01', '2026-10-07');
    expect(inputHash(events.slice(0, 2))).not.toBe(input.inputHash);
  });
});

const reply = (overrides: Partial<BriefReply> = {}): BriefReply => ({
  headline: { text: '누리호 후속 사업이 확정 단계에 들어갔다.', events: ['e2'] },
  background: ['발사체는 위성을 우주로 올리는 로켓이다.', '한국은 자체 발사체를 만들어 왔다.'],
  glossary: [{ term: '발사체', plain: '위성을 우주로 올려 보내는 로켓이다.' }],
  stages: [
    { label: '발사 성공', text: '3차 발사가 성공했다.', events: ['e1'] },
    { label: '사업 확정', text: '후속 사업이 확정됐다.', events: ['e2', 'e3'] },
  ],
  issues: [{ text: '예산 규모를 두고 의견이 갈린다.', events: ['e2'] }],
  unconfirmed: [{ text: '다음 발사 시점은 정해지지 않았다.', events: ['e3'] }],
  ...overrides,
});

describe('응답 검증', () => {
  const input = briefInput(world(THREE()), item('누리호'), 30, '2026-09-08', '2026-10-07')!;
  const ids = input.evidence.map(e => e.event.id);

  it('사건 번호를 실제 사건 id로 바꾼다', () => {
    const body = validateBrief(reply(), input)!;
    expect(body.headline.eventIds).toEqual([ids[1]]);
    expect(body.stages[1].eventIds).toEqual([ids[1], ids[2]]);
  });

  it('입력에 없는 번호가 붙은 항목만 버리고 나머지는 살린다', () => {
    const body = validateBrief(reply({
      issues: [{ text: '없는 근거', events: ['e9'] }, { text: '있는 근거', events: ['e1'] }],
    }), input)!;
    expect(body.issues.map(i => i.text)).toEqual(['있는 근거']);
    expect(body.stages).toHaveLength(2); // 다른 칸은 그대로
  });

  it('흐름이 모두 버려지면 저장하지 않는다(null)', () => {
    expect(validateBrief(reply({ stages: [{ label: '단계', text: '글', events: ['e9'] }] }), input)).toBeNull();
    expect(validateBrief(reply({ stages: [] }), input)).toBeNull();
  });

  it('현황이 없거나 근거가 없으면 저장하지 않는다', () => {
    expect(validateBrief(reply({ headline: { text: '', events: ['e1'] } }), input)).toBeNull();
    expect(validateBrief(reply({ headline: { text: '글', events: [] } }), input)).toBeNull();
    expect(validateBrief(null, input)).toBeNull();
  });

  it('배경 · 용어 칸에서 숫자가 든 문장을 버린다(날짜 · 수치를 끌어오지 못하게)', () => {
    const body = validateBrief(reply({
      background: ['2026년에 시작됐다.', '발사체는 로켓이다.', '예산이 １조 원이다.'],
      glossary: [{ term: '발사체', plain: '3단 로켓이다.' }, { term: '위성', plain: '지구를 도는 장치다.' }],
    }), input)!;
    expect(body.background).toEqual(['발사체는 로켓이다.']);
    expect(body.glossary.map(g => g.term)).toEqual(['위성']);
  });

  it('칸마다 개수 상한을 지킨다', () => {
    const many = (n: number) => Array.from({ length: n }, (_, i) => ({ text: `글 ${'가'.repeat(i + 1)}`, events: ['e1'] }));
    const body = validateBrief(reply({
      stages: many(9).map((one, i) => ({ label: `단계${'나'.repeat(i + 1)}`, ...one })),
      issues: many(9), unconfirmed: many(9),
      background: ['하나', '둘', '셋', '넷'],
      glossary: [1, 2, 3, 4].map(n => ({ term: `말${'다'.repeat(n)}`, plain: `풀이${'라'.repeat(n)}` })),
    }), input)!;
    expect([body.stages.length, body.issues.length, body.unconfirmed.length, body.background.length, body.glossary.length]).toEqual([5, 3, 3, 3, 3]);
  });

  it('번호를 대문자로 · 공백을 붙여 써도 같은 사건으로 본다', () => {
    const body = validateBrief(reply({ issues: [{ text: '글', events: [' E1 '] }] }), input)!;
    expect(body.issues[0].eventIds).toEqual([ids[0]]);
  });

  it('같은 사건을 여러 번 적어도 근거 id는 한 번만 남는다', () => {
    const body = validateBrief(reply({ issues: [{ text: '글', events: ['e1', 'e1'] }] }), input)!;
    expect(body.issues[0].eventIds).toEqual([ids[0]]);
  });

  it('글자 수를 세고 쓰인 근거를 모은다', () => {
    const body = validateBrief(reply(), input)!;
    expect(briefLength(body)).toBeGreaterThan(80);
    expect(briefEventIds(body)).toEqual([ids[1], ids[0], ids[2]]);
  });
});

describe('만들 차례', () => {
  const pool = (name: string, extra: Partial<PoolItem> = {}): PoolItem =>
    ({ name, variants: [name], days: 3, events: 4, maxArticleCount: 7, sections: ['it'], firstDate: '2026-10-05', lastDate: '2026-10-07', ...extra });

  it('30일을 먼저, 그다음 7일 — 같은 기간 안에서는 풀 순서 그대로', () => {
    const targets = briefTargets([{ days: 7, items: [pool('가')] }, { days: 30, items: [pool('나'), pool('다')] }]);
    expect(targets.map(t => `${t.name}/${t.days}`)).toEqual(['나/30', '다/30', '가/7']);
  });

  it('정규화해 같은 키워드는 기간마다 한 번만 넣는다', () => {
    const targets = briefTargets([{ days: 30, items: [pool('누리호'), pool('누리호 '), pool('ＡＩ'), pool('ai')] }]);
    expect(targets.map(t => t.name)).toEqual(['누리호', 'ＡＩ']);
  });

  it('7 · 30이 아닌 기간은 넣지 않는다', () => {
    expect(briefTargets([{ days: 90, items: [pool('가')] }])).toEqual([]);
    expect(BRIEF_DAYS).toEqual([7, 30]);
  });
});

describe('조회 입력', () => {
  const now = Date.parse('2026-10-07T03:00:00+09:00');
  it('기본 30일 · 7일 · KST 오늘까지', () => {
    expect(parseBrief(new URLSearchParams({ keyword: '누리호' }), now))
      .toEqual({ keyword: '누리호', normalized: '누리호', days: 30, from: '2026-09-08', to: '2026-10-07' });
    expect(parseBrief(new URLSearchParams({ keyword: '누리호', days: '7' }), now)?.from).toBe('2026-10-01');
  });

  it('잘못된 입력은 null(400)', () => {
    for (const params of [{ keyword: '가' }, { keyword: '가'.repeat(41) }, { keyword: '' }, { keyword: '누리호', days: '90' }, { keyword: '누리호', days: '0' }, {}]) {
      expect(parseBrief(new URLSearchParams(params as Record<string, string>), now)).toBeNull();
    }
  });

  it('표기가 달라도 같은 정규화 키로 찾는다', () => {
    expect(parseBrief(new URLSearchParams({ keyword: '  ＡＩ  ' }), now)?.normalized).toBe('ai');
  });
});

describe('내려주는 모양', () => {
  it('정규화 키 · 입력 해시 · 토큰 수는 내려주지 않는다', () => {
    const input = briefInput(world(THREE()), item('누리호'), 30, '2026-09-08', '2026-10-07')!;
    const body = validateBrief(reply(), input)!;
    const row: StoredBrief = {
      id: 'abc', keyword: '누리호', normalized: '누리호', days: 30, from: input.from, to: input.to,
      inputHash: input.inputHash, model: 'gpt-6.1-terra', body, eventIds: briefEventIds(body), sections: ['it'],
      stats: input.stats, chars: briefLength(body), inputTokens: 4000, outputTokens: 2000, createdAt: '2026-10-07T20:00:00.000Z',
    };
    const out = publicBrief(row);
    expect(Object.keys(out)).not.toContain('normalized');
    expect(Object.keys(out)).not.toContain('inputHash');
    expect(JSON.stringify(out)).not.toContain('4000');
    expect(out.headline.text).toBe(body.headline.text);
    expect(out.stats.events).toBe(3);
  });
});
