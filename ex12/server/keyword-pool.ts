// 키워드 풀 규칙(O15 A단계 · US-17 · AC-17-1~3): 저장한 terms → 사용자가 고를 수 있는 키워드 목록.
// DB · 환경 변수 · 네트워크를 읽지 않는 순수 규칙만 둔다. DB 구현은 db/keywords.ts의 dbKeywordStore.pool, 라우트는 routes/keywords.ts
import { compareIssues, SECTIONS, type SectionKey } from './ranking';
import { dayShift, kstDate, normalize } from './timeline';

export type PoolIssue = { id: string; date: string; section: SectionKey; articleCount: number; importance: number; latestPublishedAt: string };
export type PoolTerm = { issueId: string; groupNo: number; pos: number; term: string };
export type PoolSnapshot = { issues: PoolIssue[]; terms: PoolTerm[]; firstDate: string | null; lastDate: string | null; updatedAt: string | null };
export type PoolItem = {
  name: string; variants: string[]; days: number; events: number; maxArticleCount: number;
  sections: SectionKey[]; firstDate: string; lastDate: string;
};
export type PoolQuery = { days: number; from: string; to: string };

export const POOL_DAYS = [7, 30]; // 화면 단추 2개뿐. 기간을 자유 입력으로 열지 않는다(집계 비용 · 캐시 때문)
const TOP = 5; // 날짜 · 섹션마다 랭킹 상위 몇 개까지 풀의 재료로 쓰는지(화면 랭킹과 같은 수)
const MIN_DAYS = 2; // 랭킹에 오른 날이 1일뿐인 키워드는 흐름이 없어 넣지 않는다(AC-17-2)
const MAX_ITEMS = 60;
const SUBJECT_GROUP = 0; // group_no 0 = 사건 주체 고유명사. 1(핵심 행동, 예 '발사' · '승인')은 저장만 하고 풀에 쓰지 않는다
const MAX_GROUPS = 2, MAX_POS = 3; // issue_terms의 CHECK와 같은 한도
const MAX_TERM = 40; // 한 표기의 최대 길이(코드 포인트) = 관심 키워드 저장 상한과 같음. 긴 구절은 키워드가 아니므로 버린다

/** `days`만 받음(기본 30). 기간은 KST 오늘까지 days일(타임라인 기본과 같은 셈법). 그 밖의 값은 null = 400 */
export function parsePool(params: URLSearchParams, now = Date.now()): PoolQuery | null {
  const raw = params.get('days');
  const days = raw === null ? 30 : Number(raw);
  if (!POOL_DAYS.includes(days)) return null;
  const to = kstDate(now);
  return { days, from: dayShift(to, -(days - 1)), to };
}

/**
 * 이슈 하나의 terms → 저장할 행. 그룹 2개 · 그룹마다 표기 3개까지(표의 CHECK와 같음),
 * 빈 말 · 40자 넘는 말 · 같은 그룹 안 같은 표기는 버린다. 묶기(AI)와 메우기가 같은 규칙을 쓰게 한 곳에 둔다.
 */
export function termRows(issueId: string, terms: string[][]): PoolTerm[] {
  return terms.slice(0, MAX_GROUPS).flatMap((group, groupNo) => {
    const seen = new Set<string>();
    return group
      .map(term => term.trim())
      .filter(term => {
        const key = normalize(term);
        if (!key || [...term].length > MAX_TERM || seen.has(key)) return false;
        seen.add(key);
        return true;
      })
      .slice(0, MAX_POS)
      .map((term, pos) => ({ issueId, groupNo, pos, term }));
  });
}

/**
 * 저장할 이슈들 → 바꿀 것(replaceIds = 그 이슈의 기존 행을 지우고 다시 넣음) · 넣을 행(values).
 * 쓸 행이 나오는 이슈만 replaceIds에 들어간다 → terms가 없는 규칙 경로 재실행이 전에 받아 둔 검색어를 지우지 않는다(AC-17-1).
 */
export function termWrites(rows: { id: string; terms: string[][] }[]): { replaceIds: string[]; values: PoolTerm[] } {
  const values = rows.flatMap(row => termRows(row.id, row.terms));
  return { replaceIds: [...new Set(values.map(v => v.issueId))], values };
}

/** 날짜 · 섹션마다 D16 순서(compareIssues) 상위 5개. 화면 랭킹 · 위젯과 같은 순서를 그대로 쓴다 */
export function rankedIssues(issues: PoolIssue[]): PoolIssue[] {
  const groups = new Map<string, PoolIssue[]>();
  for (const issue of issues) {
    const key = `${issue.date}|${issue.section}`;
    const list = groups.get(key) ?? [];
    list.push(issue);
    groups.set(key, list);
  }
  return [...groups.values()].flatMap(list => [...list].sort(compareIssues).slice(0, TOP));
}

