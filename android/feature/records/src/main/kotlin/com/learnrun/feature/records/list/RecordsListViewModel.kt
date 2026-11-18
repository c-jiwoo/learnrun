package com.learnrun.feature.records.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.AlbumDayCell
import com.learnrun.core.domain.records.RecordListItem
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn

/** 기록 탭이 읽는 스테이지 상태. 실력 측정 진입은 설정 > 운동 목표로 옮겨 측정 관련 값은 두지 않는다(2026-11-06). */
data class RecordsEntry(
    val readiness: StageReadiness,
    val currentStageNumber: Int? = null,
)

data class RecordsListState(
    val entry: RecordsEntry? = null,
    val header: RecordsHeaderState = RecordsHeaderState(),
    val failed: Boolean = false,
    // 기록 탭 앨범 카드: 기록이 있는 가장 최근 달의 최신 칸들(러닝 앨범과 같은 데이터, 사진 또는 섬).
    val album: List<AlbumDayCell> = emptyList(),
    // 진입 정보·주간 안내·앨범을 한 번씩 다 받았는지. 앱을 켤 때 기록 탭을 미리 채워 두는 로딩 화면이 이 값을 기다린다.
    val loaded: Boolean = false,
)

/** 같은 PagingData를 상세 왕복·탭 재진입 때 다시 수집할 수 있도록 VM 범위에 보관한다. */
@OptIn(ExperimentalCoroutinesApi::class)
class RecordsListViewModel(
    records: RecordsReadRepository,
    entries: Flow<RecordsEntry>,
    weekly: Flow<WeeklyRunGuide?>,
    accountId: Id,
) : ViewModel() {
    val pages: Flow<PagingData<RecordListItem>> = records.pagedList().cachedIn(viewModelScope)

    // 앨범을 못 읽어도 기록 탭은 그대로 보이게 빈 목록으로 둔다(카드는 예전처럼 날짜 섬 타일). Room 구독은 일시 오류를 내지 않아
    // 다시 구독하지 않는다. 오류가 나면 이 VM이 살아 있는 동안 앨범 카드는 섬 타일로 남는다.
    // 처음 값 null은 아직 읽는 중이라는 뜻이다. 화면은 빈 목록과 같게 그리고, 로딩 화면은 null이 아닐 때까지 기다린다.
    private val album: Flow<List<AlbumDayCell>?> =
        flow { emitAll(records.observeAlbumMonths()) }
            .map { it.firstOrNull() }
            .distinctUntilChanged()
            .flatMapLatest { month ->
                month?.let { m -> records.observeAlbumMonth(m).map { it.cells.take(ALBUM_PREVIEW_CELLS) } }
                    ?: flowOf(emptyList())
            }.onStart<List<AlbumDayCell>?> { emit(null) }
            .catch { emit(emptyList()) }

    val state =
        combine(entries, weekly, album) { entry, guide, cells ->
            val ownGuide = guide?.takeIf { it.userId == accountId }
            RecordsListState(
                entry = entry,
                header = RecordsHeaderState(ownGuide?.completedRuns, ownGuide?.weeklyFrequency),
                album = cells.orEmpty(),
                loaded = cells != null,
            )
        }.catch { emit(RecordsListState(failed = true, loaded = true)) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RecordsListState())
}

// 기록 탭 앨범 카드에 보이는 칸 수.
internal const val ALBUM_PREVIEW_CELLS = 4
