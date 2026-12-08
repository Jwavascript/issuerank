// 해설 만들기 한 번(O15 B단계). DB 읽기 · 쓰기와 AI 호출을 묶는 자리이고, 판단 규칙은 모두 brief.ts에 있다.
// 환경 변수 · 네트워크 · 시계를 직접 읽지 않는다(now는 인수). 명령은 analyze.ts
import type { WriteBrief } from './ai';
import {
  BRIEF_DAYS, briefEventIds, briefId, briefInput, briefLength, briefLines, briefTargets, validateBrief,
} from './brief';
import { buildPool } from './keyword-pool';
import type { KeywordStore } from './keyword-store';
import { dayShift, kstDate } from './timeline';

export type BriefRunStore = Pick<KeywordStore, 'pool' | 'snapshot' | 'hasBrief' | 'saveBrief'>;
export type BriefState = 'ok' | 'skipped' | 'insufficient' | 'failed';
export type BriefRunRow = { keyword: string; days: number; state: BriefState; chars: number; events: number };
export type BriefRunResult = {
  targets: number; requests: number; saved: number; skipped: number; insufficient: number; failed: number;
  usage: { input: number; output: number }; rows: BriefRunRow[]; code: 0 | 1 | 2;
};

const WINDOW = Math.max(...BRIEF_DAYS); // 가장 긴 기간 한 번만 읽어 7일 · 30일에 함께 쓴다(무거운 조회를 키워드마다 하지 않게)

/**
 * 풀 상위 키워드부터 차례로 해설을 만든다.
 * - `count`가 그 실행의 **AI 호출 상한**이다. 0이면 조회조차 하지 않는다(자동 실행 기본값).
 * - 같은 입력으로 이미 만든 글이 있으면 호출하지 않는다(`hasBrief`).
 * - 근거가 부족하면 호출하지 않고 저장하지 않는다(`briefInput`이 null).
 * - 한 키워드의 실패가 다음 키워드를 막지 않는다. 종료 코드는 실패가 있으면 1.
 */
export async function runBriefs(options: {
  store: BriefRunStore; writeBrief: WriteBrief | null; model: string; count: number; now?: number;
}): Promise<BriefRunResult> {
  const { store, writeBrief, model, count } = options;
  const empty: BriefRunResult = { targets: 0, requests: 0, saved: 0, skipped: 0, insufficient: 0, failed: 0, usage: { input: 0, output: 0 }, rows: [], code: 0 };
  if (count <= 0 || !writeBrief) return empty;

  const today = kstDate(options.now ?? Date.now());
  const pools = [];
  for (const days of BRIEF_DAYS) {
    const from = dayShift(today, -(days - 1));
    pools.push({ days, items: buildPool(await store.pool(from, today), { days, from, to: today }).items });
  }
  const targets = briefTargets(pools);
  const snapshot = await store.snapshot(dayShift(today, -(WINDOW - 1)), today);

  const result: BriefRunResult = { ...empty, targets: targets.length, rows: [] };
  for (const target of targets) {
    if (result.requests >= count) break;
    const from = dayShift(today, -(target.days - 1));
    const input = briefInput(snapshot, target, target.days, from, today);
    if (!input) {
      result.insufficient++;
      result.rows.push({ keyword: target.name, days: target.days, state: 'insufficient', chars: 0, events: 0 });
      continue;
    }
    const id = briefId(input.normalized, input.days, input.inputHash);
    if (await store.hasBrief(id)) {
      result.skipped++;
      result.rows.push({ keyword: target.name, days: target.days, state: 'skipped', chars: 0, events: input.evidence.length });
      continue;
    }
    let state: BriefState = 'failed';
    let chars = 0;
    try {
      // 던지는 호출도 이미 일어난 호출이므로 **먼저** 센다. 나중에 세면 실패가 이어질 때 상한이 무너진다
      result.requests++;
      const reply = await writeBrief(input.keyword, briefLines(input));
      result.usage.input += reply.usage.input;
      result.usage.output += reply.usage.output;
      const body = validateBrief(reply.output, input);
      if (body) {
        chars = briefLength(body);
        await store.saveBrief({
          id, keyword: input.keyword, normalized: input.normalized, days: input.days, from: input.from, to: input.to,
          inputHash: input.inputHash, model, body, eventIds: briefEventIds(body), sections: input.stats.sections,
          stats: input.stats, chars, inputTokens: reply.usage.input, outputTokens: reply.usage.output,
        });
        state = 'ok';
      }
    } catch {
      // 오류 객체는 남기지 않는다(비밀값 · 본문 유출 금지). 이 키워드만 실패로 두고 다음으로 간다
      state = 'failed';
    }
    if (state === 'ok') result.saved++; else result.failed++;
    result.rows.push({ keyword: target.name, days: target.days, state, chars, events: input.evidence.length });
  }
  result.code = result.failed ? 1 : 0;
  return result;
}
