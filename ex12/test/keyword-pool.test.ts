// 키워드 풀 규칙(O15 A단계 · US-17 · AC-17-1~3): DB · 네트워크 없이 순수 함수만. 시각은 setup.ts가 2026-10-07 12:00 KST로 고정
import { describe, expect, it } from 'vitest';
import { buildPool, isHanjaShort, parsePool, poolItems, rankedIssues, shortForm, termRows, termWrites, type PoolIssue, type PoolTerm } from '../server/keyword-pool';
import { poolIssue, poolSnapshot, poolTerms } from './helpers/keyword-fixture';

const issue = poolIssue;
const terms = poolTerms;

describe('terms 저장 규칙(AC-17-1)', () => {
  it('그룹2개 · 그룹마다 표기3개까지 남기고 자리 번호를 다시 매긴다', () => {
    expect(termRows('i1', [['삼성전자', '삼성', '삼성그룹', '버림'], ['실적', '잠정실적'], ['세 번째 그룹은 버림']])).toEqual([
      { issueId: 'i1', groupNo: 0, pos: 0, term: '삼성전자' },
      { issueId: 'i1', groupNo: 0, pos: 1, term: '삼성' },
      { issueId: 'i1', groupNo: 0, pos: 2, term: '삼성그룹' },
      { issueId: 'i1', groupNo: 1, pos: 0, term: '실적' },
      { issueId: 'i1', groupNo: 1, pos: 1, term: '잠정실적' },
    ]);
  });

  it('빈 말 · 40자 넘는 말 · 같은 그룹의 같은 표기를 버리고 자리를 메운다', () => {
    const long = 'ㄱ'.repeat(41);
    expect(termRows('i1', [['', '  ', long, '누리호', '누리호 ', '누리호'], []])).toEqual([
      { issueId: 'i1', groupNo: 0, pos: 0, term: '누리호' },
    ]);
    expect(termRows('i1', [['ㄱ'.repeat(40)], []])[0].term).toHaveLength(40); // 40자는 남는다(경계)
    expect(termRows('i1', [[], []])).toEqual([]);
  });

  it('쓸 행이 나오는 이슈만 지우고 다시 넣는다 — 규칙 경로 재실행이 전에 받아 둔 검색어를 지우지 않는다', () => {
    const rows = [
      { id: 'ai', terms: [['누리호'], ['발사']] },
      { id: 'rule', terms: [] },
      { id: 'junk', terms: [[''], ['  ']] },
    ];
    const { replaceIds, values } = termWrites(rows);
    expect(replaceIds).toEqual(['ai']);
    expect(values.map(v => v.term)).toEqual(['누리호', '발사']);
    expect(termWrites([{ id: 'rule', terms: [] }])).toEqual({ replaceIds: [], values: [] });
  });
});

