package com.dealership.api.dto;

import com.dealership.model.BodyStyle;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import com.dealership.model.VehicleCondition;
import com.dealership.preference.Criterion;
import com.dealership.preference.VehicleUseCase;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/**
 * The body of POST /api/recommendations. Field names are the engine's own ({@code UserPreferences}), so each says
 * whether it is a requirement (pass/fail: {@code required*}, budgetMax, vehicleTypes, minPassengers, condition) or a
 * preference (ranking only: {@code preferred*}, the use cases). Only the shape is checked here (@Valid); every rule is
 * in {@code UserPreferences.build()}. See API.md.
 */
public class RecommendationRequest {

    @NotNull
    @DecimalMin("0")
    private BigDecimal budgetMax;

    @DecimalMin("0")
    private BigDecimal requiredBudgetMin;

    @DecimalMin("0")
    private BigDecimal preferredBudgetMin;

    private Set<BodyStyle> vehicleTypes;
    private int minPassengers = 2;

    @NotNull
    private VehicleCondition condition = VehicleCondition.EITHER;

    private Set<Drivetrain> requiredDrivetrains;
    private Set<Drivetrain> preferredDrivetrains;
    private Set<Transmission> requiredTransmissions;
    private Set<Transmission> preferredTransmissions;

    private Integer requiredMinMpg;
    private Integer preferredMinMpg;

    private Integer requiredMinHorsepower;
    private Integer requiredMaxHorsepower;
    private Integer preferredMinHorsepower;
    private Integer preferredMaxHorsepower;

    @NotNull
    private VehicleUseCase primaryUseCase;

    private Set<VehicleUseCase> secondaryUseCases;

    /** 0 (don't care) to 10 for each criterion rated; criteria left out keep their default weight. */
    private Map<Criterion, @NotNull Integer> importance;

    public BigDecimal getBudgetMax() {
        return budgetMax;
    }

    public void setBudgetMax(BigDecimal budgetMax) {
        this.budgetMax = budgetMax;
    }

    public BigDecimal getRequiredBudgetMin() {
        return requiredBudgetMin;
    }

    public void setRequiredBudgetMin(BigDecimal requiredBudgetMin) {
        this.requiredBudgetMin = requiredBudgetMin;
    }

    public BigDecimal getPreferredBudgetMin() {
        return preferredBudgetMin;
    }

    public void setPreferredBudgetMin(BigDecimal preferredBudgetMin) {
        this.preferredBudgetMin = preferredBudgetMin;
    }

    public Set<BodyStyle> getVehicleTypes() {
        return vehicleTypes;
    }

    public void setVehicleTypes(Set<BodyStyle> vehicleTypes) {
        this.vehicleTypes = vehicleTypes;
    }

    public int getMinPassengers() {
        return minPassengers;
    }

    public void setMinPassengers(int minPassengers) {
        this.minPassengers = minPassengers;
    }

    public VehicleCondition getCondition() {
        return condition;
    }

    public void setCondition(VehicleCondition condition) {
        this.condition = condition;
    }

    public Set<Drivetrain> getRequiredDrivetrains() {
        return requiredDrivetrains;
    }

    public void setRequiredDrivetrains(Set<Drivetrain> requiredDrivetrains) {
        this.requiredDrivetrains = requiredDrivetrains;
    }

    public Set<Drivetrain> getPreferredDrivetrains() {
        return preferredDrivetrains;
    }

    public void setPreferredDrivetrains(Set<Drivetrain> preferredDrivetrains) {
        this.preferredDrivetrains = preferredDrivetrains;
    }

    public Set<Transmission> getRequiredTransmissions() {
        return requiredTransmissions;
    }

    public void setRequiredTransmissions(Set<Transmission> requiredTransmissions) {
        this.requiredTransmissions = requiredTransmissions;
    }

    public Set<Transmission> getPreferredTransmissions() {
        return preferredTransmissions;
    }

    public void setPreferredTransmissions(Set<Transmission> preferredTransmissions) {
        this.preferredTransmissions = preferredTransmissions;
    }

    public Integer getRequiredMinMpg() {
        return requiredMinMpg;
    }

    public void setRequiredMinMpg(Integer requiredMinMpg) {
        this.requiredMinMpg = requiredMinMpg;
    }

    public Integer getPreferredMinMpg() {
        return preferredMinMpg;
    }

    public void setPreferredMinMpg(Integer preferredMinMpg) {
        this.preferredMinMpg = preferredMinMpg;
    }

    public Integer getRequiredMinHorsepower() {
        return requiredMinHorsepower;
    }

    public void setRequiredMinHorsepower(Integer requiredMinHorsepower) {
        this.requiredMinHorsepower = requiredMinHorsepower;
    }

    public Integer getRequiredMaxHorsepower() {
        return requiredMaxHorsepower;
    }

    public void setRequiredMaxHorsepower(Integer requiredMaxHorsepower) {
        this.requiredMaxHorsepower = requiredMaxHorsepower;
    }

    public Integer getPreferredMinHorsepower() {
        return preferredMinHorsepower;
    }

    public void setPreferredMinHorsepower(Integer preferredMinHorsepower) {
        this.preferredMinHorsepower = preferredMinHorsepower;
    }

    public Integer getPreferredMaxHorsepower() {
        return preferredMaxHorsepower;
    }

    public void setPreferredMaxHorsepower(Integer preferredMaxHorsepower) {
        this.preferredMaxHorsepower = preferredMaxHorsepower;
    }

    public VehicleUseCase getPrimaryUseCase() {
        return primaryUseCase;
    }

    public void setPrimaryUseCase(VehicleUseCase primaryUseCase) {
        this.primaryUseCase = primaryUseCase;
    }

    public Set<VehicleUseCase> getSecondaryUseCases() {
        return secondaryUseCases;
    }

    public void setSecondaryUseCases(Set<VehicleUseCase> secondaryUseCases) {
        this.secondaryUseCases = secondaryUseCases;
    }

    public Map<Criterion, Integer> getImportance() {
        return importance;
    }

    public void setImportance(Map<Criterion, Integer> importance) {
        this.importance = importance;
    }
}
