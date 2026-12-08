// 0010(O15 B단계 · 검증표 줄5): 기존 표를 하나도 바꾸지 않고 keyword_analyses만 더한다 + 적용 가드 · 워크플로 출력 검사.
// 0009의 같은 검사(terms-migration.test.ts)에 있던 "현재 스키마와 최신 snapshot이 같다"는 여기로 옮겼다 — 최신이 0010이 됐기 때문이다.
import { readFileSync } from 'node:fs';
import { generateDrizzleJson, generateMigration } from 'drizzle-kit/api';
import { describe, expect, it } from 'vitest';
import * as schema from '../server/db/schema';
import { ANALYSES_TABLE, analysesMigrationState, readAnalysesMigration } from '../server/analyses-migration';
const read = (file: string) => readFileSync(file, 'utf8').replace(/\r\n/g, '\n');

describe('키워드 해설 표 추가 마이그레이션(0010)', () => {
  it('기존 표는 그대로 두고 keyword_analyses 하나만 추가한다(RLS · 지우는 명령 없음 · FK 0)', async () => {
    const before = JSON.parse(read('drizzle/meta/0009_snapshot.json'));
    const after = JSON.parse(read('drizzle/meta/0010_snapshot.json'));
    for (const [table, definition] of Object.entries(before.tables)) expect(after.tables[table]).toEqual(definition);
    expect(Object.keys(after.tables).length - Object.keys(before.tables).length).toBe(1);
    const commands = await generateMigration(before, after);
    // 파일은 drizzle-kit 명령이 쓴 것이라 구분선 앞뒤 빈 줄이 api 출력과 다를 수 있다 → 명령 단위로 맞춘다
    const inFile = read('drizzle/0010_keyword_analyses.sql').split('--> statement-breakpoint').map(s => s.trim()).filter(Boolean);
    expect(inFile).toEqual(commands.map(s => s.trim()));
    expect(commands.some(sql => /DROP|DELETE|TRUNCATE|ALTER COLUMN/.test(sql))).toBe(false);
    expect(after.tables['public.keyword_analyses'].isRLSEnabled).toBe(true);
    expect(Object.keys(after.tables['public.keyword_analyses'].foreignKeys)).toEqual([]);
  });

  it('SQL은 불변 표 하나 · 조회 인덱스 · 기간 CHECK만 담는다', () => {
    const sql = read('drizzle/0010_keyword_analyses.sql');
    expect(sql).toContain('"id" text PRIMARY KEY NOT NULL');
    expect(sql).toContain('CHECK ("keyword_analyses"."days" IN (7, 30))');
    expect(sql).toContain('CREATE INDEX "keyword_analyses_lookup" ON "keyword_analyses" USING btree ("normalized","days","created_at" DESC NULLS LAST)');
    expect(sql).toContain('ENABLE ROW LEVEL SECURITY');
    expect(sql).not.toContain('REFERENCES'); // 이슈 · 사용자를 참조하지 않는다
  });

  it('현재 Drizzle 스키마와0010 snapshot 사이에 빠진 변경이 없다', async () => {
    const after = JSON.parse(read('drizzle/meta/0010_snapshot.json'));
    expect(await generateMigration(after, generateDrizzleJson(schema, after.id))).toEqual([]);
  });
});

describe('운영0010 전용 적용 가드', () => {
  const migration = readAnalysesMigration();
  const baseline = migration.entries.slice(0, -1).map(e => ({ created_at: String(e.when), hash: 'legacy' }));

  it('0009까지의 이력 · 새 표 없음만 pending으로 허용한다', () => {
    expect(migration.commands).toHaveLength(3);
    expect(migration.entry.tag).toBe('0010_keyword_analyses');
    expect(analysesMigrationState(migration, baseline, ['articles', 'issues', 'issue_terms'])).toBe('pending');
  });

  it('이력 누락 · 표만 먼저 생김 · 모르는 추가 이력은 거절한다', () => {
    for (const [history, tables] of [
      [baseline.slice(1), []],
      [baseline, [ANALYSES_TABLE]],
      [[...baseline, { created_at: '1', hash: 'unknown' }], []],
    ] as const) {
      expect(() => analysesMigrationState(migration, [...history], [...tables])).toThrow('MIGRATION_BASELINE_MISMATCH');
    }
  });

  it('같은0010 재실행은 이력 · SQL 해시 · 표가 모두 맞을 때만 건너뛴다', () => {
    const history = [...baseline, { created_at: String(migration.entry.when), hash: migration.hash }];
    expect(analysesMigrationState(migration, history, [ANALYSES_TABLE])).toBe('applied');
    expect(analysesMigrationState(migration, [...baseline, { created_at: String(migration.entry.when), hash: migration.lfHash }], [ANALYSES_TABLE])).toBe('applied');
    expect(() => analysesMigrationState(migration, [...baseline, { created_at: String(migration.entry.when), hash: 'wrong' }], [ANALYSES_TABLE])).toThrow('MIGRATION_BASELINE_MISMATCH');
  });

  it('앞선 가드(0008 · 0009)는 0010이 뒤에 생겨도 자기 범위만 본다', async () => {
    const { readKeywordMigration } = await import('../server/keyword-migration');
    const { readTermsMigration } = await import('../server/terms-migration');
    expect(readKeywordMigration().entries).toHaveLength(9);
    expect(readTermsMigration().entries).toHaveLength(10);
    expect(migration.entries).toHaveLength(11);
  });
});

describe('migrate-analyses 워크플로(보안)', () => {
  const workflow = read('../.github/workflows/migrate-analyses.yml');

  it('수동 실행 · daily와 같은 concurrency · 읽기 권한뿐이다', () => {
    expect(workflow).toContain('workflow_dispatch');
    expect(workflow).not.toContain('schedule');
    expect(workflow).toContain('group: daily');
    expect(workflow).toContain('contents: read');
  });

  it('고정 꼴 밖의 줄이나 DB Secret이 섞이면 출력을 막는다', () => {
    expect(workflow).toContain('/^ANALYSES_MIGRATION_[A-Z0-9_]+(?:=(?:true|false|[0-9]+))?$/');
    expect(workflow).toContain('text.includes(secret)');
    expect(workflow).toContain('ANALYSES_MIGRATION_OUTPUT_BLOCKED');
    expect(workflow).not.toContain('terms');
  });

  it('실행기는 Actions · DATABASE_URL이 있을 때만 돌고 인수는 check · apply뿐이다', () => {
    const tool = read('tools/migrate-analyses.ts');
    expect(tool).toContain("['--check', '--apply'].includes(args[0])");
    expect(tool).toContain("process.env.GITHUB_ACTIONS !== 'true'");
    expect(tool).toContain('MIGRATION_PRESERVATION_FAILED');
    expect(tool).toContain('MIGRATION_NEW_TABLE_NOT_EMPTY');
    expect(tool).not.toMatch(/console\.log\((?!'ANALYSES_MIGRATION_)/);
  });
});
