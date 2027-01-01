package com.dealership.etl;

import com.dealership.config.DatabaseConfig;
import com.dealership.config.DatabaseMigrations;

import java.io.PrintStream;
import java.util.List;

/**
 * Publishes, withdraws or checks assessments (see AssessmentPublisher, sql/record_assessment.sql and
 * sql/decide_assessment.sql) in the real catalogue, car_dealership, unless DB_URL names another (see DatabaseConfig).
 * The owner's name is recorded with every status change (assessment_events).
 * <pre>
 * mvn -q compile exec:java -Dexec.mainClass=com.dealership.etl.PublishAssessmentMain -Dexec.args="publish 12 'owner name'"
 * mvn -q compile exec:java -Dexec.mainClass=com.dealership.etl.PublishAssessmentMain -Dexec.args="withdraw 12 'owner name' 'reason'"
 * mvn -q compile exec:java -Dexec.mainClass=com.dealership.etl.PublishAssessmentMain -Dexec.args="check"
 * </pre>
 * {@code check} prints two sections: problems (published scores that are wrong or unsupported) and assessments
 * waiting to publish (approved, not yet shown; listed, not errors).
 * Exit codes: 0 done (or no problems, whatever is waiting), 1 refused (or problems found), 2 usage.
 */
public final class PublishAssessmentMain {

    private static final String USAGE = "Usage: PublishAssessmentMain publish <id> <owner name>"
            + " | withdraw <id> <owner name> <reason> | check";

    private PublishAssessmentMain() {
    }

    public static void main(String[] args) {
        if (!validArgs(args)) {
            System.err.println(USAGE);
            System.exit(2);
        }
        DatabaseConfig database = new DatabaseConfig();
        int exit = 0;
        try {
            new DatabaseMigrations(database.getDataSource()).requireUpToDate();   // checks only; never migrates
            AssessmentPublisher publisher = new AssessmentPublisher(database.getDataSource());
            switch (args[0]) {
                case "publish" -> {
                    AssessmentPublisher.Published p = publisher.publish(Integer.parseInt(args[1]), args[2]);
                    System.out.printf("Published assessment %d: %s = %s for %d configuration(s); superseded %s%n",
                            p.assessmentId(), p.dimension(), p.finalScore().toPlainString(), p.configurationsUpdated(),
                            p.superseded());
                }
                case "withdraw" -> {
                    int cleared = publisher.withdraw(Integer.parseInt(args[1]), args[2], args[3]);
                    System.out.printf("Withdrew assessment %s; cleared %d configuration score(s)%n", args[1], cleared);
                }
                default -> {
                    exit = report(publisher.checkPublishedScores(), publisher.waitingToPublish(), System.out);
                }
            }
        } catch (IllegalStateException e) {
            System.err.println("Refused: " + e.getMessage());
            exit = 1;
        } finally {
            database.close();
        }
        System.exit(exit);
    }

    /** Prints the check's two sections; the exit code is 1 only when there are problems. */
    static int report(List<AssessmentPublisher.ScoreProblem> problems, List<AssessmentPublisher.Waiting> waiting,
                      PrintStream out) {
        if (problems.isEmpty()) {
            out.println("No problems: published scores match their assessments.");
        } else {
            out.println(problems.size() + " problem(s):");
            problems.forEach(p -> out.println("  " + p));
        }
        if (waiting.isEmpty()) {
            out.println("Nothing waiting to publish.");
        } else {
            out.println(waiting.size() + " waiting to publish (not errors):");
            waiting.forEach(w -> out.println("  " + w));
        }
        return problems.isEmpty() ? 0 : 1;
    }

    static boolean validArgs(String[] args) {
        if (args.length == 0) {
            return false;
        }
        return switch (args[0]) {
            case "publish" -> args.length == 3 && args[1].matches("\\d+") && !args[2].isBlank();
            case "withdraw" -> args.length == 4 && args[1].matches("\\d+") && !args[2].isBlank()
                    && !args[3].isBlank();
            case "check" -> args.length == 1;
            default -> false;
        };
    }
}
