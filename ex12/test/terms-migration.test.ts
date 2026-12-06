import { readFileSync } from 'node:fs';
import { generateDrizzleJson, generateMigration } from 'drizzle-kit/api';
import { describe, expect, it } from 'vitest';
import * as schema from '../server/db/schema';
const read = (file: string) => readFileSync(file, 'utf8').replace(/\r\n/g, '\n');

// 0009(O15 A단계 · 검증표 줄2): 기존 표를 하나도 바꾸지 않고 issue_terms만 더한다.
// 0008의 같은 검사(keyword-migration.test.ts)에 있던 "현재 스키마와 최신 snapshot이 같다"는 여기로 옮겼다 — 최신이 0009가 됐기 때문이다.
describe('사건 검색어 추가 마이그레이션(0009)', () => {
  it('기존 표는 그대로 두고 issue_terms 하나만 추가한다(RLS · cascade FK · 지우는 명령 없음)', async () => {
    const before = JSON.parse(read('drizzle/meta/0008_snapshot.json'));
    const after = JSON.parse(read('drizzle/meta/0009_snapshot.json'));
    for (const [table, definition] of Object.entries(before.tables)) expect(after.tables[table]).toEqual(definition);
    expect(Object.keys(after.tables).length - Object.keys(before.tables).length).toBe(1);
    const commands = await generateMigration(before, after);
    expect(commands.join('\n--> statement-breakpoint\n').trim()).toBe(read('drizzle/0009_issue_terms.sql').trim());
    expect(commands.some(sql => /DROP|DELETE|TRUNCATE|ALTER COLUMN/.test(sql.replace(/ON DELETE (?:cascade|set null)/g, '')))).toBe(false);
    expect(after.tables['public.issue_terms'].isRLSEnabled).toBe(true);
    const sql = read('drizzle/0009_issue_terms.sql');
    expect(sql).toContain('REFERENCES "public"."issues"("id") ON DELETE cascade');
    expect(sql).toContain('PRIMARY KEY("issue_id","group_no","pos")');
    expect(sql).toContain('CHECK ("issue_terms"."group_no" BETWEEN 0 AND 1)');
    expect(sql).toContain('CHECK ("issue_terms"."pos" BETWEEN 0 AND 2)');
  });

  it('현재 Drizzle 스키마와0009 snapshot 사이에 빠진 변경이 없다', async () => {
    const after = JSON.parse(read('drizzle/meta/0009_snapshot.json'));
    expect(await generateMigration(after, generateDrizzleJson(schema, after.id))).toEqual([]);
  });

  it('0008 전용 가드는 0009가 뒤에 생겨도 0008까지만 보고 그대로 동작한다', async () => {
    const { readKeywordMigration } = await import('../server/keyword-migration');
    const migration = readKeywordMigration();
    expect(migration.entry.tag).toBe('0008_keyword_timeline');
    expect(migration.entries).toHaveLength(9);
    expect(migration.commands).toHaveLength(8);
  });
});
