package com.dealership.service;

import com.dealership.explanation.Explanation;
import com.dealership.explanation.RecommendationExplainer;
import com.dealership.filter.CarFilter;
import com.dealership.model.Car;
import com.dealership.model.CarRecommendation;
import com.dealership.model.Exclusion;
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
    private final RecommendationExplainer explainer;

    public RecommendationEngine(CarRepository repository) {
        this(repository, new CarFilter(), new RecommendationScorer());
    }

    /** The explainer uses the scorer's year, so stated prices match scored prices. */
    public RecommendationEngine(CarRepository repository, CarFilter filter, RecommendationScorer scorer) {
        this(repository, filter, scorer, new RecommendationExplainer(scorer.currentYear()));
    }

    public RecommendationEngine(CarRepository repository, CarFilter filter, RecommendationScorer scorer,
                                RecommendationExplainer explainer) {
        this.repository = repository;
        this.filter = filter;
        this.scorer = scorer;
        this.explainer = explainer;
    }

    /**
     * The recommendations and the cars excluded with a reason. A car is reported as excluded when the user requires a
     * minimum MPG and the car meets every other requirement but has no verified gasoline MPG: unknown MPG never
     * qualifies, and is never treated as 0 or estimated (owner, 2026-12-28).
     */
    public RecommendationResult recommendWithExclusions(UserPreferences prefs) {
        List<CarRecommendation> recommendations = recommend(prefs);
        List<Exclusion> exclusions = prefs.getRequiredMinMpg() == null ? List.of()
                : repository.findUnverifiedMpg(prefs, filter.currentYear()).stream()
                        .filter(car -> filter.excludedForUnverifiedMpg(car, prefs))   // the same safety net
                        .map(car -> Exclusion.unverifiedMpg(car, prefs.getRequiredMinMpg()))
                        .toList();
        return new RecommendationResult(recommendations, exclusions);
    }

    public List<CarRecommendation> recommend(UserPreferences prefs) {
        // The repository applies the hard requirements (in SQL for the database). The filter runs once more
        // as a cheap safety net: if a repository ever returned a car that fails a requirement, it is dropped.
        List<ScoredCar> scored = repository.findMatching(prefs, filter.currentYear()).stream()
                .filter(car -> filter.passes(car, prefs))
                .map(car -> new ScoredCar(car, scorer.scoreWithBreakdown(car, prefs)))
                .sorted(Comparator.comparing(ScoredCar::matchPercentage).reversed())
                .toList();

        List<CarRecommendation> results = new ArrayList<>();
        for (int i = 0; i < scored.size(); i++) {
            ScoredCar entry = scored.get(i);
            Explanation explanation = explainer.explain(entry.car(), prefs, entry.breakdown());
            results.add(new CarRecommendation(entry.car(), entry.breakdown(), explanation, i + 1));
        }
        return results;
    }

    private record ScoredCar(Car car, ScoreBreakdown breakdown) {
        double matchPercentage() {
            return breakdown.total();
        }
    }
}
