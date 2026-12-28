package com.dealership.etl;

import com.dealership.config.DatabaseConfig;
import com.dealership.config.DatabaseMigrations;

/**
 * Publishes one approved assessment (see AssessmentPublisher and sql/record_assessment.sql) in the real catalogue,
 * car_dealership, unless DB_URL names another (see DatabaseConfig):
 * <pre>
 * mvn -q compile exec:java -Dexec.mainClass=com.dealership.etl.PublishAssessmentMain -Dexec.args="12"
 * </pre>
 */
public final class PublishAssessmentMain {

    private PublishAssessmentMain() {
    }

    public static void main(String[] args) {
        if (args.length != 1 || !args[0].matches("\\d+")) {
            System.err.println("Usage: PublishAssessmentMain <assessment id>");
            System.exit(2);
        }
        DatabaseConfig database = new DatabaseConfig();
        try {
            new DatabaseMigrations(database.getDataSource()).requireUpToDate();   // checks only; never migrates
            AssessmentPublisher.Published p = new AssessmentPublisher(database.getDataSource())
                    .publish(Integer.parseInt(args[0]));
            System.out.printf("Published assessment %d: %s = %d for %d configuration(s); superseded %s%n",
                    p.assessmentId(), p.dimension(), p.finalScore(), p.configurationsUpdated(), p.superseded());
        } catch (IllegalStateException e) {
            System.err.println("Not published: " + e.getMessage());
            System.exit(1);
        } finally {
            database.close();
        }
    }
}