describe('풀 재료 고르기(AC-17-2)', () => {
  it('날짜 · 섹션마다 D16 순서 상위5개만 쓴다', () => {
    const many: PoolIssue[] = Array.from({ length: 7 }, (_, i) => issue(`e${i}`, { articleCount: 10 - i }));
    const other = issue('other', { section: 'pol', articleCount: 1 });
    const day2 = issue('day2', { date: '2026-10-06', articleCount: 1 });
    expect(rankedIssues([...many, other, day2]).map(i => i.id)).toEqual(['e0', 'e1', 'e2', 'e3', 'e4', 'other', 'day2']);
  });

  it('순위 밖 이슈의 키워드는 풀에 들어가지 않는다', () => {
    const issues = Array.from({ length: 6 }, (_, i) => issue(`e${i}`, { articleCount: 10 - i, date: i < 3 ? '2026-10-07' : '2026-10-06' }));
    // eco 2026-10-07은 e0·e1·e2(3개 모두 상위), 2026-10-06은 e3·e4·e5
    const rows = issues.flatMap(i => terms(i.id, [['키워드' + i.id], ['행동']]));
    expect(poolItems(issues, rows)).toEqual([]); // 모두 랭킹 날수 1일 → 제외
  });

  it('랭킹에 하루만 오른 키워드는 빼고 2일 이상만 남긴다', () => {
    const issues = [issue('a'), issue('b', { date: '2026-10-06' }), issue('c', { date: '2026-10-05' })];
    const rows = [...terms('a', [['누리호'], ['발사']]), ...terms('b', [['누리호'], ['점검']]), ...terms('c', [['한번만'], ['발표']])];
    const items = poolItems(issues, rows);
    expect(items.map(i => i.name)).toEqual(['누리호']);
    expect(items[0]).toMatchObject({ days: 2, events: 2, sections: ['eco'], firstDate: '2026-10-06', lastDate: '2026-10-07' });
  });

  it('같은 대상의 표기는 한 항목으로 합치고 많이 쓰인 표기를 이름으로 쓴다', () => {
    const issues = [issue('a'), issue('b', { date: '2026-10-06' }), issue('c', { date: '2026-10-05' }), issue('d', { date: '2026-10-04' })];
    const rows = [...terms('a', [['미국', '美'], ['관세']]), ...terms('b', [['美'], ['협상']]),
      ...terms('c', [['미국'], ['발표']]), ...terms('d', [['미국'], ['회담']])];
    const items = poolItems(issues, rows);
    expect(items).toHaveLength(1);
    // 美 2번 · 미국 3번 → 많이 쓰인 표기가 이름, 적게 쓰인 표기는 variants에만 남는다
    expect(items[0]).toMatchObject({ name: '미국', days: 4, events: 4 });
    expect(items[0].variants).toEqual(['미국', '美']); // 많이 쓰인 순
  });

  it('그룹2(핵심 행동)는 풀에 넣지 않는다', () => {
    const issues = [issue('a'), issue('b', { date: '2026-10-06' })];
    const rows = [...terms('a', [['누리호'], ['발사']]), ...terms('b', [['누리호'], ['발사']])];
    expect(poolItems(issues, rows).map(i => i.name)).toEqual(['누리호']);
  });

  it('보도량은 일별 수를 더하지 않고 가장 큰 값만 쓴다', () => {
    const issues = [issue('a', { articleCount: 4 }), issue('b', { date: '2026-10-06', articleCount: 9 })];
    const rows = [...terms('a', [['반도체'], ['수출']]), ...terms('b', [['반도체'], ['투자']])];
    expect(poolItems(issues, rows)[0].maxArticleCount).toBe(9); // 13이 아니다
  });

  it('섹션은 화면 순서(pol→it)로, 정렬은 랭킹 날수 → 사건 수 → 보도량 → 이름', () => {
    const days = ['2026-10-07', '2026-10-06', '2026-10-05', '2026-10-04'];
    const issues: PoolIssue[] = [];
    const rows: PoolTerm[] = [];
    // 사흘 = 삼일키워드(it·pol 두 섹션), 나흘 = 나흘키워드, 이틀 = 가·나 둘(사건 수 · 이름으로 갈림)
    days.forEach((date, n) => {
      issues.push(issue(`four${n}`, { date, section: 'pol', articleCount: 2 }));
      rows.push(...terms(`four${n}`, [['나흘키워드'], ['행동']]));
    });
    days.slice(0, 3).forEach((date, n) => {
      issues.push(issue(`three${n}`, { date, section: n === 0 ? 'it' : 'pol', articleCount: 2 }));
      rows.push(...terms(`three${n}`, [['삼일키워드'], ['행동']]));
    });
    days.slice(0, 2).forEach((date, n) => {
      issues.push(issue(`two${n}`, { date, section: 'soc', articleCount: 2 }));
      rows.push(...terms(`two${n}`, [['가키워드'], ['행동']]));
      issues.push(issue(`two${n}b`, { date, section: 'soc', articleCount: 2 }));
      rows.push(...terms(`two${n}b`, [['나키워드'], ['행동']]));
    });
    const items = poolItems(issues, rows);
    expect(items.map(i => i.name)).toEqual(['나흘키워드', '삼일키워드', '가키워드', '나키워드']);
    expect(items[1].sections).toEqual(['pol', 'it']);
  });

  it('최대60개까지만 돌려준다', () => {
    const issues: PoolIssue[] = [];
    const rows: PoolTerm[] = [];
    const sections = ['pol', 'eco', 'soc', 'cul', 'wor', 'it'] as const;
    // 날짜 · 섹션마다 상위5개뿐 → 한 날짜에 키워드30개(6섹션 × 5). 두 날짜씩 짝지어 랭킹 날수2일을 만들고 짝 3개 = 키워드90개
    for (let pair = 0; pair < 3; pair++) {
      for (const date of [`2026-10-0${pair * 2 + 2}`, `2026-10-0${pair * 2 + 3}`]) {
        for (let k = 0; k < 30; k++) {
          const name = `키워드${String(pair * 30 + k).padStart(2, '0')}`;
          const id = `${name}-${date}`;
          issues.push(issue(id, { date, section: sections[k % 6], articleCount: 5 }));
          rows.push(...terms(id, [[name], ['행동']]));
        }
      }
    }
    const items = poolItems(issues, rows);
    expect(items).toHaveLength(60);
    expect(new Set(items.map(i => i.days))).toEqual(new Set([2]));
  });
});

