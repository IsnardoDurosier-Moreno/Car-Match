package com.dealership.api;

import com.dealership.api.dto.RecommendationRequest;
import com.dealership.api.dto.RecommendationResponse;
import com.dealership.preference.UserPreferences;
import com.dealership.repository.CarRepository;
import com.dealership.service.RecommendationEngine;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;


@RestController
@RequestMapping("/api")
public class RecommendationController {

    private final RecommendationEngine engine;
    private final CarRepository repository;

    public RecommendationController(RecommendationEngine engine, CarRepository repository) {
        this.engine = engine;
        this.repository = repository;
    }

    @PostMapping("/recommendations")
    public ResponseEntity<RecommendationResponse> recommend(@Valid @RequestBody RecommendationRequest request) {
        UserPreferences prefs = toUserPreferences(request);
        return ResponseEntity.ok(RecommendationResponse.from(engine.recommendWithExclusions(prefs), prefs));
    }

    @GetMapping("/cars/{id}")
    public ResponseEntity<RecommendationResponse.CarDto> getCar(@PathVariable("id") String id) {
        return repository.findById(id)
                .map(car -> ResponseEntity.ok(RecommendationResponse.CarDto.from(car)))
                .orElse(ResponseEntity.notFound().build());
    }

    /** Every field, under the same name (the request uses the engine's names). */
    private UserPreferences toUserPreferences(RecommendationRequest request) {
        UserPreferences.Builder builder = UserPreferences.builder()
                .budgetMax(request.getBudgetMax())
                .requiredBudgetMin(request.getRequiredBudgetMin())
                .preferredBudgetMin(request.getPreferredBudgetMin())
                .vehicleTypes(request.getVehicleTypes())
                .minPassengers(request.getMinPassengers())
                .condition(request.getCondition())
                .requiredDrivetrains(request.getRequiredDrivetrains())
                .preferredDrivetrains(request.getPreferredDrivetrains())
                .requiredTransmissions(request.getRequiredTransmissions())
                .preferredTransmissions(request.getPreferredTransmissions())
                .requiredMinMpg(request.getRequiredMinMpg())
                .preferredMinMpg(request.getPreferredMinMpg())
                .requiredMinHorsepower(request.getRequiredMinHorsepower())
                .requiredMaxHorsepower(request.getRequiredMaxHorsepower())
                .preferredMinHorsepower(request.getPreferredMinHorsepower())
                .preferredMaxHorsepower(request.getPreferredMaxHorsepower())
                .primaryUseCase(request.getPrimaryUseCase())
                .secondaryUseCases(request.getSecondaryUseCases());
        if (request.getImportance() != null) {
            // Null ratings were refused by @Valid; out-of-range ones are reported by build() with every other problem.
            request.getImportance().forEach(builder::importance);
        }
        return builder.build();
    }
}
