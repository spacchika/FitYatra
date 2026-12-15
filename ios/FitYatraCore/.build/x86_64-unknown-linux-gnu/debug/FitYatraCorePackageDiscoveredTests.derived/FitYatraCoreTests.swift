import XCTest
@testable import FitYatraCoreTests

fileprivate extension AdjustmentTests {
    @available(*, deprecated, message: "Not actually deprecated. Marked as deprecated to allow inclusion of deprecated tests (which test deprecated functionality) without warnings")
    static nonisolated(unsafe) let __allTests__AdjustmentTests = [
        ("testAdjustmentJsonRoundTripsAndMatchesAndroidKeys", testAdjustmentJsonRoundTripsAndMatchesAndroidKeys),
        ("testAiSuggestionIsUsedWhenAvailable", asyncTest(testAiSuggestionIsUsedWhenAvailable)),
        ("testMorningFlowChangesTodayOnly", asyncTest(testMorningFlowChangesTodayOnly)),
        ("testNoDataLeavesPlanAlone", testNoDataLeavesPlanAlone),
        ("testOfflineRulesFollowTheLevel", testOfflineRulesFollowTheLevel),
        ("testParsesAiReplyAndNeverRaisesTargets", testParsesAiReplyAndNeverRaisesTargets),
        ("testRecoveryModeSkipsExercises", testRecoveryModeSkipsExercises),
        ("testUnreadableReplyReturnsNil", testUnreadableReplyReturnsNil)
    ]
}

fileprivate extension AppDataTests {
    @available(*, deprecated, message: "Not actually deprecated. Marked as deprecated to allow inclusion of deprecated tests (which test deprecated functionality) without warnings")
    static nonisolated(unsafe) let __allTests__AppDataTests = [
        ("testBackupRoundTripAndAndroidCompatibility", testBackupRoundTripAndAndroidCompatibility),
        ("testDeletePlanCascades", testDeletePlanCascades),
        ("testMovePlanExercise", testMovePlanExercise),
        ("testRejectsOtherFiles", testRejectsOtherFiles),
        ("testWorkoutFlowAndProgression", testWorkoutFlowAndProgression)
    ]
}

fileprivate extension CoachTests {
    @available(*, deprecated, message: "Not actually deprecated. Marked as deprecated to allow inclusion of deprecated tests (which test deprecated functionality) without warnings")
    static nonisolated(unsafe) let __allTests__CoachTests = [
        ("testAnthropicRequestAndResponse", testAnthropicRequestAndResponse),
        ("testCoachRunOffline", asyncTest(testCoachRunOffline)),
        ("testContextIncludesKeyFacts", testContextIncludesKeyFacts),
        ("testOfflineCoachProducesAdvice", testOfflineCoachProducesAdvice)
    ]
}

fileprivate extension FormAnalyzerTests {
    @available(*, deprecated, message: "Not actually deprecated. Marked as deprecated to allow inclusion of deprecated tests (which test deprecated functionality) without warnings")
    static nonisolated(unsafe) let __allTests__FormAnalyzerTests = [
        ("testAngleMath", testAngleMath),
        ("testCountsDeepSquatsWithoutIssues", testCountsDeepSquatsWithoutIssues),
        ("testExerciseMapping", testExerciseMapping),
        ("testFlagsForwardLean", testFlagsForwardLean),
        ("testFlagsShallowSquats", testFlagsShallowSquats),
        ("testIssueRoundTrip", testIssueRoundTrip),
        ("testNoRepsWhenBodyOutOfFrame", testNoRepsWhenBodyOutOfFrame),
        ("testPostureDetectsShoulderTilt", testPostureDetectsShoulderTilt)
    ]
}

fileprivate extension ProgramGeneratorTests {
    @available(*, deprecated, message: "Not actually deprecated. Marked as deprecated to allow inclusion of deprecated tests (which test deprecated functionality) without warnings")
    static nonisolated(unsafe) let __allTests__ProgramGeneratorTests = [
        ("testDaysAreFilledWithoutDuplicates", testDaysAreFilledWithoutDuplicates),
        ("testEveryGeneratedExerciseExistsInLibrary", testEveryGeneratedExerciseExistsInLibrary),
        ("testGoalChangesDose", testGoalChangesDose),
        ("testShortSessionsHaveFewerExercises", testShortSessionsHaveFewerExercises)
    ]
}

fileprivate extension ProgressionTests {
    @available(*, deprecated, message: "Not actually deprecated. Marked as deprecated to allow inclusion of deprecated tests (which test deprecated functionality) without warnings")
    static nonisolated(unsafe) let __allTests__ProgressionTests = [
        ("testAddsWeightWhenAllSetsHitTarget", testAddsWeightWhenAllSetsHitTarget),
        ("testBacksOffWhenRepsCollapse", testBacksOffWhenRepsCollapse),
        ("testBodyweightProgressesReps", testBodyweightProgressesReps),
        ("testDeloadEveryNthWeek", testDeloadEveryNthWeek),
        ("testEpley", testEpley),
        ("testFormatting", testFormatting),
        ("testHighEffortRepeatsWeight", testHighEffortRepeatsWeight),
        ("testHoldsWeightWhenRepsMissed", testHoldsWeightWhenRepsMissed),
        ("testLowerBodyJumpsMore", testLowerBodyJumpsMore),
        ("testScheduleRotatesDays", testScheduleRotatesDays)
    ]
}

fileprivate extension ReadinessTests {
    @available(*, deprecated, message: "Not actually deprecated. Marked as deprecated to allow inclusion of deprecated tests (which test deprecated functionality) without warnings")
    static nonisolated(unsafe) let __allTests__ReadinessTests = [
        ("testBadNightAndHeavyLoadMeansRecovery", testBadNightAndHeavyLoadMeansRecovery),
        ("testBands", testBands),
        ("testCheckInIsIncludedWhenLogged", testCheckInIsIncludedWhenLogged),
        ("testElevatedBreathingRateLowersScoreAndWarns", testElevatedBreathingRateLowersScoreAndWarns),
        ("testEpochDay", testEpochDay),
        ("testGoodNightMeansTrainAsPlanned", testGoodNightMeansTrainAsPlanned),
        ("testMissingMetricsAreSkippedNotCountedAsZero", testMissingMetricsAreSkippedNotCountedAsZero),
        ("testNoCoreDataGivesNoScore", testNoCoreDataGivesNoScore),
        ("testReadsAndroidDetailsJson", testReadsAndroidDetailsJson),
        ("testScoreStaysBetweenOneAndTen", testScoreStaysBetweenOneAndTen),
        ("testStoredResultRoundTrips", testStoredResultRoundTrips),
        ("testTiming", testTiming)
    ]
}
@available(*, deprecated, message: "Not actually deprecated. Marked as deprecated to allow inclusion of deprecated tests (which test deprecated functionality) without warnings")
func __FitYatraCoreTests__allTests() -> [XCTestCaseEntry] {
    return [
        testCase(AdjustmentTests.__allTests__AdjustmentTests),
        testCase(AppDataTests.__allTests__AppDataTests),
        testCase(CoachTests.__allTests__CoachTests),
        testCase(FormAnalyzerTests.__allTests__FormAnalyzerTests),
        testCase(ProgramGeneratorTests.__allTests__ProgramGeneratorTests),
        testCase(ProgressionTests.__allTests__ProgressionTests),
        testCase(ReadinessTests.__allTests__ReadinessTests)
    ]
}