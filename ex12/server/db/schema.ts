// 테이블 6개(Drizzle). summary · articles.description · articles.issue_id · collect_runs.message · push_subscriptions.last_sent_on 말고 모두 NOT NULL. RLS는 켜기만 함(정책 없음):
// 서버는 테이블 주인으로 접속해 영향 없고, Supabase Data API(anon 키)로는 못 읽음
import { boolean, check, date, foreignKey, index, integer, jsonb, pgTable, primaryKey, text, timestamp, unique } from 'drizzle-orm/pg-core';
import { sql } from 'drizzle-orm';
import { session, user } from './auth-schema';
import type { SectionKey } from '../ranking';

// 날짜 · 섹션마다 랭킹 후보 행. id {date}-{section}-{번호}, rank는 저장하지 않음
export const issues = pgTable('issues', {
  id: text('id').primaryKey(),
  date: date('date', { mode: 'string' }).notNull(), // YYYY-MM-DD 문자열 그대로
  section: text('section').$type<SectionKey>().notNull(),
  title: text('title').notNull(),
  url: text('url').notNull(),
  articleCount: integer('article_count').notNull(),
  importance: integer('importance').notNull().default(0), // AI 1~5, 기존·규칙·빠진 기사 0(D16)
  latestPublishedAt: timestamp('latest_published_at', { withTimezone: true }).notNull(),
  summary: text('summary').array(),
}).enableRLS();

// 신규 id f<UUID>, 목록은 created_at ↑·id ↑. 기존 id는 보존한다.
export const folders = pgTable('folders', {
  id: text('id').primaryKey(),
  name: text('name').notNull(),
  userId: text('user_id').notNull().references(() => user.id),
  createdAt: timestamp('created_at', { withTimezone: true }).notNull().defaultNow(),
}, t => [unique('folders_user_id_id_unique').on(t.userId, t.id)]).enableRLS();

// 사용자별 이슈당 하나(user_id,issue_id unique) = 폴더 하나(AC-10-4), 목록은 created_at ↓
export const bookmarks = pgTable('bookmarks', {
  id: integer('id').primaryKey().generatedAlwaysAsIdentity(),
  userId: text('user_id').notNull().references(() => user.id),
  issueId: text('issue_id').notNull().references(() => issues.id),
  folderId: text('folder_id').notNull().references(() => folders.id),
  createdAt: timestamp('created_at', { withTimezone: true }).notNull().defaultNow(),
}, t => [
  unique('bookmarks_user_id_issue_id_unique').on(t.userId, t.issueId),
  foreignKey({ name: 'bookmarks_owner_folder_fk', columns: [t.userId, t.folderId], foreignColumns: [folders.userId, folders.id] }),
]).enableRLS();

// 수집한 기사 1건 = 1행(ex06). date = 수집 시작 때 KST 오늘, section = 요청한 섹션. 본문은 저장하지 않음. issue_id는 묶기(ex07)가 채움
export const articles = pgTable('articles', {
  id: integer('id').primaryKey().generatedAlwaysAsIdentity(),
  date: date('date', { mode: 'string' }).notNull(),
  section: text('section').$type<SectionKey>().notNull(),
  title: text('title').notNull(),
  description: text('description'), // 없거나 빈 문자열이면 null, 앞 300자(코드 포인트)까지
  link: text('link').notNull(),
  sourceId: text('source_id').notNull(),
  publishedAt: timestamp('published_at', { withTimezone: true }).notNull(), // pubDate를 UTC로 읽음
  issueId: text('issue_id').references(() => issues.id, { onDelete: 'set null' }), // 묶인 이슈(ex07), 이슈를 지우면 null
}, t => [unique().on(t.date, t.link)]).enableRLS();

// 수집 실행마다 섹션 6행을 더함(지우지 않는 기록). failed면 article_count 0, 한 실행의 finished_at은 같음
export const collectRuns = pgTable('collect_runs', {
  id: integer('id').primaryKey().generatedAlwaysAsIdentity(),
  date: date('date', { mode: 'string' }).notNull(),
  section: text('section').$type<SectionKey>().notNull(),
  status: text('status').$type<'ok' | 'failed'>().notNull(),
  message: text('message'), // ok면 null
  articleCount: integer('article_count').notNull(),
  finishedAt: timestamp('finished_at', { withTimezone: true }).notNull(),
}).enableRLS();

// 아침 알림 구독(O5 · D30, 0007): 기기 하나 = 1행(로그인 없이 · 계정 · IP · user agent 칸 없음). endpoint unique = 같은 기기는 키만 갱신(이 고유 키가 인덱스).
// last_sent_on = 그날(KST) 보낸 표시(재실행해도 하루 1통). 끄면 그 행을 지우고, 푸시 서비스가 404 · 410을 주면 발송 명령이 지움
export const pushSubscriptions = pgTable('push_subscriptions', {
  id: text('id').primaryKey(), // UUID
  endpoint: text('endpoint').notNull().unique(),
  p256dh: text('p256dh').notNull(),
  auth: text('auth').notNull(),
  createdAt: timestamp('created_at', { withTimezone: true }).notNull().defaultNow(),
  lastSentOn: date('last_sent_on', { mode: 'string' }),
}).enableRLS();

