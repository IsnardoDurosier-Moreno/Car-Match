package com.dealership.scoring;

import com.dealership.explanation.Explanation;
import com.dealership.filter.CarFilter;
import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.CarRecommendation;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import com.dealership.model.VehicleCondition;
import com.dealership.policy.DealershipPolicy;
import com.dealership.preference.Criterion;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import com.dealership.repository.CarSeedData;
import com.dealership.repository.ExcludedMakesCarRepository;
import com.dealership.repository.InMemoryCarRepository;
import com.dealership.service.RecommendationEngine;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Golden scores: every fixture car's full score breakdown, and the engine's ranked results with their explanations,
 * under a fixed set of preference profiles, compared line by line with a file captured from the code before the
 * fuel-economy change (PR A). Numbers are written with {@link Double#toString}, so "identical" means bit for bit.
 * <p>
 * The file is regenerated only on purpose: {@code mvn -q -B clean test -Dtest=GoldenScoresTest -Dgolden.write=true}.
 * <p>
 * One documented exception (PR A, owner-approved): the Tesla fixture {@value #TESLA}. Its 132/132 "MPG" was MPGe, so
 * since V5 its MPG is empty (not assessed) and its fuel-economy score changed by design. Its score lines are left out
 * of the comparison here; what it scores now is checked in FuelEconomyScoringTest. Its result lines are unaffected:
 * the dealership policy never recommends it.
 */
class GoldenScoresTest {

    private static final int YEAR = 2026;
    static final Path GOLDEN = Path.of("src", "test", "resources", "golden", "score-baseline.txt");
    static final String TESLA = "c039";

    @Test
    void scoresAndResultsMatchTheBaseline() throws IOException {
        List<String> actual = render();
        if (Boolean.getBoolean("golden.write")) {
            Files.createDirectories(GOLDEN.getParent());
            Files.write(GOLDEN, actual, StandardCharsets.UTF_8);
        }
        assertTrue(Files.exists(GOLDEN), "missing " + GOLDEN + "; generate it with -Dgolden.write=true");
        List<String> expected = withoutTeslaScores(Files.readAllLines(GOLDEN, StandardCharsets.UTF_8));
        actual = withoutTeslaScores(actual);
        for (int i = 0; i < Math.min(expected.size(), actual.size()); i++) {
            assertEquals(expected.get(i), actual.get(i), "line " + (i + 1) + " of " + GOLDEN);
        }
        assertEquals(expected.size(), actual.size(), "line count of " + GOLDEN);
    }

    private static List<String> withoutTeslaScores(List<String> lines) {
        return lines.stream().filter(line -> !(line.startsWith("score|") && line.split("\\|")[2].equals(TESLA)))
                .toList();
    }

    static List<String> render() {
        List<Car> cars = CarSeedData.createSeedCars();
        RecommendationScorer scorer = new RecommendationScorer(YEAR);
        RecommendationEngine engine = new RecommendationEngine(
                new ExcludedMakesCarRepository(new InMemoryCarRepository(cars), DealershipPolicy.EXCLUDED_MAKES),
                new CarFilter(YEAR), scorer);

        List<String> lines = new ArrayList<>();
        for (Map.Entry<String, UserPreferences> profile : profiles().entrySet()) {
            String name = profile.getKey();
            UserPreferences prefs = profile.getValue();
            // Every car, filtered or not, so a change in any criterion shows up.
            for (Car car : cars) {
                ScoreBreakdown breakdown = scorer.scoreWithBreakdown(car, prefs);
                StringBuilder line = new StringBuilder("score|").append(name).append('|').append(car.getId());
                for (CriterionScore score : breakdown.criteria()) {
                    line.append('|').append(score.criterion()).append(' ').append(score.assessment())
                            .append(" w=").append(score.weight())
                            .append(" d=").append(score.demonstratedSubScore())
                            .append(" p=").append(score.potentialSubScore());
                }
                line.append("|total=").append(breakdown.unroundedTotal())
                        .append("|potential=").append(breakdown.unroundedPotential())
                        .append("|coverage=").append(breakdown.coverage());
                lines.add(line.toString());
            }
            // The engine's results: filter, policy, ranking and explanations.
            for (CarRecommendation rec : engine.recommend(prefs)) {
                Explanation e = rec.getExplanation();
                lines.add("result|" + name + "|" + rec.getRank() + "|" + rec.getCar().getId()
                        + "|match=" + rec.getMatchPercentage()
                        + "|strengths=" + e.strengths() + "|drawbacks=" + e.drawbacks() + "|notes=" + e.notes());
            }
        }
        return lines;
    }

    /** Fixed profiles covering every criterion, both MPG paths (preferred and required) and every use case. */
    private static Map<String, UserPreferences> profiles() {
        Map<String, UserPreferences> p = new LinkedHashMap<>();
        p.put("balanced", base()
                .importance(Criterion.BUDGET, 5).importance(Criterion.FUEL_ECONOMY, 5)
                .importance(Criterion.PERFORMANCE, 5).importance(Criterion.DRIVETRAIN_TRANSMISSION, 5)
                .importance(Criterion.USE_CASE, 5).importance(Criterion.RELIABILITY, 5)
                .importance(Criterion.AFTERMARKET, 5)
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING).build());
        p.put("fuel-no-preference", base()
                .importance(Criterion.FUEL_ECONOMY, 10).importance(Criterion.BUDGET, 3)
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING).build());
        p.put("fuel-preferred-30", base()
                .importance(Criterion.FUEL_ECONOMY, 10).importance(Criterion.RELIABILITY, 4)
                .preferredMinMpg(30).primaryUseCase(VehicleUseCase.STORAGE).build());
        p.put("fuel-required-25-preferred-35", base()
                .importance(Criterion.FUEL_ECONOMY, 8).importance(Criterion.BUDGET, 4)
                .requiredMinMpg(25).preferredMinMpg(35)
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING).build());
        p.put("commuter", base()
                .importance(Criterion.USE_CASE, 10).importance(Criterion.FUEL_ECONOMY, 2)
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .vehicleTypes(Set.of(BodyStyle.SEDAN, BodyStyle.HATCHBACK, BodyStyle.CROSSOVER)).build());
        p.put("project", base()
                .importance(Criterion.USE_CASE, 8).importance(Criterion.AFTERMARKET, 8)
                .importance(Criterion.BUDGET, 4)
                .primaryUseCase(VehicleUseCase.PROJECT).secondaryUseCases(Set.of(VehicleUseCase.SHOW_CAR))
                .preferredDrivetrains(Set.of(Drivetrain.RWD)).build());
        p.put("track-race", base()
                .importance(Criterion.PERFORMANCE, 10).importance(Criterion.DRIVETRAIN_TRANSMISSION, 6)
                .importance(Criterion.USE_CASE, 6)
                .primaryUseCase(VehicleUseCase.TRACK).secondaryUseCases(Set.of(VehicleUseCase.RACE))
                .preferredMinHorsepower(300).preferredMaxHorsepower(500)
                .preferredTransmissions(Set.of(Transmission.MANUAL)).build());
        p.put("utility", base()
                .importance(Criterion.USE_CASE, 9).importance(Criterion.RELIABILITY, 7)
                .importance(Criterion.FUEL_ECONOMY, 3)
                .primaryUseCase(VehicleUseCase.TOWING)
                .secondaryUseCases(Set.of(VehicleUseCase.HAULING))
                .requiredDrivetrains(Set.of(Drivetrain.FOUR_WD, Drivetrain.AWD)).minPassengers(4).build());
        p.put("used-cars-budget", base()
                .importance(Criterion.BUDGET, 10).importance(Criterion.FUEL_ECONOMY, 4)
                .condition(VehicleCondition.USED)
                .preferredBudgetMin(BigDecimal.valueOf(30000)).requiredMinMpg(20)
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING).build());
        return p;
    }

    private static UserPreferences.Builder base() {
        return UserPreferences.builder().budgetMax(BigDecimal.valueOf(80000));
    }
}
