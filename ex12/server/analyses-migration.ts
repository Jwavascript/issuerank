// 0010(keyword_analyses) 전용 적용 가드(O15 B단계 · 검증표 줄10). 0009 가드(terms-migration.ts)와 같은 방식이며
// 보는 대상만 다르다: 기준선 = 0000~0009 이력 + keyword_analyses 없음, 적용 대상 = 0010 하나.
// 0010은 표 하나 + RLS + 인덱스 하나이고 다른 표를 참조하지 않는다(FK 0 — 이슈가 지워져도 글은 남는다).
import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import type { MigrationEntry, MigrationHistory } from './keyword-migration';

export const ANALYSES_TABLE = 'keyword_analyses';
export const ANALYSES_INDEX = 'keyword_analyses_lookup';
export const ANALYSES_COLUMNS = [
  'body', 'chars', 'created_at', 'days', 'event_ids', 'from_date', 'id', 'input_hash', 'input_tokens',
  'keyword', 'model', 'normalized', 'output_tokens', 'sections', 'stat_days', 'stat_events', 'stat_sources', 'to_date',
];
const TAG = '0010_keyword_analyses';

export function readAnalysesMigration(folder = 'drizzle') {
  const all = (JSON.parse(readFileSync(join(folder, 'meta/_journal.json'), 'utf8')) as { entries: MigrationEntry[] }).entries;
  const at = all.findIndex(e => e.tag === TAG);
  const entries = all.slice(0, at + 1);
  const entry = entries.at(-1);
  if (at !== 10 || entries.length !== 11 || entry?.idx !== 10) throw new Error('MIGRATION_MANIFEST_INVALID');
  const content = readFileSync(join(folder, TAG + '.sql'), 'utf8');
  const commands = content.split('--> statement-breakpoint').map(s => s.trim()).filter(Boolean);
  // 표 만들기 · RLS 켜기 · 인덱스 만들기 셋뿐이고 모두 이 표만 건드린다(다른 표를 바꾸는 명령이 섞이면 거절)
  if (commands.length !== 3 || commands.some(s => !/^(?:CREATE TABLE "keyword_analyses"|ALTER TABLE "keyword_analyses"|CREATE INDEX "keyword_analyses_lookup" ON "keyword_analyses")\s/.test(s))) {
    throw new Error('MIGRATION_SQL_INVALID');
  }
  const hash = (s: string) => createHash('sha256').update(s).digest('hex');
  return { entries, entry, commands, hash: hash(content), lfHash: hash(content.replace(/\r\n/g, '\n')) };
}

/** 이력 · 표 상태 → pending(0009까지 있고 새 표 없음) · applied(0010까지 있고 새 표 있음). 그 밖은 거절(실패 쪽으로 닫힘) */
export function analysesMigrationState(migration: ReturnType<typeof readAnalysesMigration>, history: MigrationHistory[], tables: string[]): 'pending' | 'applied' {
  const numbers = history.map(r => Number(r.created_at)).sort((a, b) => a - b);
  const expected = migration.entries.map(e => e.when).sort((a, b) => a - b);
  const exists = tables.includes(ANALYSES_TABLE);
  const same = (a: number[], b: number[]) => a.length === b.length && a.every((n, i) => n === b[i]);
  if (same(numbers, expected.slice(0, -1)) && !exists) return 'pending';
  const target = history.find(r => Number(r.created_at) === migration.entry.when);
  if (same(numbers, expected) && exists && target && [migration.hash, migration.lfHash].includes(target.hash)) return 'applied';
  throw new Error('MIGRATION_BASELINE_MISMATCH');
}