// ex10 인증 테이블은 공식 Better Auth CLI로 별도 생성한다.
// O14: 관심 키워드와 기기 연결은 추가 표에만 저장. 기존 기사/이슈 ID 및 익명 아침 구독 보존.
export const savedKeywords = pgTable('saved_keywords', {
  id: text('id').primaryKey(), userId: text('user_id').notNull().references(() => user.id, { onDelete: 'cascade' }),
  name: text('name').notNull(), normalized: text('normalized').notNull(), color: integer('color').notNull(),
  alerts: boolean('alerts').notNull().default(false), baseline: text('baseline').array().notNull().default([]),
  createdAt: timestamp('created_at', { withTimezone: true }).notNull().defaultNow(),
  enabledAt: timestamp('enabled_at', { withTimezone: true }).notNull().defaultNow(),
}, t => [unique('saved_keywords_owner_name').on(t.userId, t.normalized), unique('saved_keywords_owner_color').on(t.userId, t.color), check('saved_keywords_color_range', sql`${t.color} BETWEEN 0 AND 4`)]).enableRLS();
export const keywordDevices = pgTable('keyword_devices', {
  subscriptionId: text('subscription_id').primaryKey().references(() => pushSubscriptions.id, { onDelete: 'cascade' }),
  userId: text('user_id').notNull().references(() => user.id, { onDelete: 'cascade' }),
  sessionId: text('session_id').references(() => session.id, { onDelete: 'set null' }),
  morning: boolean('morning').notNull().default(true), seen: text('seen').array().notNull().default([]),
}).enableRLS();
// O15 A단계: 묶기가 사건마다 만드는 검색어(terms)를 버리지 않고 이슈에 붙여 둔다(키워드 풀의 재료).
// group_no 0 = 사건의 주체 고유명사 · 1 = 핵심 행동, pos = 그 그룹 안 표기 순서(0이 대표). 추가 전용이며 이슈를 지우면 함께 지워진다
export const issueTerms = pgTable('issue_terms', {
  issueId: text('issue_id').notNull().references(() => issues.id, { onDelete: 'cascade' }),
  groupNo: integer('group_no').notNull(),
  pos: integer('pos').notNull(),
  term: text('term').notNull(),
}, t => [
  primaryKey({ name: 'issue_terms_pk', columns: [t.issueId, t.groupNo, t.pos] }),
  check('issue_terms_group_range', sql`${t.groupNo} BETWEEN 0 AND 1`),
  check('issue_terms_pos_range', sql`${t.pos} BETWEEN 0 AND 2`),
]).enableRLS();
// O15 B단계: 키워드 해설글 한 편. **추가 전용 · 불변**(UPDATE · DELETE 하지 않는다 — 나중 분석 북마크가 옛 행을 가리킨다).
// id = sha256(normalized|days|input_hash)이므로 같은 입력으로 다시 만들어도 행이 하나고, 글이 달라지는 것은 새 input_hash = 새 행이다.
// body = 사람이 읽는 글(현황 · 배경 · 용어 · 흐름 · 쟁점 · 확인되지 않은 것), 숫자 칸(stat_*)은 코드가 계산해 따로 둔다
export const keywordAnalyses = pgTable('keyword_analyses', {
  id: text('id').primaryKey(),
  keyword: text('keyword').notNull(),
  normalized: text('normalized').notNull(),
  days: integer('days').notNull(),
  fromDate: date('from_date', { mode: 'string' }).notNull(),
  toDate: date('to_date', { mode: 'string' }).notNull(),
  inputHash: text('input_hash').notNull(),
  model: text('model').notNull(),
  body: jsonb('body').notNull(),
  eventIds: text('event_ids').array().notNull().default([]),
  sections: text('sections').array().$type<SectionKey[]>().notNull().default([]),
  statDays: integer('stat_days').notNull(),
  statEvents: integer('stat_events').notNull(),
  statSources: integer('stat_sources').notNull(),
  chars: integer('chars').notNull(),
  inputTokens: integer('input_tokens').notNull().default(0),
  outputTokens: integer('output_tokens').notNull().default(0),
  createdAt: timestamp('created_at', { withTimezone: true }).notNull().defaultNow(),
}, t => [
  index('keyword_analyses_lookup').on(t.normalized, t.days, t.createdAt.desc()),
  check('keyword_analyses_days', sql`${t.days} IN (7, 30)`),
]).enableRLS();
export * from './auth-schema';
