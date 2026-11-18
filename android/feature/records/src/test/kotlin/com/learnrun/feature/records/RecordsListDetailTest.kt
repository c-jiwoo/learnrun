package com.learnrun.feature.records

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.port.FeedbackEmptyReason
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.port.ReportSections
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.records.DurationAxisDetail
import com.learnrun.core.domain.records.FixedTimeDistanceState
import com.learnrun.core.domain.records.HoldDistanceDetail
import com.learnrun.core.domain.records.RecordAssessment
import com.learnrun.core.domain.records.RecordDetail
import com.learnrun.core.domain.records.RecordVerdict
import com.learnrun.core.domain.records.TargetDistanceState
import com.learnrun.core.domain.report.PerceivedExertionRule
import com.learnrun.core.domain.report.ReportRecordMapper
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.RunGoalProgress
import com.learnrun.core.domain.report.RunResultSummary
import com.learnrun.core.domain.report.judge.JudgementWindowRules
import com.learnrun.core.domain.report.judge.ReportJudgementEngine
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import com.learnrun.core.fixtures.report.ReportGoldenSampleId
import com.learnrun.core.fixtures.report.ReportGoldenSamples
import com.learnrun.feature.records.detail.RecordDetailRoute
import com.learnrun.feature.records.detail.RecordDetailScreen
import com.learnrun.feature.records.detail.RecordDetailSlots
import com.learnrun.feature.records.detail.RecordDetailState
import com.learnrun.feature.records.detail.RecordDetailTestTags
import com.learnrun.feature.records.detail.RecordDetailViewModel
import com.learnrun.feature.records.list.RecordsEntry
import com.learnrun.feature.records.list.RecordsHeader
import com.learnrun.feature.records.list.RecordsHeaderState
import com.learnrun.feature.records.list.RecordsListRoute
import com.learnrun.feature.records.list.RecordsListScreen
import com.learnrun.feature.records.list.RecordsListState
import com.learnrun.feature.records.list.RecordsListViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class RecordsListDetailTest {
    @get:Rule
    val compose = createComposeRule()

    private fun showDetail(
        detail: RecordDetail,
        graph: (Id) -> Unit = {},
        assessment: (Id) -> Unit = {},
        save: (Int) -> Unit = {},
    ) {
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                RecordDetailScreen(RecordDetailState(detail, loading = false), {}, graph, assessment, save, {})
            }
        }
    }

    private fun visible(text: String) {
        compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `심박 수집 간격 안내는 상세 데이터 변경을 반영한다`() {
        val detail = mutableStateOf(detailOf(fixture(RecordsScenario.DETAIL_EQUALS)).copy(heartRateSparse = true))
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                RecordDetailScreen(RecordDetailState(detail.value, loading = false), {}, {}, {}, {}, {})
            }
        }
        visible("심박이 드문드문 들어왔어요")
        compose.runOnIdle { detail.value = detail.value.copy(heartRateSparse = false) }
        compose.onNodeWithText("심박이 드문드문 들어왔어요").assertDoesNotExist()
    }

    @Test
    fun `app이 넘긴 자리로 달린 경로·피로도·오늘의 한 장 카드와 인증하기 키를 그린다`() {
        val detail = detailOf(fixture(RecordsScenario.DETAIL_EQUALS))
        var shared = 0
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                RecordDetailScreen(
                    RecordDetailState(detail, loading = false),
                    {},
                    {},
                    {},
                    {},
                    {},
                    slots =
                        RecordDetailSlots(
                            routeMap = { runId, _, modifier -> Text("지도 $runId", modifier.testTag("test_route_map")) },
                            fatigue = { Text("피로도 카드", Modifier.testTag("test_fatigue")) },
                            recordCard = { Text("자동 기록 카드", Modifier.testTag("test_record_card")) },
                            onShareCard = { shared++ },
                        ),
                )
            }
        }
        compose.onNodeWithText(recordStartedAtText(detail.startedAt, detail.startConditions.zoneId), substring = true).assertExists()
        visible("달린 경로")
        compose.onNodeWithTag("test_route_map").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("지도 ${detail.runId}").assertExists()
        compose.onNodeWithTag("test_fatigue").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("test_record_card").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(RecordDetailTestTags.SHARE_CARD).performScrollTo().performClick()
        assertEquals(1, shared)
    }

    @Test
    fun `자리를 넘기지 않으면 달린 경로 카드와 인증하기 키가 없다`() {
        showDetail(detailOf(fixture(RecordsScenario.DETAIL_EQUALS)))

        compose.onNodeWithText("달린 경로").assertDoesNotExist()
        compose.onNodeWithTag(RecordDetailTestTags.SHARE_CARD).assertDoesNotExist()
        compose.onNodeWithTag(RecordDetailTestTags.ROUTE).assertDoesNotExist()
    }

    @Test
    fun `LIST_ORDER badges and row click preserve exact saved record id`() {
        val fixture = fixture(RecordsScenario.LIST_ORDER)
        val source =
            fixture.foundation.runs
                .filter {
                    it.endedAt != null
                }.sortedWith(
                    compareByDescending<RunRecord> {
                        it.startedAt
                    }.thenByDescending { it.id.toString() },
                )
        val rows = source.map { listItem(detailOf(fixture, it)) }
        val pages = MutableStateFlow(PagingData.from(rows))
        var opened: Id? = null
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                RecordsListScreen(
                    RecordsListState(RecordsEntry(StageReadiness.READY)),
                    pages.collectAsLazyPagingItems(),
                    { opened = it },
                )
            }
        }
        compose.onNodeWithTag("records_home").performScrollToNode(hasTestTag("record_${rows.first().runId}"))
        compose
            .onNodeWithTag("record_${rows.first().runId}")
            .assertIsDisplayed()
            .performClick()
        assertEquals(rows.first().runId, opened)
        compose.onAllNodesWithText("새 결과", useUnmergedTree = true)[0].assertExists()
        // 서버 미반영 배지는 목록에 없고 상세 머리에만 있다(DEC-011-14).
        compose.onAllNodesWithText("업로드 전", useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithText("최근 러닝").assertExists()
        val first = rows.first()
        compose.onNodeWithText(recordStartedAtText(first.startedAt, first.zoneId), useUnmergedTree = true).assertExists()
    }

    @Test
    fun `LIST_VERDICT badges use result screen wording and never show not applicable`() {
        val base = listItem(detailOf(fixture(RecordsScenario.DETAIL_EQUALS))).copy(isNewResult = false, notUploaded = false)
        // 종류·판정·승급 반영. 승급한 기록 도전은 승급 아이콘과 "통과" 배지를 같이 보인다(DEC-011-14).
        val rows =
            listOf(
                Triple(RunKind.CHALLENGE, RecordVerdict.PASSED, true),
                Triple(RunKind.CHALLENGE, RecordVerdict.PASSED, false),
                Triple(RunKind.MAINTENANCE, RecordVerdict.FAILED, false),
                Triple(RunKind.MAINTENANCE, RecordVerdict.PENDING, false),
                Triple(RunKind.ASSESSMENT, null, false),
            ).mapIndexed { index, (kind, verdict, promoted) ->
                base.copy(runId = Id(java.util.UUID(0, index + 1L)), kind = kind, verdict = verdict, promoted = promoted)
            }
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                RecordsListScreen(
                    RecordsListState(RecordsEntry(StageReadiness.READY)),
                    flowOf(PagingData.from(rows)).collectAsLazyPagingItems(),
                    {},
                )
            }
        }
        compose.onNodeWithTag("records_home").performScrollToNode(hasTestTag("record_${rows.last().runId}"))
        compose.onAllNodesWithText("통과", useUnmergedTree = true).assertCountEquals(2)
        compose.onAllNodesWithText("실패", useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithText("판정 중", useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithText("판정 대상 아님", useUnmergedTree = true).assertCountEquals(0)
        // 아이콘 키는 종류·판정·승급마다 하나씩이고, 판정 배지는 종류 제목과 같은 줄에 있다.
        listOf("PROMOTED", "PASSED", "FAILED", "PENDING", "ASSESSMENT").forEach { name ->
            compose.onAllNodesWithTag("record_icon_$name", useUnmergedTree = true).assertCountEquals(1)
        }
        compose.onAllNodesWithTag("record_icon_NONE", useUnmergedTree = true).assertCountEquals(0)
        val title = compose.onAllNodesWithText("기록 도전", useUnmergedTree = true)[0].getUnclippedBoundsInRoot()
        val badge = compose.onAllNodesWithText("통과", useUnmergedTree = true)[0].getUnclippedBoundsInRoot()
        assertTrue("판정 배지는 제목 오른쪽 같은 줄에 있다", badge.left >= title.right && badge.top < title.bottom && badge.bottom > title.top)
    }

    @Test
    fun `NEW_RESULT detail entry clears badge and LATE_RPE keeps saved judgement on return`() {
        val fixture = fixture(RecordsScenario.LATE_RPE)
        val run = fixture.foundation.runs.last { it.kind == RunKind.CHALLENGE }
        val repository = UiRecordsRepository(detailOf(fixture, run))
        val seen = UiResultSeen(repository)
        var written: Pair<Id, Int>? = null
        compose.setContent {
            val list =
                viewModel {
                    RecordsListViewModel(
                        repository,
                        flowOf(RecordsEntry(StageReadiness.READY)),
                        flowOf(null),
                        accountId = RecordsScenarios.OWNER,
                    )
                }
            val detail =
                viewModel {
                    RecordDetailViewModel(run.id, repository, seen) { id, level ->
                        written = id to level
                        val report = (PerceivedExertionRule.apply(run, level) as DomainResult.Success).value
                        repository.detail.value = repository.detail.value!!.copy(report = report)
                        DomainResult.Success(Unit)
                    }
                }
            var opened by remember { mutableStateOf(false) }
            LearnRunTheme(darkTheme = false) {
                if (opened) {
                    RecordDetailRoute(detail, onBack = { opened = false }, onOpenGraph = {}, onContinueAssessment = {})
                } else {
                    RecordsListRoute(list, onOpenDetail = { opened = true })
                }
            }
        }
        compose.onNodeWithTag("records_home").performScrollToNode(hasTestTag("record_${run.id}"))
        compose.onNodeWithTag("record_${run.id}").performClick()
        visible("적당해요")
        compose.onNodeWithText("적당해요").performClick()
        compose.runOnIdle {
            assertEquals(run.id to 3, written)
            assertEquals(run.judgement, repository.detail.value!!.judgement)
            assertEquals(run.start, repository.detail.value!!.startConditions)
        }
        compose.onNodeWithContentDescription("뒤로").performScrollTo().performClick()
        compose.onNodeWithTag("records_home").performScrollToNode(hasTestTag("record_${run.id}"))
        compose.onNodeWithTag("record_${run.id}").assertIsDisplayed()
        compose.onNodeWithText("새 결과").assertDoesNotExist()
        compose.runOnIdle { assertEquals(setOf(run.id), seen.ids.value) }
    }

    @Test
    fun `EMPTY_BEFORE_ASSESSMENT shows plain records title without start guide`() {
        var entry by mutableStateOf(RecordsEntry(StageReadiness.NEEDS_ONBOARDING))
        val pages = MutableStateFlow(PagingData.empty<com.learnrun.core.domain.records.RecordListItem>())
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                RecordsListScreen(RecordsListState(entry), pages.collectAsLazyPagingItems(), {})
            }
        }
        listOf(
            RecordsEntry(StageReadiness.NEEDS_ONBOARDING),
            RecordsEntry(StageReadiness.NEEDS_FIRST_ASSESSMENT),
            RecordsEntry(StageReadiness.NEEDS_LADDER_SELECTION),
            RecordsEntry(StageReadiness.READY),
        ).forEach { state ->
            compose.runOnIdle { entry = state }
            compose.onNodeWithText("기록").assertIsDisplayed()
            compose.onNodeWithText("아직 러닝 기록이 없어요").assertExists()
            listOf("아직 출발선에 서 있어요", "출발선", "온보딩 이어 하기", "측정 결과에서 이어 하기", "첫 측정 시작", "첫 측정을 마치면 여기에 생겨요")
                .forEach { compose.onNodeWithText(it).assertDoesNotExist() }
            compose.onNodeWithTag("records_empty_guide").assertDoesNotExist()
        }
    }

    @Test
    fun `RECENT_RUNS shows five rows first and more expands by ten`() {
        val base = listItem(detailOf(fixture(RecordsScenario.DETAIL_EQUALS))).copy(isNewResult = false, notUploaded = false)
        val rows = (1..18).map { base.copy(runId = Id(java.util.UUID(0, it.toLong()))) }
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                RecordsListScreen(
                    RecordsListState(RecordsEntry(StageReadiness.READY)),
                    flowOf(PagingData.from(rows)).collectAsLazyPagingItems(),
                    {},
                )
            }
        }

        val list = compose.onNodeWithTag("records_home")
        // "더보기"는 펼친 마지막 행 바로 아래에 있다. 그 근처에 마지막 행은 있고 다음 행은 없어야 한다.
        list.performScrollToNode(hasTestTag("records_more"))
        list.performScrollToNode(hasTestTag("record_${rows[4].runId}"))
        list.performScrollToNode(hasTestTag("records_more"))
        compose.onAllNodesWithTag("record_${rows[5].runId}").assertCountEquals(0)
        compose.onNodeWithTag("records_more").performClick()
        list.performScrollToNode(hasTestTag("record_${rows[14].runId}"))
        list.performScrollToNode(hasTestTag("records_more"))
        compose.onAllNodesWithTag("record_${rows[15].runId}").assertCountEquals(0)
        compose.onNodeWithTag("records_more").performClick()
        list.performScrollToNode(hasTestTag("record_${rows.last().runId}"))
        compose.onNodeWithTag("records_more").assertDoesNotExist()
        compose.onNodeWithText("실력 측정").assertDoesNotExist()
        compose.onNodeWithTag("records_reassess").assertDoesNotExist()
    }

    @Test
    fun `growth wide shortcut opens growth and weight shortcut is gone from the records list`() {
        var growth = 0
        var weight = 0
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                RecordsListScreen(
                    RecordsListState(RecordsEntry(StageReadiness.READY)),
                    flowOf(PagingData.empty<com.learnrun.core.domain.records.RecordListItem>()).collectAsLazyPagingItems(),
                    {},
                    onOpenGrowth = { growth++ },
                    onOpenWeight = { weight++ },
                )
            }
        }
        compose.onNodeWithTag("records_home").performScrollToNode(hasTestTag("records_open_growth"))
        compose.onNodeWithTag("records_open_growth").assertIsDisplayed().performClick()
        compose.onNodeWithText("처음과 지금 비교하기").assertIsDisplayed()
        // 칼로리·체중 바로가기는 기록 탭에서 뺐다. onOpenWeight를 넘겨도 카드가 생기지 않는다.
        compose.onNodeWithTag("records_weight_entry").assertDoesNotExist()
        compose.onNodeWithText("칼로리·체중").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1 to 0, growth to weight) }
    }

    @Test
    fun `REWARD_HEADER displays actual four of three and missing weekly guide`() {
        var header by mutableStateOf(RecordsHeaderState(4, 3))
        compose.setContent { LearnRunTheme(darkTheme = false) { RecordsHeader(header) } }
        compose.onNodeWithText("4/3").assertIsDisplayed()
        compose.onNodeWithText("이번 주 완료").assertIsDisplayed()
        // 누적 XP·연속 칸은 홈 상단과 겹쳐 기록 탭에서 뺐다.
        compose.onNodeWithText("누적 XP").assertDoesNotExist()
        compose.runOnIdle { header = RecordsHeaderState() }
        compose.onNodeWithText("4/3").assertDoesNotExist()
        compose.onNodeWithText("정보 없음").assertIsDisplayed()
    }

    @Test
    fun `unsaved assessment outcome opens owner result without ordinary exertion input`() {
        val detail = detailOf(fixture()).copy(kind = RunKind.ASSESSMENT, assessment = null)
        var opened: Id? = null
        showDetail(detail, assessment = { opened = it })
        visible("측정 결과 확인")
        compose.onNodeWithText("측정 결과 확인").performClick()
        assertEquals(detail.runId, opened)
        compose.onNodeWithText("적당해요").assertDoesNotExist()
    }

    @Test
    fun `saved assessment exertion reads measurement result and has no ordinary report editor`() {
        val fixture = fixture(RecordsScenario.PAST_LOWER_STAGE)
        val measurement = fixture.foundation.measurements.first { it.valid }
        val run = fixture.foundation.runs.first { it.id == measurement.runId }
        val detail = detailOf(fixture, run).copy(assessment = RecordAssessment(measurement.type, true, null, null))
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                RecordDetailScreen(
                    RecordDetailState(detail, false),
                    {},
                    {},
                    {},
                    {},
                    {},
                    assessmentExertion = measurement.perceivedExertion,
                )
            }
        }
        visible("측정 체감 강도 ${measurement.perceivedExertion}")
        compose.onNodeWithText("적당해요").assertDoesNotExist()
    }

    @Test
    fun `DETAIL_EQUALS keeps elapsed and moving distinct and graph callback exact`() {
        val detail = detailOf(fixture()).copy(elapsedMs = 2_100_000, movingMs = 1_800_000)
        var opened: Id? = null
        showDetail(detail, graph = { opened = it })
        visible("35:00")
        visible("30:00")
        visible("칼로리 추정")
        visible(String.format(java.util.Locale.KOREA, "%.1f kcal", detail.calories.kcal))
        compose.onNodeWithTag("record_open_graph").performScrollTo().performClick()
        assertEquals(detail.runId, opened)
    }

    @Test
    fun `NO_CADENCE preserves stored pass and missing cadence label`() {
        val detail = detailOf(fixture(RecordsScenario.NO_CADENCE))
        showDetail(detail)
        visible("케이던스")
        // 측정되지 않은 값은 "-"로 보인다(2026-11-16 UI 검수). 다른 칸의 "-"가 아니라 케이던스 칸 값인지 본다(MR !637 리뷰).
        compose
            .onNode(hasText("-") and hasAnySibling(hasText("케이던스")), useUnmergedTree = true)
            .assertExists()
        visible("목표 페이스를 지킨 시간 82%")
        visible("판정 통과")
    }

    @Test
    fun `G05_BOUNDARY_696 displays saved ratio as 69 percent and preserves failure`() {
        val sample = ReportGoldenSamples.of(ReportGoldenSampleId.G05_BOUNDARY_696)
        val result =
            // G05는 1분 창을 손으로 센 표본이라 판정 창 규칙 없이(RAW) 계산한다(core:domain ReportGoldenSampleTest와 같다).
            ReportJudgementEngine(ReportGoldenSamples.clock(), ReportRules(judgementWindow = JudgementWindowRules.RAW))
                .evaluate(sample.start(), TrackingResult(sample.tracking), fatigue = null, elevation = null)
        assertEquals(sample.expected.passed, result.passed)
        val fixture = fixture()
        val base = fixture.foundation.runs.last { it.kind.isStageRun }
        val savedRun =
            base.copy(
                kind = sample.kind,
                start = sample.start(),
                tracking = sample.tracking,
                report = ReportRecordMapper.toReport(result),
                judgement = base.judgement.copy(status = JudgementStatus.FAILED, promotionApplied = false),
            )
        showDetail(detailOf(fixture, savedRun))

        visible("목표 페이스를 지킨 시간 ${sample.expected.displayPercent}%")
        compose.onNodeWithText("목표 페이스를 지킨 시간 70%").assertDoesNotExist()
        visible("판정 실패")
        visible(if (sample.kind == RunKind.CHALLENGE) "승급 안 함" else "승급 대상 아님")
    }

    @Test
    fun `DETAIL_VERDICT separates verdict line from promotion line for each run kind`() {
        val base = detailOf(fixture())
        val cases =
            listOf(
                Triple(RunKind.MAINTENANCE, JudgementStatus.NOT_APPLICABLE to false, RecordVerdict.FAILED) to
                    listOf("판정 실패", "승급 대상 아님"),
                Triple(RunKind.CHALLENGE, JudgementStatus.PASSED to true, RecordVerdict.PASSED) to listOf("판정 통과", "승급함"),
                Triple(RunKind.CHALLENGE, JudgementStatus.FAILED to false, RecordVerdict.FAILED) to listOf("판정 실패", "승급 안 함"),
                // 판정 줄이 없는 기록 도전에는 "승급 안 함"을 보이지 않는다.
                Triple(RunKind.CHALLENGE, JudgementStatus.NOT_APPLICABLE to false, null) to listOf("승급 대상 아님"),
                Triple(RunKind.MAINTENANCE, JudgementStatus.NOT_APPLICABLE to false, RecordVerdict.PASSED) to
                    listOf("판정 통과", "승급 대상 아님"),
                Triple(RunKind.ASSESSMENT, JudgementStatus.NOT_APPLICABLE to false, null) to listOf("승급 대상 아님"),
            )
        val detail = mutableStateOf(base)
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                RecordDetailScreen(RecordDetailState(detail.value, loading = false), {}, {}, {}, {}, {})
            }
        }
        cases.forEach { (case, expected) ->
            val (kind, judgement, verdict) = case
            compose.runOnIdle {
                detail.value =
                    base.copy(
                        kind = kind,
                        judgement = base.judgement.copy(status = judgement.first, promotionApplied = judgement.second),
                        verdict = verdict,
                    )
            }
            expected.forEach(::visible)
            if (verdict == null) compose.onNodeWithText("판정 ", substring = true).assertDoesNotExist()
            compose.onNodeWithText("판정 대상 아님").assertDoesNotExist()
            if (verdict == null) compose.onNodeWithText("승급 안 함").assertDoesNotExist()
            compose.onNodeWithText("저장된 통과", substring = true).assertDoesNotExist()
        }
    }

    @Test
    fun `PAST_LOWER_STAGE uses historical six and five instead of current stage`() {
        val detail = detailOf(fixture(RecordsScenario.PAST_LOWER_STAGE))
        showDetail(detail)
        visible("당시 현재 스테이지 6 · 선택 스테이지 5")
        visible("시작 목표 ${goalText(detail.goalSnapshot.goal)}")
    }

    @Test
    fun `DURATION_CONTINUOUS shows twenty moving ten continuous and unmet`() {
        val detail =
            detailOf(fixture(RecordsScenario.DURATION_CONTINUOUS)).copy(
                resultSummary =
                    RunResultSummary(
                        1_500_000,
                        300_000,
                        RunGoalProgress(true, 1_200_000.0, 600_000.0, false),
                        null,
                    ),
            )
        showDetail(detail)
        visible("목표 시간 20:00 · 미달")
        visible("목표에 인정된 시간 10:00")
    }

    @Test
    fun `target distance calculation and judgement are independent saved states`() {
        var detail by mutableStateOf(detailOf(fixture()).copy(targetDistance = TargetDistanceState.Calculating))
        compose.setContent {
            LearnRunTheme(darkTheme = false) { RecordDetailScreen(RecordDetailState(detail, false), {}, {}, {}, {}, {}) }
        }
        visible("목표 거리 실측 기록 계산 중")
        compose.runOnIdle { detail = detail.copy(targetDistance = TargetDistanceState.Measured(1_880_000)) }
        visible("목표 거리 실측 기록 31:20")
        compose.runOnIdle { detail = detail.copy(targetDistance = TargetDistanceState.Incomplete) }
        visible("목표 거리 실측 기록 미완주")
    }

    @Test
    fun `LATE_FEEDBACK displays late ready text then removes hidden sentence`() {
        val sentence = "끝까지 일정한 페이스로 달렸어요"
        var detail by mutableStateOf(
            detailOf(fixture()).copy(feedback = FeedbackView.Ready(listOf(sentence), false, RecordsScenarios.NOW, false)),
        )
        compose.setContent {
            LearnRunTheme(darkTheme = false) { RecordDetailScreen(RecordDetailState(detail, false), {}, {}, {}, {}, {}) }
        }
        visible(sentence)
        compose.runOnIdle { detail = detail.copy(feedback = FeedbackView.Empty(FeedbackEmptyReason.HIDDEN)) }
        compose.onNodeWithText(sentence).assertDoesNotExist()
        compose.onNodeWithText("AI 피드백").assertDoesNotExist()
    }

    // 018 T141: 완료인데 세 칸도 문장도 없으면 빈 AI 패널 대신 "없어요" 줄을 그린다.
    @Test
    fun `완료인데 그릴 내용이 없으면 빈 패널 대신 피드백이 없다고 보인다`() {
        val detail = detailOf(fixture()).copy(feedback = FeedbackView.Ready(emptyList(), false, RecordsScenarios.NOW, false))
        compose.setContent {
            LearnRunTheme(darkTheme = false) { RecordDetailScreen(RecordDetailState(detail, false), {}, {}, {}, {}, {}) }
        }
        visible("생성된 피드백이 없어요")
    }

    @Test
    fun `valid assessment continues in three and invalid assessment never prompts RPE`() {
        val base = detailOf(fixture()).copy(kind = RunKind.ASSESSMENT)
        var detail by mutableStateOf(base.copy(assessment = RecordAssessment(MeasurementType.FIRST, true, null, null)))
        var opened: Id? = null
        var writes = 0
        compose.setContent {
            LearnRunTheme(
                darkTheme = false,
            ) { RecordDetailScreen(RecordDetailState(detail, false), {}, {}, { opened = it }, { writes++ }, {}) }
        }
        visible("측정 결과에서 이어 하기")
        compose.onNodeWithText("측정 결과에서 이어 하기").performClick()
        assertEquals(base.runId, opened)
        compose.onNodeWithText("적당해요").assertDoesNotExist()
        compose.runOnIdle { detail = base.copy(assessment = RecordAssessment(MeasurementType.FIRST, false, "GPS 신호 부족", null)) }
        compose.onNodeWithText("측정 결과에서 이어 하기").assertDoesNotExist()
        compose.onNodeWithText("적당해요").assertDoesNotExist()
        assertEquals(0, writes)
    }

    // S15P31E104-571: 무효 측정 상세는 사유 코드 대신 사용자 말을 보이고, 스테이지 번호가 없는 측정에는 "정보 없음"만 있는 스테이지 줄을 그리지 않는다.
    @Test
    fun `무효 측정 상세는 사유를 사용자 말로 보이고 스테이지 번호가 없으면 스테이지 줄을 숨긴다`() {
        val base = detailOf(fixture())
        val detail =
            base.copy(
                kind = RunKind.ASSESSMENT,
                assessment = RecordAssessment(MeasurementType.FIRST, false, "SHORT_MOVING_TIME", null),
                startConditions =
                    base.startConditions.copy(journeyKind = null, currentStageNumber = null, selectedStageNumber = null),
            )
        showDetail(detail)
        visible("무효 · 달린 시간 10분 미만")
        compose.onNodeWithText("SHORT_MOVING_TIME", substring = true).assertDoesNotExist()
        compose.onNodeWithText("당시 현재", substring = true).assertDoesNotExist()
    }

    @Test
    fun `스테이지 번호가 하나라도 있으면 스테이지 줄을 그대로 보인다`() {
        val base = detailOf(fixture())
        val detail =
            base.copy(
                startConditions =
                    base.startConditions.copy(journeyKind = null, currentStageNumber = 3, selectedStageNumber = null),
            )
        showDetail(detail)
        visible("당시 현재 스테이지 3 · 선택 정보 없음")
    }

    // S15P31E104-595: 기록 도전은 선택 스테이지에 당시 현재 스테이지가 들어 있다. 제목은 도전한 스테이지로 보인다(QA 5차 F65).
    @Test
    fun `기록 도전 상세 제목은 도전 대상 스테이지를 보인다`() {
        val base = journeyDetail(JourneyKind.EXTEND)
        val detail =
            base.copy(
                startConditions = base.startConditions.copy(currentStageNumber = 1, selectedStageNumber = 1, challengeStageNumber = 2),
            )
        showDetail(detail)
        visible("기록 도전 · 늘리기 여정 스테이지 2")
        compose.onNodeWithText("기록 도전 · 늘리기 여정 스테이지 1").assertDoesNotExist()
        // 저장값 줄은 그대로다.
        compose.onNodeWithText("당시 현재 스테이지 1 · 선택 스테이지 1", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `측정이 아닌 기록은 스테이지 번호가 없어도 여정 종류가 붙은 스테이지 줄을 남긴다`() {
        val base = journeyDetail(JourneyKind.EXTEND)
        val detail =
            base.copy(startConditions = base.startConditions.copy(currentStageNumber = null, selectedStageNumber = null))
        showDetail(detail)
        compose.onNodeWithText("당시 현재 정보 없음 · 선택 정보 없음", substring = true).performScrollTo().assertIsDisplayed()
    }

    // 018 T020: 세 칸 결과는 칸 이름과 함께, 문장형 결과는 칸 이름 없이 문장만, 감춤은 카드 없음. 상세는 화면 상태만 그리고 요청을 보내지 않는다.
    @Test
    fun `세 칸 결과는 칸 이름과 함께 잘한 점 아쉬운 점 다음엔 순서로 보인다`() {
        val sections = ReportSections("끝까지 완주했어요.", "중간에 페이스가 조금 흔들렸어요.", "다음에도 같은 페이스를 지켜 봐요.")
        var callbacks = 0
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                RecordDetailScreen(
                    RecordDetailState(
                        detailOf(fixture()).copy(
                            feedback = FeedbackView.Ready(emptyList(), false, RecordsScenarios.NOW, false, sections = sections),
                        ),
                        false,
                    ),
                    { callbacks++ },
                    { callbacks++ },
                    { callbacks++ },
                    { callbacks++ },
                    { callbacks++ },
                )
            }
        }

        val labels = listOf("잘한 점", sections.good, "아쉬운 점", sections.shortfall, "다음엔", sections.next)
        labels.forEach { visible(it) }
        val tops = labels.map { compose.onNodeWithText(it).getUnclippedBoundsInRoot().top }
        assertTrue(tops.zipWithNext().all { (a, b) -> a < b })
        assertEquals(0, callbacks)
    }

    // 018 T127: 첫 측정 배치 요약은 같은 세 칸을 "측정 결과 / 이렇게 정했어요 / 이렇게 달려요"로 보인다.
    @Test
    fun `배치 요약이면 칸 이름이 측정 결과 이렇게 정했어요 이렇게 달려요 순서로 보인다`() {
        val sections =
            ReportSections(
                "쉬지 않고 20분 동안 3km를 달렸어요.",
                "이 페이스면 30분에 4.4km쯤 갈 수 있어요. 처음이라 조금 여유를 두고 3.97km로 시작해요.",
                "1km당 7분 33초 안팎으로 30분을 채워 봐요.",
            )
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                RecordDetailScreen(
                    RecordDetailState(
                        detailOf(fixture()).copy(
                            feedback =
                                FeedbackView.Ready(emptyList(), false, RecordsScenarios.NOW, false, sections = sections, placement = true),
                        ),
                        false,
                    ),
                    {},
                    {},
                    {},
                    {},
                    {},
                )
            }
        }

        val labels = listOf("측정 결과", sections.good, "이렇게 정했어요", sections.shortfall, "이렇게 달려요", sections.next)
        labels.forEach { visible(it) }
        val tops = labels.map { compose.onNodeWithText(it).getUnclippedBoundsInRoot().top }
        assertTrue(tops.zipWithNext().all { (a, b) -> a < b })
        listOf("잘한 점", "아쉬운 점", "다음엔").forEach { compose.onNodeWithText(it).assertDoesNotExist() }
    }

    @Test
    fun `배치 요약이 아닌 세 칸은 배치 요약 칸 이름을 쓰지 않는다`() {
        val sections = ReportSections("끝까지 완주했어요.", "중간에 페이스가 조금 흔들렸어요.", "다음에도 같은 페이스를 지켜 봐요.")
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                RecordDetailScreen(
                    RecordDetailState(
                        detailOf(fixture()).copy(
                            feedback = FeedbackView.Ready(emptyList(), false, RecordsScenarios.NOW, false, sections = sections),
                        ),
                        false,
                    ),
                    {},
                    {},
                    {},
                    {},
                    {},
                )
            }
        }

        visible("잘한 점")
        listOf("측정 결과", "이렇게 정했어요", "이렇게 달려요").forEach { compose.onNodeWithText(it).assertDoesNotExist() }
    }

    @Test
    fun `018 전 문장형 결과는 칸 이름 없이 문장만 보이고 감추면 카드가 없다`() {
        val sentence = "오늘 목표 페이스 안에서 82% 달렸어요."
        var detail by mutableStateOf(
            detailOf(fixture()).copy(feedback = FeedbackView.Ready(listOf(sentence), false, RecordsScenarios.NOW, false)),
        )
        compose.setContent {
            LearnRunTheme(darkTheme = false) { RecordDetailScreen(RecordDetailState(detail, false), {}, {}, {}, {}, {}) }
        }

        visible(sentence)
        listOf("잘한 점", "아쉬운 점", "다음엔").forEach { compose.onNodeWithText(it).assertDoesNotExist() }
        compose.runOnIdle { detail = detail.copy(feedback = FeedbackView.Empty(FeedbackEmptyReason.HIDDEN)) }
        compose.onNodeWithText("AI 피드백").assertDoesNotExist()
        compose.onNodeWithText(sentence).assertDoesNotExist()
    }

    @Test
    fun `JOURNEY_DETAIL 늘리기 기록은 여정 종류가 붙은 스테이지 번호와 고정 시간 안 거리 줄을 보인다`() {
        var detail by mutableStateOf(
            journeyDetail(JourneyKind.EXTEND, fixed = FixedTimeDistanceState.Measured(1_800_000, 4_500.0, 4_600.0)),
        )
        compose.setContent {
            LearnRunTheme(darkTheme = false) { RecordDetailScreen(RecordDetailState(detail, false), {}, {}, {}, {}, {}) }
        }
        visible("기록 도전 · 늘리기 여정 스테이지 3")
        visible("늘리기 여정 · 당시 현재 스테이지 2 · 선택 스테이지 3")
        visible("30분 안에 4.5km · 목표 4.6km")
        compose.runOnIdle { detail = detail.copy(fixedTimeDistance = FixedTimeDistanceState.Calculating) }
        visible("30분 안 거리 계산 중")
        compose.runOnIdle { detail = detail.copy(fixedTimeDistance = FixedTimeDistanceState.Incomplete) }
        visible("30분 안 거리 · 고정 시간 미달")
        compose.onNodeWithText("30분 안에", substring = true).assertDoesNotExist()
    }

    @Test
    fun `JOURNEY_DETAIL 버티기 거리 기록은 가장 긴 연속 구간 거리를 보이고 값이 없으면 정보 없음이다`() {
        var detail by mutableStateOf(journeyDetail(JourneyKind.HOLD, hold = HoldDistanceDetail(3_200.0)))
        compose.setContent {
            LearnRunTheme(darkTheme = false) { RecordDetailScreen(RecordDetailState(detail, false), {}, {}, {}, {}, {}) }
        }
        visible("기록 도전 · 버티기 여정 스테이지 3")
        visible("목표에 인정된 거리 3.20 km")
        compose.runOnIdle {
            detail =
                detail.copy(resultSummary = detail.resultSummary!!.copy(goal = detail.resultSummary!!.goal!!.copy(actual = null)))
        }
        compose.onNodeWithText("목표에 인정된 거리", substring = true).assertDoesNotExist()
        visible("목표 거리 5.00 km · 정보 없음")
    }

    @Test
    fun `JOURNEY_DETAIL 이전 규칙의 시간 목표 실패는 인정 시간과 총 시간을 구분해 보인다`() {
        val detail =
            journeyDetail(JourneyKind.HOLD).copy(
                durationAxis = DurationAxisDetail(movingMs = 1_200_000, maxContinuousMovingMs = 600_000, durationGoalAchieved = false),
                holdDistance = null,
                resultSummary =
                    RunResultSummary(
                        1_500_000,
                        300_000,
                        RunGoalProgress(true, 1_200_000.0, 600_000.0, false),
                        com.learnrun.core.domain.model.run.TrackingEndReason.USER,
                    ),
            )
        showDetail(detail)
        visible("목표 시간 20:00 · 미달")
        visible("목표에 인정된 시간 10:00")
        visible("멈춤·일시정지 5:00")
        visible("직접 러닝을 마쳤어요")
    }

    @Test
    fun `JOURNEY_LIST 최근 러닝은 여정·스테이지 줄을 두지 않고 무효 측정은 제목 옆 배지로만 알린다`() {
        val base = listItem(detailOf(fixture(RecordsScenario.DETAIL_EQUALS))).copy(isNewResult = false, notUploaded = false)
        val rows =
            listOf(
                base.copy(runId = Id(java.util.UUID(0, 31)), kind = RunKind.CHALLENGE, journeyKind = JourneyKind.EXTEND, stageNumber = 3),
                base.copy(runId = Id(java.util.UUID(0, 32)), kind = RunKind.MAINTENANCE, journeyKind = JourneyKind.REDUCE, stageNumber = 1),
                base.copy(
                    runId = Id(java.util.UUID(0, 33)),
                    kind = RunKind.ASSESSMENT,
                    journeyKind = null,
                    stageNumber = 2,
                    verdict = null,
                    assessment =
                        com.learnrun.core.domain.records.RecordAssessment(
                            type = com.learnrun.core.domain.model.stage.MeasurementType.FIRST,
                            valid = false,
                            invalidReason = "SHORT_MOVING_TIME",
                            ladderChoice = null,
                        ),
                ),
            )
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                RecordsListScreen(
                    RecordsListState(RecordsEntry(StageReadiness.READY)),
                    flowOf(PagingData.from(rows)).collectAsLazyPagingItems(),
                    {},
                )
            }
        }
        compose.onNodeWithTag("records_home").performScrollToNode(hasTestTag("record_${rows.last().runId}"))
        compose.onNodeWithText("스테이지", substring = true, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("무효", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("달린 시간", substring = true, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `LEGACY_JOURNEY 1_6_0 전 기록은 여정 종류 없이 지금 스테이지 문구를 그대로 보인다`() {
        val base = journeyDetail(JourneyKind.EXTEND)
        val legacy =
            base.copy(
                startConditions =
                    base.startConditions.copy(
                        journeyId = null,
                        journeyKind = null,
                        stageRuleVersion = null,
                        currentStageNumber = 4,
                        selectedStageNumber = 4,
                    ),
                fixedTimeDistance = null,
            )
        showDetail(legacy)
        visible("기록 도전 · 스테이지 4")
        visible("당시 현재 스테이지 4 · 선택 스테이지 4")
        compose.onNodeWithText("여정", substring = true).assertDoesNotExist()
        compose.onNodeWithText("안 거리", substring = true).assertDoesNotExist()
    }

    @Test
    fun `LEGACY_JOURNEY 최근 러닝의 1_6_0 전 기록도 스테이지 줄이 없다`() {
        val base = listItem(detailOf(fixture(RecordsScenario.DETAIL_EQUALS))).copy(isNewResult = false, notUploaded = false)
        val row = base.copy(runId = Id(java.util.UUID(0, 41)), kind = RunKind.MAINTENANCE, journeyKind = null, stageNumber = 4)
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                RecordsListScreen(
                    RecordsListState(RecordsEntry(StageReadiness.READY)),
                    flowOf(PagingData.from(listOf(row))).collectAsLazyPagingItems(),
                    {},
                )
            }
        }
        compose.onNodeWithTag("records_home").performScrollToNode(hasTestTag("record_${row.runId}"))
        compose.onNodeWithText("스테이지", substring = true, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `LEGACY_JOURNEY 고정 시간 안 거리 행이 없으면 총 거리나 평균 페이스로 추정한 값을 보이지 않는다`() {
        // 총 거리 6km·이동 32분 기록이라도 행이 없으면(고정 시간 미달·계산 중) km 값을 만들지 않는다.
        val detail =
            journeyDetail(
                JourneyKind.EXTEND,
                fixed = FixedTimeDistanceState.Incomplete,
            ).copy(distanceMeters = 6_000.0, movingMs = 1_920_000)
        showDetail(detail)
        visible("30분 안 거리 · 고정 시간 미달")
        compose.onNodeWithText("30분 안에", substring = true).assertDoesNotExist()
        compose.onNodeWithText("5.6km", substring = true).assertDoesNotExist()
    }

    private fun journeyDetail(
        kind: JourneyKind,
        fixed: FixedTimeDistanceState? = null,
        hold: HoldDistanceDetail? = null,
    ): RecordDetail {
        val base = detailOf(fixture(RecordsScenario.DETAIL_EQUALS))
        val axis = if (kind == JourneyKind.REDUCE || hold != null) Axis.DISTANCE else Axis.DURATION
        return base.copy(
            kind = RunKind.CHALLENGE,
            startConditions =
                base.startConditions.copy(
                    axis = axis,
                    journeyId = Id(java.util.UUID.fromString("7d0c6b2a-3f1e-4a5b-9c8d-1e2f3a4b5c6d")),
                    journeyKind = kind,
                    stageRuleVersion = "stage-2.0.0",
                    currentStageNumber = 2,
                    selectedStageNumber = 3,
                    challengeStageNumber = null,
                ),
            goalSnapshot =
                base.goalSnapshot.copy(
                    goal =
                        if (axis == Axis.DURATION) {
                            Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 4_600.0)
                        } else {
                            Goal(Axis.DISTANCE, distanceMeters = 5_000.0)
                        },
                ),
            durationAxis = if (axis == Axis.DURATION) base.durationAxis ?: DurationAxisDetail(1_800_000, 1_800_000, true) else null,
            targetDistance = null,
            fixedTimeDistance = fixed,
            holdDistance = hold,
            resultSummary =
                RunResultSummary(
                    base.elapsedMs ?: 0,
                    null,
                    RunGoalProgress(
                        axis == Axis.DURATION,
                        if (axis == Axis.DURATION) 1_800_000.0 else 5_000.0,
                        if (axis == Axis.DURATION) 1_800_000.0 else hold?.maxContinuousDistanceMeters,
                        null,
                    ),
                    null,
                ),
        )
    }
}