describe('풀 조회 입력과 응답(AC-17-3)', () => {
  const params = (q: string) => new URLSearchParams(q);
  it('기본30일 · days=7만 받고 그 밖은 거절한다', () => {
    expect(parsePool(params(''))).toEqual({ days: 30, from: '2026-09-08', to: '2026-10-07' });
    expect(parsePool(params('days=7'))).toEqual({ days: 7, from: '2026-10-01', to: '2026-10-07' });
    for (const bad of ['days=0', 'days=1', 'days=90', 'days=-7', 'days=abc', 'days=', 'days=7.0.1']) expect(parsePool(params(bad))).toBeNull();
  });

  it('기간 밖 이슈는 집계에서 뺀다', () => {
    const inside = [issue('a'), issue('b', { date: '2026-10-06' })];
    const outside = issue('old', { date: '2026-09-01' });
    const rows = [...terms('a', [['누리호'], ['발사']]), ...terms('b', [['누리호'], ['점검']]), ...terms('old', [['누리호'], ['예전']])];
    const result = buildPool(poolSnapshot([...inside, outside], rows), parsePool(params('days=7'))!);
    expect(result).toMatchObject({ days: 7, from: '2026-10-01', to: '2026-10-07', total: 1, firstDate: '2026-10-01', lastDate: '2026-10-07' });
    expect(result.items[0]).toMatchObject({ name: '누리호', days: 2, events: 2 });
    expect(result).toMatchObject({ events: 2, taggedEvents: 2 }); // 기간 밖 이슈는 세지 않는다
  });

  it('자료가 없으면 빈 목록이고 저장 범위 칸은 그대로 내려준다', () => {
    const result = buildPool(poolSnapshot([], [], { firstDate: null, lastDate: null, updatedAt: null }), parsePool(params(''))!);
    expect(result).toMatchObject({ total: 0, items: [], events: 0, taggedEvents: 0, firstDate: null, lastDate: null, updatedAt: null });
  });

  it('검색어가 아직 안 붙은 기간은 events는 있고 taggedEvents가 0이다(화면이 빈 이유를 가르는 값)', () => {
    const result = buildPool(poolSnapshot([issue('a'), issue('b', { date: '2026-10-06' })], []), parsePool(params('days=7'))!);
    expect(result).toMatchObject({ total: 0, events: 2, taggedEvents: 0 });
  });
});