const byName = (a: string, b: string) => a.localeCompare(b, 'ko');

/** 공백을 지운 글자 목록. `normalize`는 공백을 한 칸으로 줄이기만 하므로 `젠슨 황`↔`젠슨황`을 여기서 맞춘다 */
const tight = (key: string) => [...key.replace(/\s+/gu, '')];

/** 1글자 한자 약칭(제목에 쓰이는 美 · 中 · 日 · 李 …). 한글과 글자 관계가 없어 줄임말 규칙으로는 못 잡는다 */
export const isHanjaShort = (key: string) => /^\p{sc=Han}$/u.test(key.replace(/\s+/gu, ''));

/**
 * 축약 관계인가. 공백만 다르거나(`젠슨 황`), 짧은 쪽이 긴 쪽의 글자를 **건너뛰며** 모두 쓰는 줄임말이면 같은 대상으로 본다
 * (`국힘` ⊂ `국민의힘` · `증안펀드` ⊂ `증권시장안정펀드` · `sk하닉` ⊂ `sk하이닉스`).
 * 연속으로 들어 있기만 한 말은 합치지 않는다 — `한국`과 `한국은행`, `삼성`과 `삼성전자`는 다른 대상이기 때문이다.
 */
export function shortForm(a: string, b: string): boolean {
  const [x, y] = [tight(a), tight(b)];
  if (x.join('') === y.join('')) return true;
  const [short, long] = x.length <= y.length ? [x, y] : [y, x];
  if (short.length < 2 || short.length === long.length) return false;
  if (long.join('').includes(short.join(''))) return false; // 연속 포함 = 더 넓거나 좁은 다른 대상
  let i = 0;
  for (const ch of long) if (ch === short[i] && ++i === short.length) return true;
  return false;
}

/**
 * 풀 항목 만들기. 같은 이슈 · 같은 그룹에 함께 쓰인 표기는 한 항목으로 합친다(AC-17-2 — AI가 그 사건에서 같은 대상의
 * 변형이라고 쓴 것만 근거로 삼고, 글자 비슷함이나 뜻 추정으로 합치지 않는다). 합침은 이어질 수 있어 variants를 함께 돌려준다.
 * 보도량은 **일별 수를 더하지 않고** 가장 큰 값만 쓴다(날짜 사이 기사 범위가 겹치므로 — O14와 같은 금지).
 */
