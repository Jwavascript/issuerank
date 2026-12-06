// 0009(issue_terms) 전용 적용 가드(O15 A단계 · 검증표 줄10). 0008 가드(keyword-migration.ts)와 같은 방식이며
// 보는 대상만 다르다: 기준선 = 0000~0008 이력 + issue_terms 없음, 적용 대상 = 0009 하나.
import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import type { MigrationEntry, MigrationHistory } from './keyword-migration';

export const TERMS_TABLE = 'issue_terms';
const TAG = '0009_issue_terms';

export function readTermsMigration(folder = 'drizzle') {
  const all = (JSON.parse(readFileSync(join(folder, 'meta/_journal.json'), 'utf8')) as { entries: MigrationEntry[] }).entries;
  const at = all.findIndex(e => e.tag === TAG);
  const entries = all.slice(0, at + 1);
  const entry = entries.at(-1);
  if (at !== 9 || entries.length !== 10 || entry?.idx !== 9) throw new Error('MIGRATION_MANIFEST_INVALID');
  const content = readFileSync(join(folder, TAG + '.sql'), 'utf8');
  const commands = content.split('--> statement-breakpoint').map(s => s.trim()).filter(Boolean);
  if (commands.length !== 3 || commands.some(s => !/^(?:CREATE|ALTER) TABLE "issue_terms"\s/.test(s))) throw new Error('MIGRATION_SQL_INVALID');
  const hash = (s: string) => createHash('sha256').update(s).digest('hex');
  return { entries, entry, commands, hash: hash(content), lfHash: hash(content.replace(/\r\n/g, '\n')) };
}

/** 이력 · 표 상태 → pending(0008까지 있고 새 표 없음) · applied(0009까지 있고 새 표 있음). 그 밖은 거절(실패 쪽으로 닫힘) */
export function termsMigrationState(migration: ReturnType<typeof readTermsMigration>, history: MigrationHistory[], tables: string[]): 'pending' | 'applied' {
  const numbers = history.map(r => Number(r.created_at)).sort((a, b) => a - b);
  const expected = migration.entries.map(e => e.when).sort((a, b) => a - b);
  const exists = tables.includes(TERMS_TABLE);
  const same = (a: number[], b: number[]) => a.length === b.length && a.every((n, i) => n === b[i]);
  if (same(numbers, expected.slice(0, -1)) && !exists) return 'pending';
  const target = history.find(r => Number(r.created_at) === migration.entry.when);
  if (same(numbers, expected) && exists && target && [migration.hash, migration.lfHash].includes(target.hash)) return 'applied';
  throw new Error('MIGRATION_BASELINE_MISMATCH');
}
