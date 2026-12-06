import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

export type MigrationEntry = { idx: number; when: number; tag: string };
export type MigrationHistory = { hash: string; created_at: string | number };
export function readKeywordMigration(folder = 'drizzle') {
  // 0008까지만 본다(O15에서 0009가 뒤에 생겼다). 이 가드의 기준선은 0000~0007이고 적용 대상은 0008 하나뿐이므로
  // 뒤에 더 생긴 마이그레이션은 여기서 다루지 않는다. 0009가 이미 적용된 DB라면 migrationState가 이력 불일치로 거절한다(실패 쪽으로 닫힘)
  const all = (JSON.parse(readFileSync(join(folder, 'meta/_journal.json'), 'utf8')) as { entries: MigrationEntry[] }).entries;
  const at = all.findIndex(e => e.tag === '0008_keyword_timeline');
  const journal = { entries: all.slice(0, at + 1) };
  const entry = journal.entries.at(-1);
  if (at !== 8 || journal.entries.length !== 9 || entry?.idx !== 8) throw new Error('MIGRATION_MANIFEST_INVALID');
  const content = readFileSync(join(folder, entry.tag + '.sql'), 'utf8');
  const commands = content.split('--> statement-breakpoint').map(s => s.trim()).filter(Boolean);
  if (commands.length !== 8 || commands.some(s => !/^(?:CREATE|ALTER) TABLE "(?:saved_keywords|keyword_devices)"\s/.test(s))) throw new Error('MIGRATION_SQL_INVALID');
  const hash = (s: string) => createHash('sha256').update(s).digest('hex');
  return { entries: journal.entries, entry, commands, hash: hash(content), lfHash: hash(content.replace(/\r\n/g, '\n')) };
}

export function migrationState(migration: ReturnType<typeof readKeywordMigration>, history: MigrationHistory[], tables: string[]): 'pending' | 'applied' {
  const numbers = history.map(r => Number(r.created_at)).sort((a, b) => a - b);
  const expected = migration.entries.map(e => e.when).sort((a, b) => a - b);
  const existing = tables.filter(t => ['saved_keywords', 'keyword_devices'].includes(t)).length;
  const same = (a: number[], b: number[]) => a.length === b.length && a.every((n, i) => n === b[i]);
  if (same(numbers, expected.slice(0, -1)) && existing === 0) return 'pending';
  const target = history.find(r => Number(r.created_at) === migration.entry.when);
  if (same(numbers, expected) && existing === 2 && target && [migration.hash, migration.lfHash].includes(target.hash)) return 'applied';
  throw new Error('MIGRATION_BASELINE_MISMATCH');
}
