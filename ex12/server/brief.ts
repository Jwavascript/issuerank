// 키워드 해설글 규칙(O15 B단계 · US-17 · AC-17-6~9): 저장한 보도 → 읽을 글 한 편.
// DB · 환경 변수 · 네트워크 · 시계를 읽지 않는 순수 규칙만 둔다. AI 호출은 ai.ts, 실행은 analyze.ts, 저장은 db/keywords.ts
import type { PoolItem } from './keyword-pool';
import type { SectionKey } from './ranking';
import { SECTIONS } from './ranking';
import type { StoredBrief } from './keyword-store';
import type { TimelineEvent, TimelineSnapshot } from './timeline';
import { dayShift, digest, keywordName, kstDate, matches, normalize, timelineEvents } from './timeline';

export const BRIEF_DAYS = [7, 30]; // 풀 단추와 같은 두 기간만(기간 자유 입력을 열지 않는다)
export const MIN_EVENTS = 3; // 근거 사건이 이보다 적으면 글을 만들지 않는다(재료 부족 — 억지로 쓰지 않는다)
export const MAX_EVENTS = 20; // AI 입력에 넣는 사건 수 상한(최근 것부터 남긴다). 입력 크기 · 비용을 묶어 둔다
export const MAX_STAGES = 5, MAX_ISSUES = 3, MAX_UNCONFIRMED = 3, MAX_BACKGROUND = 3, MAX_GLOSSARY = 3;
export const TARGET_MIN = 600, TARGET_MAX = 900; // 3분 읽기(사용자 결정 2026-12-07). 넘쳐도 자르지 않고 기록만 한다

/** 숫자가 섞인 배경 문장을 버리는 규칙. 아스키 숫자뿐 아니라 전각 · 다른 문자권 숫자도 막는다 */
const HAS_DIGIT = /\p{Nd}/u;

export type Cited = { text: string; eventIds: string[] };
export type BriefStage = Cited & { label: string };
export type Glossary = { term: string; plain: string };

/** AI가 돌려주는 모양(ai.ts의 zod 스키마와 같아야 한다). events = 입력에서 붙여 준 사건 번호(e1 …) */
export type BriefReply = {
  headline: { text: string; events: string[] };
  background: string[];
  glossary: Glossary[];
  stages: { label: string; text: string; events: string[] }[];
  issues: { text: string; events: string[] }[];
  unconfirmed: { text: string; events: string[] }[];
};

/** 검증을 통과해 저장 · 표시하는 글. 사건 번호는 실제 사건 id로 바꿔 둔다(화면이 근거로 이어갈 수 있게) */
export type BriefBody = {
  headline: Cited;
  background: string[];
  glossary: Glossary[];
  stages: BriefStage[];
  issues: Cited[];
  unconfirmed: Cited[];
};

/** 숫자 칸 — **코드가 계산한다**(AI 출력에서 숫자를 받지 않는다). 그래프는 만들지 않는다 */
export type BriefStats = { days: number; events: number; sources: number; sections: SectionKey[] };

export type BriefEvidence = { no: string; event: TimelineEvent };
export type BriefInput = {
  keyword: string; normalized: string; days: number; from: string; to: string;
  evidence: BriefEvidence[]; stats: BriefStats; inputHash: string;
};

/**
 * 근거 사건: 기간 안 주요 보도 중 **사건 제목에 키워드가 일치하는 것만**.
 * 설명문만 일치한 사건은 넣지 않는다 — 초안 1절의 혼입(`삼성전자` → `학교 비정규직 총파업`)을 AI 호출 없이 막는다.
 * 오래된 것 → 새것 순(흐름을 쓰는 입력)이고, 많으면 **최근 MAX_EVENTS건**만 남긴다.
 */
export function briefEvents(snapshot: TimelineSnapshot, keyword: string, from: string, to: string): TimelineEvent[] {
  const events = timelineEvents(snapshot, { terms: [keyword], from, to, order: 'desc', mode: 'major' });
  return events
    .filter(event => matches(event.title, keyword))
    .sort((a, b) => a.key.localeCompare(b.key))
    .slice(-MAX_EVENTS);
}

