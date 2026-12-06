// Actions 전용0009 실행(O15 A단계). DB Secret은 env로만 받고 stdout/stderr에는 고정 코드·숫자·boolean만 쓴다.
// tools/migrate-keywords.ts와 같은 절차: 기존 표를 짧게 잠그고 내용 해시를 전후 대조한 뒤에만 Drizzle 이력을 남긴다.
import postgres from 'postgres';
import type { MigrationHistory } from '../server/keyword-migration';
import { readTermsMigration, termsMigrationState, TERMS_TABLE } from '../server/terms-migration';

const quote = (name: string) => '"' + name.replaceAll('"', '""') + '"';
type Sql = ReturnType<typeof postgres>;
type Transaction = postgres.TransactionSql;
const output = (code: string, value?: number | boolean) => console.log('TERMS_MIGRATION_' + code + (value === undefined ? '' : '=' + value));

async function schemaReady(tx: Transaction) {
  const [relation] = await tx<{ relname: string; relrowsecurity: boolean }[]>`select c.relname, c.relrowsecurity from pg_class c join pg_namespace n on n.oid=c.relnamespace where n.nspname='public' and c.relname=${TERMS_TABLE} and c.relkind='r'`;
  const columns = await tx<{ column_name: string }[]>`select column_name from information_schema.columns where table_schema='public' and table_name=${TERMS_TABLE}`;
  const fks = await tx<{ target: string; action: string; convalidated: boolean }[]>`select target.relname as target, k.confdeltype as action, k.convalidated from pg_constraint k join pg_class c on c.oid=k.conrelid join pg_namespace n on n.oid=c.relnamespace join pg_class target on target.oid=k.confrelid where n.nspname='public' and c.relname=${TERMS_TABLE} and k.contype='f'`;
  const checks = await tx<{ conname: string }[]>`select k.conname from pg_constraint k join pg_class c on c.oid=k.conrelid join pg_namespace n on n.oid=c.relnamespace where n.nspname='public' and c.relname=${TERMS_TABLE} and k.contype='c'`;
  const keys = await tx<{ conname: string }[]>`select k.conname from pg_constraint k join pg_class c on c.oid=k.conrelid join pg_namespace n on n.oid=c.relnamespace where n.nspname='public' and c.relname=${TERMS_TABLE} and k.contype='p'`;
  return !!relation?.relrowsecurity
    && columns.map(c => c.column_name).sort().join() === ['group_no', 'issue_id', 'pos', 'term'].join()
    && fks.length === 1 && fks[0].convalidated && fks[0].target === 'issues' && fks[0].action === 'c'
    && checks.map(c => c.conname).sort().join() === ['issue_terms_group_range', 'issue_terms_pos_range'].join()
    && keys.length === 1 && keys[0].conname === 'issue_terms_pk';
}

async function snapshot(tx: Transaction, tables: string[]) {
  const result = new Map<string, string>();
  for (const table of tables) {
    const [row] = await tx.unsafe<{ count: string; digest: string }[]>(`select count(*)::text as count, md5(coalesce(string_agg(md5(row_to_json(t)::text),'' order by md5(row_to_json(t)::text)),'')) as digest from public.${quote(table)} t`);
    result.set(table, row.count + ':' + row.digest);
  }
  return result;
}

async function main() {
  const args = process.argv.slice(2);
  if (args.length !== 1 || !['--check', '--apply'].includes(args[0])) { output('ARGUMENT_INVALID'); return 2; }
  if (!process.env.DATABASE_URL || process.env.GITHUB_ACTIONS !== 'true') { output('ACTIONS_CONFIG_REQUIRED'); return 2; }
  let client: Sql | undefined;
  try {
    const migration = readTermsMigration();
    client = postgres(process.env.DATABASE_URL, { prepare: false, max: 1, connect_timeout: 15, idle_timeout: 5, onnotice: () => {} });
    const result = await client.begin(async tx => {
      await tx`select pg_advisory_xact_lock(1794700800)`; // daily · 0008 실행기와 같은 잠금 번호로 겹치지 않게
      await tx`set local lock_timeout = '15s'`;
      await tx`set local statement_timeout = '60s'`;
      const history = await tx<MigrationHistory[]>`select hash,created_at from drizzle.__drizzle_migrations order by created_at`;
      const relations = await tx<{ tablename: string }[]>`select tablename from pg_tables where schemaname='public' order by tablename`;
      const tables = relations.map(t => t.tablename);
      output('HISTORY_COUNT', history.length);
      const state = termsMigrationState(migration, history, tables);
      output('READY', true);
      if (state === 'applied') {
        if (!await schemaReady(tx)) throw new Error('MIGRATION_SCHEMA_MISMATCH');
        return 'ALREADY_APPLIED';
      }
      if (args[0] === '--check') return 'CHECK_OK';
      const existing = tables.filter(t => t !== TERMS_TABLE);
      if (existing.length) await tx.unsafe('lock table ' + existing.map(t => 'public.' + quote(t)).join(', ') + ' in share mode');
      const before = await snapshot(tx, existing);
      for (const command of migration.commands) await tx.unsafe(command);
      if (!await schemaReady(tx)) throw new Error('MIGRATION_SCHEMA_MISMATCH');
      const [row] = await tx.unsafe<{ count: string }[]>(`select count(*)::text as count from public.${quote(TERMS_TABLE)}`);
      if (row.count !== '0') throw new Error('MIGRATION_NEW_TABLE_NOT_EMPTY');
      const after = await snapshot(tx, existing);
      if ([...before].some(([table, value]) => after.get(table) !== value)) throw new Error('MIGRATION_PRESERVATION_FAILED');
      await tx`insert into drizzle.__drizzle_migrations (hash,created_at) values (${migration.hash},${migration.entry.when})`;
      output('OLD_TABLES_PRESERVED', true);
      output('NEW_TABLES', 1);
      return 'APPLIED';
    });
    output(result);
    return 0;
  } catch (error) {
    const code = error instanceof Error && /^MIGRATION_[A-Z_]+$/.test(error.message) ? error.message.slice('MIGRATION_'.length) : 'FAILED';
    output(code); return 2;
  } finally {
    await client?.end({ timeout: 5 }).catch(() => {});
  }
}
main().then(code => { process.exitCode = code; }).catch(() => { output('FAILED'); process.exitCode = 2; });
