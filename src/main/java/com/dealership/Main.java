package com.dealership;

import com.dealership.model.Car;
import com.dealership.model.CarRecommendation;
import com.dealership.model.BodyStyle;
import com.dealership.model.Drivetrain;
//import com.dealership.model.Transmission;
import com.dealership.model.VehicleCondition;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import com.dealership.policy.DealershipPolicy;
import com.dealership.config.CatalogueInfo;
import com.dealership.config.DatabaseConfig;
import com.dealership.config.DatabaseMigrations;
import com.dealership.explanation.ScoreText;
import com.dealership.repository.CarRepository;
import com.dealership.repository.ExcludedMakesCarRepository;
import com.dealership.repository.InMemoryCarRepository;
import com.dealership.repository.JdbcCarRepository;
import com.dealership.scoring.CriterionScore;
import com.dealership.scoring.ScoreBreakdown;
import com.dealership.service.RecommendationEngine;
import com.dealership.service.RecommendationResult;
import com.dealership.model.Exclusion;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

public class Main {

    /**
     * Runs the demo on the in-memory cars, or on PostgreSQL when REPOSITORY_TYPE=jdbc (the same variable
     * the Spring app reads). The database is the demo fixtures, car_dealership_demo, unless DB_URL names another
     * (see DatabaseConfig); it must be migrated and its catalogue kind set.
     */
    public static void main(String[] args) {
        boolean useDatabase = "jdbc".equalsIgnoreCase(System.getenv("REPOSITORY_TYPE"));
        if (!useDatabase) {
            run(new InMemoryCarRepository(), "in-memory (db/cars.csv)");
            return;
        }
        DatabaseConfig database = DatabaseConfig.demo();
        try {
            new DatabaseMigrations(database.getDataSource()).requireUpToDate();   // checks only; never migrates
            CatalogueInfo.Kind kind = CatalogueInfo.require(database.getDataSource(), "reading the catalogue",
                    CatalogueInfo.Kind.values());
            run(new JdbcCarRepository(database.getDataSource()), "PostgreSQL (" + kind + " catalogue)");
        } finally {
            database.close();                  // shuts down the connection pool so the program can exit
        }
    }

    private static void run(CarRepository source, String sourceName) {
        RecommendationEngine engine = new RecommendationEngine(
                new ExcludedMakesCarRepository(source, DealershipPolicy.EXCLUDED_MAKES));

        System.out.println("Data source: " + sourceName);
        System.out.println(DealershipPolicy.EXCLUDED_MAKES_MESSAGE);

        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(40000))
                .vehicleTypes(Set.of(BodyStyle.SEDAN, BodyStyle.SUV, BodyStyle.HATCHBACK))
                .requiredMinMpg(25)
                .minPassengers(4)
                .condition(VehicleCondition.EITHER)
                .preferredDrivetrains(Set.of(Drivetrain.FWD, Drivetrain.AWD))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        RecommendationResult result = engine.recommendWithExclusions(prefs);
        List<CarRecommendation> recommendations = result.recommendations();

        System.out.println("=== Car Dealership Recommendations ===");
        System.out.printf("Found %d matching vehicles%n%n", recommendations.size());

        for (CarRecommendation rec : recommendations) {
            Car car = rec.getCar();
            System.out.printf("#%d  %s %s %s %s  (%s)%n",
                    rec.getRank(),
                    car.getYear(),
                    car.getMake(),
                    car.getModel(),
                    car.getTrim(),
                    matchText(rec));

            System.out.printf("    Body: %s | MSRP: $%,.0f | Used: $%,.0f%n",
                    car.getBodyStyle(), 
                    car.getMsrp(), 
                    car.getUsedMarketValue());

            System.out.printf("    HP: %d | MPG: %s | Reliability: %s%n",
                    car.getHorsepower(),
                    car.getMpgAverage() == null ? "not assessed" : car.getMpgAverage(),
                    scoreText(car.getReliabilityScore()));
                    
            System.out.printf("    Drivetrain: %s | %d-cyl | %s | Aftermarket: %s%n",
                    car.getDrivetrain(),
                    car.getEngineCylinders(),
                    car.getTransmission(),
                    scoreText(car.getAftermarketSupport()));

            System.out.println("    Score breakdown (sub-score x weight = points):");
            for (CriterionScore score : rec.getBreakdown().criteria()) {
                if (score.isAssessed()) {
                    System.out.printf("      %-24s %5.1f x %.3f = %5.1f%n",
                            score.criterion(), score.subScore(), score.weight(), score.contribution());
                } else {
                    // Not a sub-score of 0: nothing is demonstrated yet, and the best case is shown separately.
                    System.out.printf("      %-24s %s x %.3f = %5.1f demonstrated (best case %.1f)%n",
                            score.criterion(), score.assessment() == CriterionScore.Assessment.NOT_ASSESSED
                                    ? "not assessed" : "partly assessed",
                            score.weight(), score.contribution(), score.potentialContribution());
                }
            }

            for (String strength : rec.getExplanation().strengths()) {
                System.out.println("    + " + strength);
            }
            for (String drawback : rec.getExplanation().drawbacks()) {
                System.out.println("    - " + drawback);
            }
            for (String note : rec.getExplanation().notes()) {
                System.out.println("    * " + note);
            }
            System.out.println();
        }

        // Cars left out for a stated reason (none in the demo fixtures): printed only when there are some.
        if (!result.exclusions().isEmpty()) {
            System.out.printf("Excluded with a reason: %d%n", result.exclusions().size());
            for (Exclusion exclusion : result.exclusions()) {
                System.out.printf("  %s %s %s %s: %s%n", exclusion.year(), exclusion.make(), exclusion.model(),
                        exclusion.trim(), exclusion.message());
            }
        }
    }

    /** "88/100", or "not assessed" for a human-reviewed score that doesn't exist yet. */
    /** "77.1% match" when everything is assessed; otherwise the demonstrated and best-case match and coverage. */
    private static String matchText(CarRecommendation rec) {
        ScoreBreakdown breakdown = rec.getBreakdown();
        if (breakdown.isComplete()) {
            return String.format("%.1f%% match", breakdown.total());
        }
        return String.format("%.1f%% demonstrated match, best case %.1f%%, %.1f%% of priorities assessed",
                breakdown.total(), breakdown.potential(), breakdown.coverage());
    }

    private static String scoreText(BigDecimal score) {
        return score == null ? "not assessed" : ScoreText.of(score) + "/100";
    }
}