/** 같은 입력이면 같은 해시(= 다시 만들지 않는다). 사건이 같아도 그 안 기사가 늘면 달라진다(fingerprints) */
export function inputHash(events: TimelineEvent[]): string {
  return digest([...new Set(events.flatMap(e => e.fingerprints))].sort().join('\n'));
}

/** 행 id — 같은 키워드 · 기간 · 입력이면 한 행뿐(재실행에 중복이 쌓이지 않는다) */
export function briefId(normalized: string, days: number, hash: string): string {
  return digest(`${normalized}|${days}|${hash}`);
}

/** 해설 한 편의 입력. 재료가 부족하면 **null**(AI를 부르지 않는다) */
export function briefInput(
  snapshot: TimelineSnapshot, item: { name: string; sections: SectionKey[] }, days: number, from: string, to: string,
): BriefInput | null {
  const events = briefEvents(snapshot, item.name, from, to);
  if (events.length < MIN_EVENTS) return null;
  const sources = new Set(events.flatMap(e => e.sources.map(s => s.name).filter(Boolean)));
  return {
    keyword: item.name, normalized: normalize(item.name), days, from, to,
    evidence: events.map((event, i) => ({ no: `e${i + 1}`, event })),
    stats: {
      days: new Set(events.map(e => e.date)).size,
      events: events.length,
      sources: sources.size,
      sections: SECTIONS.map(s => s.key).filter(key => item.sections.includes(key)),
    },
    inputHash: inputHash(events),
  };
}

/** AI에 보내는 줄. 제목 · 저장된 요약 · 선정 이유 · 출처 수만(기사 본문 · 외부 지식 · 개인 자료 없음) */
export function briefLines(input: BriefInput): string[] {
  return input.evidence.map(({ no, event }) => {
    const summary = event.summary?.length ? event.summary.join(' ') : '요약 없음';
    const reasons = event.reasons.length ? event.reasons.join(' · ') : '관련 보도';
    return `${no} [${event.date}] ${event.title} | ${summary} | ${reasons} · 출처 ${event.sources.length}곳`;
  });
}

const clean = (value: unknown): string => (typeof value === 'string' ? value.trim() : '');

/** 사건 번호 → 실제 사건 id. 입력에 없는 번호는 버린다(대소문자 · 앞뒤 공백은 같은 번호로 본다) */
function citedIds(events: unknown, byNo: Map<string, string>): string[] {
  if (!Array.isArray(events)) return [];
  return [...new Set(events.map(one => byNo.get(clean(one).toLowerCase())).filter((id): id is string => !!id))];
}

function cited(raw: { text?: unknown; events?: unknown } | undefined, byNo: Map<string, string>): Cited | null {
  const text = clean(raw?.text);
  const eventIds = citedIds(raw?.events, byNo);
  return text && eventIds.length ? { text, eventIds } : null;
}

/**
 * 응답 검증. **항목 하나가 틀리면 그 항목만 버리고 나머지는 살린다**(전체를 버리지 않는다).
 * - 글 칸(현황 · 흐름 · 쟁점 · 확인되지 않은 것): 근거 사건 번호가 입력에 있어야 한다.
 * - 배경 · 용어 칸: 근거를 요구하지 않는 대신 **숫자가 들어간 문장을 버린다**(날짜 · 수치 · 통계를 끌어오지 못하게).
 * 현황이 없거나 흐름이 모두 버려지면 **null**(저장하지 않는다).
 */
