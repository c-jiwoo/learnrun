package com.learnrun.feature.records.navigation

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.navigation.navigation
import java.time.YearMonth

object RecordsDestinations {
    const val ROOT = "records"
    const val RUN_ID = "runId"
    const val MONTH = "yyyy-MM"
    const val LIST = "$ROOT/list"
    const val DETAIL = "$ROOT/detail/{$RUN_ID}"
    const val GROWTH = "$ROOT/growth"
    const val ALBUM = "$ROOT/album/{$MONTH}"
    const val WEIGHT = "$ROOT/weight"

    fun detail(runId: String) = "$ROOT/detail/${Uri.encode(runId)}"

    fun album(month: YearMonth) = "$ROOT/album/$month"
}

// 화면은 app이 콜백으로 연결한다. Setup에서는 기존 자리 표시 화면을 쓴다.
fun NavGraphBuilder.recordsGraph(
    listScreen: @Composable () -> Unit,
    detailScreen: @Composable (runId: String) -> Unit,
    growthScreen: @Composable () -> Unit,
    albumScreen: @Composable (month: String) -> Unit,
    weightScreen: @Composable () -> Unit,
) {
    navigation(startDestination = RecordsDestinations.LIST, route = RecordsDestinations.ROOT) {
        composable(RecordsDestinations.LIST) { listScreen() }
        composable(
            route = RecordsDestinations.DETAIL,
            arguments = listOf(navArgument(RecordsDestinations.RUN_ID) { type = NavType.StringType }),
        ) { entry ->
            detailScreen(requireNotNull(entry.arguments?.getString(RecordsDestinations.RUN_ID)))
        }
        composable(RecordsDestinations.GROWTH) { growthScreen() }
        composable(
            route = RecordsDestinations.ALBUM,
            arguments = listOf(navArgument(RecordsDestinations.MONTH) { type = NavType.StringType }),
        ) { entry ->
            albumScreen(requireNotNull(entry.arguments?.getString(RecordsDestinations.MONTH)))
        }
        composable(RecordsDestinations.WEIGHT) { weightScreen() }
    }
}
