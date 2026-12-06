package io.github.jwavascript.issuerank.ui

import io.github.jwavascript.issuerank.data.TestFiles
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * `TextOverflow.Ellipsis`를 선언한 곳을 **목록으로 못 박는다**(11-05 독립 심사 ③-8).
 *
 * 왜 필요한가: 계측의 넘침 검사(`AccountTestSupport.textWidthOverflow`)는 `Ellipsis` 노드를 **일부러 넘침으로 세지 않는다**
 * — 웹과 같게 앱이 직접 말줄임을 선언한 자리이기 때문이다. 그래서 나중에 다른 곳에 `Ellipsis`가 붙으면
 * **그 글은 조용히 넘침 검사 밖으로 나간다**(C18 같은 잘림이 시험을 통과해 버린다).
 * 이 시험이 깨지면 "줄을 늘렸다"가 아니라 **"넘침 검사에서 빠질 글을 하나 더 만들었다"**는 뜻이다.
 * 새 자리가 정말 말줄임이어야 하는지 보고, 맞으면 아래 목록과 `textWidthOverflow`의 KDoc을 같이 고칠 것.
 */
class EllipsisDeclarationsTest {
    /** 파일별 `TextOverflow.Ellipsis` 선언 수 — 늘리려면 위 KDoc을 읽을 것 */
    private val expected: Map<String, Int> = mapOf(
        "ui/BookmarksSlot.kt" to 1, // 북마크 화면 "{이름} · 로그아웃" — 긴 이름을 줄임(웹과 같음)
        "ui/Header.kt" to 1, //         머리 계정 단추 — 같은 글 · 같은 동작
        "ui/IssueMapView.kt" to 1, //   이슈맵 타일 제목 — 칸 높이에 맞춰 줄 수를 정하고 넘으면 줄임
    )

    @Test
    fun ellipsisIsDeclaredOnlyWhereTheWebDoesIt() {
        val main: File = TestFiles.repoFile("android/app/src/main/java/io/github/jwavascript/issuerank")
        val found: Map<String, Int> = main.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .map { file ->
                val path: String = file.relativeTo(main).path.replace(File.separatorChar, '/')
                val count: Int = file.readText(Charsets.UTF_8).split("TextOverflow.Ellipsis").size - 1
                path to count
            }
            .filter { it.second > 0 }
            .toMap()
        assertEquals("TextOverflow.Ellipsis 선언 자리가 달라짐", expected, found)
    }
}