export function poolItems(issues: PoolIssue[], terms: PoolTerm[]): PoolItem[] {
  const ranked = new Map(rankedIssues(issues).map(issue => [issue.id, issue]));
  // 이슈마다 주체 그룹 표기(정규화 키 → 쓰인 표기 그대로)
  const perIssue = new Map<string, Map<string, string>>();
  for (const row of terms) {
    if (row.groupNo !== SUBJECT_GROUP || !ranked.has(row.issueId)) continue;
    const key = normalize(row.term);
    if (!key) continue;
    const mine = perIssue.get(row.issueId) ?? new Map<string, string>();
    if (!mine.has(key)) mine.set(key, row.term.trim());
    perIssue.set(row.issueId, mine);
  }

  const parent = new Map<string, string>();
  const root = (key: string): string => {
    const up = parent.get(key);
    if (up === undefined || up === key) return key;
    const top = root(up);
    parent.set(key, top);
    return top;
  };
  const union = (a: string, b: string) => {
    const [x, y] = [root(a), root(b)];
    if (x !== y) parent.set(y, x);
  };
  // 같은 이슈 · 같은 그룹에 함께 쓰였어도 **축약 관계일 때만** 합친다.
  // 모델이 OR 검색에 쓸모 있는 공존 주체(경쟁사 · 계열 인물 · 국가/정당)를 한 그룹에 넣는 일이 있어,
  // 함께 쓰였다는 이유만으로 합치면 `삼성전자=SK하이닉스`처럼 다른 대상이 한 항목이 되고 그 합침이 이슈를 건너 이어진다(2026-12-08 운영 확인).
  for (const keys of perIssue.values()) {
    const all = [...keys.keys()];
    for (const key of all) parent.set(key, parent.get(key) ?? key);
    for (let i = 0; i < all.length; i++)
      for (let j = i + 1; j < all.length; j++) if (shortForm(all[i], all[j])) union(all[i], all[j]);
  }

  // 1글자 한자 약칭을 붙일 자리. 글자 관계가 없어 줄임말 규칙으로는 못 잡으므로 그 이슈의 한자 아닌 주체 표기가
  // **딱 하나**일 때 그것을 자리로 본다. union으로 합치지는 않는다 — 합치면 `일본=日`과 `닛케이=日`이 이슈를 건너
  // `일본=닛케이` 사슬을 만든다(2026-12-08 운영 확인: 첫 수정 뒤에도 이 사슬만 남아 있었다).
  const hostOf = (keys: Map<string, string>) => {
    const plain = [...keys.keys()].filter(key => !isHanjaShort(key));
    return plain.length === 1 ? root(plain[0]) : null;
  };
  // 한자가 혼자 쓰인 이슈(제목이 `美, 관세 인상`뿐인 사건)를 어디에 보탤지: 기간 안에서 그 한자가 붙은 자리가 하나뿐일 때만 보탠다
  const hanHosts = new Map<string, Set<string>>();
  for (const keys of perIssue.values()) {
    const host = hostOf(keys);
    if (host === null) continue;
    for (const key of keys.keys())
      if (isHanjaShort(key)) (hanHosts.get(key) ?? hanHosts.set(key, new Set<string>()).get(key)!).add(host);
  }

  type Bucket = { spellings: Map<string, number>; dates: Set<string>; events: Set<string>; sections: Set<SectionKey>; maxArticleCount: number };
  const buckets = new Map<string, Bucket>();
  for (const [issueId, keys] of perIssue) {
    const issue = ranked.get(issueId)!;
    const host = hostOf(keys);
    for (const [key, spelling] of keys) {
      // 한자 약칭은 그 이슈의 자리에 붙이고, 혼자 쓰인 이슈는 기간 안의 자리가 하나뿐일 때만 보탠다.
      // 자리를 못 정한 한자는 사람이 고를 키워드가 아니다(저장 · 제목 검색에는 그대로 쓴다)
      const only = hanHosts.get(key);
      const id = isHanjaShort(key) ? host ?? (only?.size === 1 ? [...only][0] : null) : root(key);
      if (id === null) continue;
      const bucket = buckets.get(id)
        ?? { spellings: new Map<string, number>(), dates: new Set<string>(), events: new Set<string>(), sections: new Set<SectionKey>(), maxArticleCount: 0 };
      bucket.spellings.set(spelling, (bucket.spellings.get(spelling) ?? 0) + 1);
      bucket.dates.add(issue.date);
      bucket.events.add(issue.id);
      bucket.sections.add(issue.section);
      bucket.maxArticleCount = Math.max(bucket.maxArticleCount, issue.articleCount);
      buckets.set(id, bucket);
    }
  }

  return [...buckets.values()]
    .map((bucket): PoolItem => {
      // 이름은 사람이 읽는 말로 둔다: 1글자 한자 약칭을 맨 뒤로 → 많이 쓰인 순 → 같으면 줄임말보다 온말(긴 표기) → 이름 순
      const spellings = [...bucket.spellings.entries()]
        .sort((a, b) => Number(isHanjaShort(a[0])) - Number(isHanjaShort(b[0])) || b[1] - a[1]
          || [...b[0]].length - [...a[0]].length || byName(a[0], b[0]))
        .map(([spelling]) => spelling);
      const dates = [...bucket.dates].sort();
      return {
        name: spellings[0], variants: spellings, days: bucket.dates.size, events: bucket.events.size,
        maxArticleCount: bucket.maxArticleCount, sections: SECTIONS.map(s => s.key).filter(key => bucket.sections.has(key)),
        firstDate: dates[0], lastDate: dates.at(-1)!,
      };
    })
    .filter(item => item.days >= MIN_DAYS)
    .sort((a, b) => b.days - a.days || b.events - a.events || b.maxArticleCount - a.maxArticleCount || byName(a.name, b.name))
    .slice(0, MAX_ITEMS);
}

/**
 * 응답 조립. 기간 밖 이슈는 여기서 뺀다(terms는 그 이슈에 딸린 것만 쓰이므로 따로 걸러내지 않아도 된다).
 * events · taggedEvents를 함께 내려 화면이 **빈 이유를 구별**할 수 있게 한다(AC-17-4):
 * events 0 = 그 기간에 저장된 이슈 없음 · taggedEvents 0 = 아직 검색어가 안 붙음(메우기 전) · items 0 = 여러 날 이어진 키워드 없음.
 */
export function buildPool(snapshot: PoolSnapshot, query: PoolQuery) {
  const inRange = snapshot.issues.filter(i => i.date >= query.from && i.date <= query.to);
  const ranked = new Set(rankedIssues(inRange).map(i => i.id));
  const tagged = new Set(snapshot.terms.filter(t => t.groupNo === SUBJECT_GROUP && ranked.has(t.issueId)).map(t => t.issueId));
  const items = poolItems(inRange, snapshot.terms);
  return {
    days: query.days, from: query.from, to: query.to, total: items.length, items,
    events: ranked.size, taggedEvents: tagged.size,
    firstDate: snapshot.firstDate, lastDate: snapshot.lastDate, updatedAt: snapshot.updatedAt,
  };
}
