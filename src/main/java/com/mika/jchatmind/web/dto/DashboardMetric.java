package com.mika.jchatmind.web.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;
import java.util.Objects;

/** Data contract only: no report reading, health probing, or evaluation arithmetic. */
public record DashboardMetric(Double value, Unit unit, Availability availability, String reason,
                               Long numerator, Long denominator, Long sampleCount, Source source) {
    public enum Unit { COUNT, DIMENSIONS, RATIO, MILLISECONDS }
    public enum Availability { AVAILABLE, NO_DATA, NOT_AVAILABLE, NOT_APPLICABLE }
    public enum SourceType { KNOWLEDGE_FILES, DATABASE, CONFIGURATION, HISTORICAL_REPORT }
    public record Source(SourceType type, String reference, String runId,
                         @JsonFormat(shape = JsonFormat.Shape.STRING) Instant measuredAt) {
        public Source {
            Objects.requireNonNull(type, "source type is required");
            if (reference == null || !reference.matches("[A-Za-z0-9][A-Za-z0-9._/-]{0,127}") || reference.contains("..")) {
                throw new IllegalArgumentException("a safe logical source reference is required, not an absolute path");
            }
        }
    }

    public DashboardMetric {
        Objects.requireNonNull(unit, "unit is required");
        Objects.requireNonNull(availability, "availability is required");
        Objects.requireNonNull(source, "source is required");
        if (numerator != null && numerator < 0 || denominator != null && denominator < 0
                || sampleCount != null && sampleCount < 0) {
            throw new IllegalArgumentException("counts must be non-negative");
        }
        if (numerator != null && denominator != null && numerator > denominator) {
            throw new IllegalArgumentException("numerator must not exceed denominator");
        }
        if (availability != Availability.AVAILABLE) {
            if (value != null || reason == null || reason.isBlank()) {
                throw new IllegalArgumentException("unavailable metrics require a null value and a reason");
            }
        } else {
            if (value == null || !Double.isFinite(value) || value < 0 || reason != null) {
                throw new IllegalArgumentException("available metrics require a finite non-negative value and no reason");
            }
            if (unit == Unit.RATIO && (value > 1 || numerator == null || denominator == null || denominator == 0
                    || Math.abs(value - (double) numerator / denominator) > 1e-12)) {
                throw new IllegalArgumentException("available ratios require consistent numerator/positive denominator");
            }
            if (unit == Unit.MILLISECONDS && (sampleCount == null || sampleCount == 0)) {
                throw new IllegalArgumentException("latency means require a positive contributing sample count");
            }
            if ((unit == Unit.COUNT || unit == Unit.DIMENSIONS) && value != Math.rint(value)
                    || unit == Unit.DIMENSIONS && value == 0) {
                throw new IllegalArgumentException("counts/dimensions must be integers; dimensions must be positive");
            }
        }
    }
}
