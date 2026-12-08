// npm run analyze [-- --count N]: 풀 상위 키워드의 해설글을 만들어 keyword_analyses에 넣음(O15 B단계, US-17)
// --count = 이 실행의 AI 호출 상한이자 저장 상한(0~30, **기본 0 = 아무것도 만들지 않음**). 하루 실행에서는 steps.ts가 넘긴다.
// 검사(옵션 → N ≥ 1이면 키 → DB)를 통과해야 요청. 오류는 문구만 찍음(오류 객체 · 환경 변수 금지)
// 종료 코드: 0 실패 없음 · 1 실패 있음 · 2 검사 · DB 오류
import { aiClient, BRIEF_MODEL } from './ai';
import { runBriefs } from './brief-run';
import { connectDb } from './db/client';
import { dbKeywordStore } from './db/keywords';
import { hide } from './hide';

const LABEL: Record<string, string> = { ok: 'ok', skipped: '건너뜀: 입력이 같음', insufficient: '건너뜀: 재료 부족', failed: '실패' };

async function main(): Promise<number> {
  // --count N(0~30, 기본 0) = 이번에 만들 최대 편수. 비용이 드는 단계라 기본은 끔
  const args = process.argv.slice(2);
  const at = args.indexOf('--count');
  const count = at < 0 ? 0 : Number(args[at + 1]);
  if (!Number.isInteger(count) || count < 0 || count > 30) {
    console.log('--count는 0~30입니다');
    return 2;
  }
  const key = process.env.OPENAI_API_KEY ?? '';
  if (count >= 1 && !key) {
    console.log('OPENAI_API_KEY가 없습니다');
    return 2;
  }
  if (count === 0) {
    console.log('해설 상한 0 · 만들지 않음');
    return 0;
  }

  let conn: ReturnType<typeof connectDb> | undefined;
  try {
    conn = connectDb();
    const result = await runBriefs({ store: dbKeywordStore(conn.db), writeBrief: aiClient(key).writeBrief, model: BRIEF_MODEL, count });
    console.log(`해설 ${BRIEF_MODEL} · 최대 ${count}편`);
    for (const row of result.rows) {
      // 찍는 것은 키워드 이름 · 상태 · 글자 수뿐이다(글 본문 · 기사 제목 · 개인 자료는 찍지 않는다)
      console.log(`  ${row.keyword} ${row.days}일 ${LABEL[row.state]}${row.state === 'ok' ? ` · ${row.chars}자 · 근거 ${row.events}건` : ''}`);
    }
    console.log(`대상 ${result.targets} · 요청 ${result.requests}번 · 저장 ${result.saved} · 건너뜀 ${result.skipped} · 재료 부족 ${result.insufficient} · 실패 ${result.failed}`);
    console.log(`토큰 입력 ${result.usage.input} · 출력 ${result.usage.output}`);
    return result.code;
  } catch (err) {
    // Drizzle은 드라이버 오류를 감싸므로 감싼 원래 오류(cause)가 있으면 그 문구(한 줄)만
    const e = err instanceof Error && err.cause instanceof Error ? err.cause : err;
    console.log(`DB 오류: ${hide(e instanceof Error ? e.message : String(e))}`);
    return 2;
  } finally {
    await conn?.client.end();
  }
}

main().then(code => { process.exitCode = code; });
