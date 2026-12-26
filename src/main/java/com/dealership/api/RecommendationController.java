package com.dealership.api;

import com.dealership.api.dto.RecommendationRequest;
import com.dealership.api.dto.RecommendationResponse;
//import com.dealership.model.Car;
import com.dealership.model.CarRecommendation;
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

import java.util.List;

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
        List<CarRecommendation> results = engine.recommend(prefs);
        return ResponseEntity.ok(RecommendationResponse.from(results));
    }

    @GetMapping("/cars/{id}")
    public ResponseEntity<RecommendationResponse.CarDto> getCar(@PathVariable("id") String id) {
        return repository.findById(id)
                .map(car -> ResponseEntity.ok(RecommendationResponse.CarDto.from(car)))
                .orElse(ResponseEntity.notFound().build());
    }

    private UserPreferences toUserPreferences(RecommendationRequest request) {
        return UserPreferences.builder()
                // JSON field names are unchanged; they map onto the existing behavior.
                // required/preferred variants not listed here are not exposed by the API yet (Stage 6).
                .preferredBudgetMin(request.getBudgetMin())
                .budgetMax(request.getBudgetMax())
                .vehicleTypes(request.getVehicleTypes())
                .requiredMinHorsepower(request.getMinHorsepower())
                .requiredMaxHorsepower(request.getMaxHorsepower())
                .requiredMinMpg(request.getMinMpg())
                .minPassengers(request.getMinPassengers())
                .condition(request.getCondition())
                .preferredDrivetrains(request.getPreferredDrivetrains())
                .preferredTransmissions(request.getPreferredTransmissions())
                .primaryUseCase(request.getPrimaryUseCase())
                .secondaryUseCases(request.getSecondaryUseCases())
                .build();
    }
}
