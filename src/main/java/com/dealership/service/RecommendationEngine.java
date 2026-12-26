package com.dealership.service;

import com.dealership.filter.CarFilter;
import com.dealership.model.Car;
import com.dealership.model.CarRecommendation;
import com.dealership.preference.UserPreferences;
import com.dealership.repository.CarRepository;
import com.dealership.scoring.RecommendationScorer;
import com.dealership.scoring.ScoreBreakdown;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class RecommendationEngine {

    private final CarRepository repository;
    private final CarFilter filter;
    private final RecommendationScorer scorer;

    public RecommendationEngine(CarRepository repository) {
        this(repository, new CarFilter(), new RecommendationScorer());
    }

    public RecommendationEngine(CarRepository repository, CarFilter filter, RecommendationScorer scorer) {
        this.repository = repository;
        this.filter = filter;
        this.scorer = scorer;
    }

    public List<CarRecommendation> recommend(UserPreferences prefs) {
        List<ScoredCar> scored = repository.findAll().stream()
                .filter(car -> filter.passes(car, prefs))
                .map(car -> new ScoredCar(car, scorer.scoreWithBreakdown(car, prefs)))
                .sorted(Comparator.comparing(ScoredCar::matchPercentage).reversed())
                .toList();

        List<CarRecommendation> results = new ArrayList<>();
        for (int i = 0; i < scored.size(); i++) {
            ScoredCar entry = scored.get(i);
            results.add(new CarRecommendation(entry.car(), entry.breakdown(), i + 1));
        }
        return results;
    }

    private record ScoredCar(Car car, ScoreBreakdown breakdown) {
        double matchPercentage() {
            return breakdown.total();
        }
    }
}
