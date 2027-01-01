package com.dealership.etl;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The check's report: problems fail it (exit 1); assessments waiting to publish are listed and don't. */
class PublishAssessmentMainTest {

    private static final AssessmentPublisher.ScoreProblem PROBLEM =
            new AssessmentPublisher.ScoreProblem("c001", "RELIABILITY", "score 99, but assessment 5 says 82");
    private static final AssessmentPublisher.Waiting WAITING = new AssessmentPublisher.Waiting("c002", "AFTERMARKET",
            7, "assessment 7 is approved but not published here");

    private record Report(int exit, String text) {}

    private static Report report(List<AssessmentPublisher.ScoreProblem> problems,
                                 List<AssessmentPublisher.Waiting> waiting) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int exit = PublishAssessmentMain.report(problems, waiting, new PrintStream(bytes, true, StandardCharsets.UTF_8));
        return new Report(exit, bytes.toString(StandardCharsets.UTF_8).replace("\r\n", "\n"));
    }

    @Test
    void nothingToReportPasses() {
        assertEquals(new Report(0, "No problems: published scores match their assessments.\n"
                + "Nothing waiting to publish.\n"), report(List.of(), List.of()));
    }

    @Test
    void waitingAloneIsListedAndPasses() {
        assertEquals(new Report(0, "No problems: published scores match their assessments.\n"
                + "1 waiting to publish (not errors):\n"
                + "  c002 AFTERMARKET: assessment 7 is approved but not published here\n"),
                report(List.of(), List.of(WAITING)));
    }

    @Test
    void aProblemFails() {
        assertEquals(new Report(1, "1 problem(s):\n"
                + "  c001 RELIABILITY: score 99, but assessment 5 says 82\n"
                + "Nothing waiting to publish.\n"), report(List.of(PROBLEM), List.of()));
    }

    @Test
    void bothSectionsArePrintedAndProblemsStillFail() {
        assertEquals(new Report(1, "1 problem(s):\n"
                + "  c001 RELIABILITY: score 99, but assessment 5 says 82\n"
                + "1 waiting to publish (not errors):\n"
                + "  c002 AFTERMARKET: assessment 7 is approved but not published here\n"),
                report(List.of(PROBLEM), List.of(WAITING)));
    }
}