export function validateBrief(reply: BriefReply | null, input: BriefInput): BriefBody | null {
  if (!reply) return null;
  const byNo = new Map(input.evidence.map(({ no, event }) => [no.toLowerCase(), event.id]));
  const headline = cited(reply.headline, byNo);
  const stages = (Array.isArray(reply.stages) ? reply.stages : [])
    .map(raw => {
      const item = cited(raw, byNo);
      const label = clean(raw?.label);
      return item && label ? { label, ...item } : null;
    })
    .filter((stage): stage is BriefStage => !!stage)
    .slice(0, MAX_STAGES);
  if (!headline || !stages.length) return null;
  const list = (raw: unknown, max: number): Cited[] =>
    (Array.isArray(raw) ? raw : []).map(one => cited(one, byNo)).filter((one): one is Cited => !!one).slice(0, max);
  return {
    headline,
    background: (Array.isArray(reply.background) ? reply.background : [])
      .map(clean).filter(line => line && !HAS_DIGIT.test(line)).slice(0, MAX_BACKGROUND),
    glossary: (Array.isArray(reply.glossary) ? reply.glossary : [])
      .map(one => ({ term: clean(one?.term), plain: clean(one?.plain) }))
      .filter(one => one.term && one.plain && !HAS_DIGIT.test(one.plain)).slice(0, MAX_GLOSSARY),
    stages,
    issues: list(reply.issues, MAX_ISSUES),
    unconfirmed: list(reply.unconfirmed, MAX_UNCONFIRMED),
  };
}

/** 글자 수(분량 기록용 — 넘쳐도 버리지 않는다). 공백을 포함한 사람이 읽는 글만 센다 */
export function briefLength(body: BriefBody): number {
  const parts = [
    body.headline.text,
    ...body.background,
    ...body.glossary.map(g => `${g.term} ${g.plain}`),
    ...body.stages.map(s => `${s.label} ${s.text}`),
    ...body.issues.map(i => i.text),
    ...body.unconfirmed.map(u => u.text),
  ];
  return parts.join('').length;
}

/** 글에 실제로 쓰인 근거 사건 id(화면이 근거 보도로 이어갈 때 쓴다) */
export function briefEventIds(body: BriefBody): string[] {
  return [...new Set([body.headline, ...body.stages, ...body.issues, ...body.unconfirmed].flatMap(one => one.eventIds))];
}

export type BriefTarget = { name: string; normalized: string; sections: SectionKey[]; days: number };

/**
 * 만들 차례. 기간은 **긴 것부터**(30일 흐름이 먼저 쓸모 있다), 같은 기간 안에서는 풀 순서(랭킹에 오른 날수 ↓) 그대로.
 * 정규화 키가 같은 키워드는 기간마다 한 번만 넣는다.
 */
export function briefTargets(pools: { days: number; items: PoolItem[] }[]): BriefTarget[] {
  const out: BriefTarget[] = [];
  const seen = new Set<string>();
  for (const pool of [...pools].sort((a, b) => b.days - a.days)) {
    if (!BRIEF_DAYS.includes(pool.days)) continue;
    for (const item of pool.items) {
      const key = `${normalize(item.name)}|${pool.days}`;
      if (!normalize(item.name) || seen.has(key)) continue;
      seen.add(key);
      out.push({ name: item.name, normalized: normalize(item.name), sections: item.sections, days: pool.days });
    }
  }
  return out;
}

export type BriefQuery = { keyword: string; normalized: string; days: number; from: string; to: string };

/** `?keyword=…&days=7|30`(기본 30). 기간은 KST 오늘까지 days일 — 풀 · 타임라인과 같은 셈법. 그 밖의 값은 null = 400 */
export function parseBrief(params: URLSearchParams, now = Date.now()): BriefQuery | null {
  const name = keywordName.safeParse(params.get('keyword') ?? '');
  const raw = params.get('days');
  const days = raw === null ? 30 : Number(raw);
  if (!name.success || !BRIEF_DAYS.includes(days)) return null;
  const to = kstDate(now);
  return { keyword: name.data, normalized: normalize(name.data), days, from: dayShift(to, -(days - 1)), to };
}

/** 화면에 내려주는 모양. 정규화 키 · 입력 해시 · 토큰 수는 내부용이라 내려주지 않는다 */
export function publicBrief(row: StoredBrief) {
  return {
    createdAt: row.createdAt, model: row.model, days: row.days, from: row.from, to: row.to,
    chars: row.chars, stats: row.stats, eventIds: row.eventIds,
    headline: row.body.headline, background: row.body.background, glossary: row.body.glossary,
    stages: row.body.stages, issues: row.body.issues, unconfirmed: row.body.unconfirmed,
  };
}
