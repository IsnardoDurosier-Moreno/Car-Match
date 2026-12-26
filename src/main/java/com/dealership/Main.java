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
import com.dealership.repository.ExcludedMakesCarRepository;
import com.dealership.repository.InMemoryCarRepository;
import com.dealership.scoring.CriterionScore;
import com.dealership.service.RecommendationEngine;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

public class Main {

    public static void main(String[] args) {
        RecommendationEngine engine = new RecommendationEngine(
                new ExcludedMakesCarRepository(new InMemoryCarRepository(), DealershipPolicy.EXCLUDED_MAKES));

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

        List<CarRecommendation> recommendations = engine.recommend(prefs);

        System.out.println("=== Car Dealership Recommendations ===");
        System.out.printf("Found %d matching vehicles%n%n", recommendations.size());

        for (CarRecommendation rec : recommendations) {
            Car car = rec.getCar();
            System.out.printf("#%d  %s %s %s %s  (%.1f%% match)%n",
                    rec.getRank(),
                    car.getYear(),
                    car.getMake(),
                    car.getModel(),
                    car.getTrim(), 
                    rec.getMatchPercentage());

            System.out.printf("    Body: %s | MSRP: $%,.0f | Used: $%,.0f%n",
                    car.getBodyStyle(), 
                    car.getMsrp(), 
                    car.getUsedMarketValue());

            System.out.printf("    HP: %d | MPG: %d | Reliability: %d/100%n",
                    car.getHorsepower(), 
                    car.getMpgCombined(), 
                    car.getReliabilityScore());
                    
            System.out.printf("    Drivetrain: %s | %d-cyl | %s | Aftermarket: %d/100%n",
                    car.getDrivetrain(),
                    car.getEngineCylinders(),
                    car.getTransmission(),
                    car.getAftermarketSupport());

            System.out.println("    Score breakdown (sub-score x weight = points):");
            for (CriterionScore score : rec.getBreakdown().criteria()) {
                System.out.printf("      %-24s %5.1f x %.3f = %5.1f%n",
                        score.criterion(),
                        score.subScore(),
                        score.weight(),
                        score.contribution());
            }

            for (String strength : rec.getExplanation().strengths()) {
                System.out.println("    + " + strength);
            }
            for (String drawback : rec.getExplanation().drawbacks()) {
                System.out.println("    - " + drawback);
            }
            System.out.println();
        }
    }
}
