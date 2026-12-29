package com.fantasyidler.ui.theme

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerScope
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier

/**
 * Settings > Swipe between tabs. Off stops tabbed screens' pagers from responding to
 * swipes, so tabs only change when tapped; TV remotes otherwise made some screens bounce
 * between tabs (issue #2118).
 */
val LocalTabSwipeEnabled = compositionLocalOf { true }

@OptIn(ExperimentalFoundationApi::class)
private val NoSidewaysBringIntoView = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/**
 * HorizontalPager for tabbed screens. On TV the default bring-into-view spec pivots focused
 * items to ~30% of the container, which dragged the pager half a page whenever D-pad focus or
 * a text field landed on a page, and snapping pulled it back in a loop (issue #2310). Pages
 * get the original spec back so their own lists still scroll focused items into view.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TabPager(
    state: PagerState,
    modifier: Modifier = Modifier,
    pageContent: @Composable PagerScope.(page: Int) -> Unit,
) {
    val pageSpec = LocalBringIntoViewSpec.current
    CompositionLocalProvider(LocalBringIntoViewSpec provides NoSidewaysBringIntoView) {
        HorizontalPager(state = state, modifier = modifier, userScrollEnabled = LocalTabSwipeEnabled.current) { page ->
            CompositionLocalProvider(LocalBringIntoViewSpec provides pageSpec) { pageContent(page) }
        }
    }
}
