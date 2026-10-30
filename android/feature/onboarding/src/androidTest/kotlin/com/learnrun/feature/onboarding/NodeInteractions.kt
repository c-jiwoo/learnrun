package com.learnrun.feature.onboarding

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollTo

/**
 * 스크롤 영역 안의 노드만 [performScrollTo]로 화면에 끌어온다.
 * 첫 실행·설정 화면의 "다음"·"저장" 같은 CTA는 스크롤 밖 하단에 고정돼 있어 [performScrollTo]를 부르면 실패하므로 그대로 둔다.
 */
fun SemanticsNodeInteraction.scrollToIfNeeded(): SemanticsNodeInteraction {
    var parent = fetchSemanticsNode().parent
    while (parent != null) {
        if (SemanticsActions.ScrollBy in parent.config) return performScrollTo()
        parent = parent.parent
    }
    return this
}

/** 자식 글자를 합치지 않는 카드·행에서 [text]를 포함한 자식 글자가 있는지 본다. */
fun SemanticsNodeInteraction.assertHasDescendantText(text: String): SemanticsNodeInteraction {
    val matcher = hasText(text, substring = true)
    val found = fetchSemanticsNode().children.any { child -> child.matchesSelfOrDescendant(matcher) }
    if (!found) throw AssertionError("'$text'를 포함한 자식 글자가 없다")
    return this
}

private fun SemanticsNode.matchesSelfOrDescendant(matcher: SemanticsMatcher): Boolean =
    matcher.matches(this) || children.any { it.matchesSelfOrDescendant(matcher) }