// 2026-12-08 운영 확인: 모델이 OR 검색에 쓸모 있는 공존 주체를 한 그룹에 넣어
// `삼성전자=SK하이닉스` · `닛케이=일본=日=자민당`처럼 다른 대상이 한 항목으로 합쳐졌다(사용자 결정: 축약 관계만 합친다).
describe('표기 합침은 축약 관계일 때만(AC-17-2)', () => {
  const two = (groups: string[][]) => {
    const issues = [issue('a'), issue('b', { date: '2026-10-06' })];
    return poolItems(issues, [...terms('a', groups), ...terms('b', groups)]);
  };

  it('줄임말 · 공백 차이는 합친다', () => {
    expect(shortForm('국힘', '국민의힘')).toBe(true);
    expect(shortForm('증안펀드', '증권시장안정펀드')).toBe(true);
    expect(shortForm('sk하닉', 'sk하이닉스')).toBe(true);
    expect(shortForm('젠슨 황', '젠슨황')).toBe(true);
    expect(two([['국민의힘', '국힘'], ['공천']]).map(i => i.name)).toEqual(['국민의힘']);
  });

  it('함께 쓰였을 뿐인 다른 대상은 따로 둔다 — 경쟁사 · 계열 인물 · 국가/정당', () => {
    for (const [a, b] of [['삼성전자', 'sk하이닉스'], ['오픈ai', '앤트로픽'], ['스페이스x', '테슬라'], ['최태원', '노소영'], ['닛케이', '일본'], ['이재명', '대통령']])
      expect(shortForm(a, b)).toBe(false);
    const items = two([['삼성전자', 'SK하이닉스', 'SK하닉'], ['실적']]);
    expect(items.map(i => i.name)).toEqual(['삼성전자', 'SK하이닉스']); // 날수 · 사건 수 · 보도량이 같아 이름 순
    expect(items.find(i => i.name === 'SK하이닉스')!.variants).toEqual(['SK하이닉스', 'SK하닉']);
  });

  it('연속으로 들어 있기만 한 말은 합치지 않는다 — 더 넓거나 좁은 다른 대상이다', () => {
    expect(shortForm('한국', '한국은행')).toBe(false);
    expect(shortForm('삼성', '삼성전자')).toBe(false);
    expect(two([['한국은행', '한국'], ['기준금리']]).map(i => i.name)).toEqual(['한국', '한국은행']);
  });

  it('1글자 한자 약칭은 주체가 하나일 때만 합친다', () => {
    expect(isHanjaShort('美')).toBe(true);
    expect(isHanjaShort('日')).toBe(true);
    expect(isHanjaShort('미국')).toBe(false);
    expect(two([['미국', '美'], ['관세']]).map(i => i.name)).toEqual(['미국']);
  });

  it('무엇의 약칭인지 모르는 1글자 한자는 항목으로 내지 않는다(사슬을 막는다)', () => {
    expect(two([['닛케이', '일본', '日'], ['상승']]).map(i => i.name)).toEqual(['닛케이', '일본']); // 日 없음 · 둘은 따로
  });

  it('한자 약칭이 이슈를 건너 다른 주체를 잇지 않는다', () => {
    // 2026-12-08 운영: 합침을 축약 관계로 좁힌 뒤에도 `일본=日`(이슈 a)과 `닛케이=日`(이슈 b)이 日을 타고 이어져
    // `일본 [일본/닛케이/日]` 한 항목으로 나왔다. 한자는 **그 이슈 안에서만** 붙이므로 이제 이어지지 않는다.
    const issues = [issue('a'), issue('b', { date: '2026-10-06' }), issue('c', { date: '2026-10-05' }), issue('d', { date: '2026-10-04' })];
    const rows = [...terms('a', [['일본', '日'], ['증시']]), ...terms('b', [['닛케이', '日'], ['상승']]),
      ...terms('c', [['일본', '日'], ['관세']]), ...terms('d', [['닛케이', '日'], ['하락']])];
    const items = poolItems(issues, rows);
    expect(items.map(i => i.name)).toEqual(['닛케이', '일본']); // 날수 · 사건 수가 같아 이름 순
    expect(items.map(i => i.variants)).toEqual([['닛케이', '日'], ['일본', '日']]); // 같은 한자가 두 항목의 표기일 수 있다
  });

  it('이름에는 1글자 한자를 쓰지 않는다 — 더 많이 쓰였더라도', () => {
    const issues = [issue('a'), issue('b', { date: '2026-10-06' }), issue('c', { date: '2026-10-05' })];
    const rows = [...terms('a', [['美', '미국'], ['관세']]), ...terms('b', [['美'], ['협상']]), ...terms('c', [['美'], ['발표']])];
    const items = poolItems(issues, rows);
    expect(items).toHaveLength(1);
    expect(items[0]).toMatchObject({ name: '미국', days: 3, events: 3 }); // 美 3번 · 미국 1번이어도 사람이 읽는 말이 이름
    expect(items[0].variants).toEqual(['미국', '美']);
  });
});
