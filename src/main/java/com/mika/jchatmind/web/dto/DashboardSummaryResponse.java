package com.mika.jchatmind.web.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;
import java.util.Objects;

import static com.mika.jchatmind.web.dto.DashboardMetric.*;

/** Each historical metric carries its own source/run; groups do not imply a shared experiment. */
public record DashboardSummaryResponse(String requestId, @JsonFormat(shape = JsonFormat.Shape.STRING) Instant observedAt,
                                       KnowledgeBase knowledgeBase, Evaluation evaluation, Performance performance) {
    public record KnowledgeBase(DashboardMetric documentCount, DashboardMetric indexedDocumentCount,
                                DashboardMetric chunkCount, DashboardMetric embeddingDimensions) {
        public KnowledgeBase {
            require(documentCount, Unit.COUNT, SourceType.KNOWLEDGE_FILES);
            require(indexedDocumentCount, Unit.COUNT, SourceType.DATABASE);
            require(chunkCount, Unit.COUNT, SourceType.DATABASE);
            require(embeddingDimensions, Unit.DIMENSIONS, SourceType.DATABASE);
        }
    }
    public record Evaluation(DashboardMetric toolExactMatch, DashboardMetric requiredFactMatch,
                             DashboardMetric currencyCompliance, DashboardMetric overallPassRate) {
        public Evaluation {
            for (var metric : new DashboardMetric[]{toolExactMatch, requiredFactMatch, currencyCompliance, overallPassRate})
                require(metric, Unit.RATIO, SourceType.HISTORICAL_REPORT);
        }
    }
    public record Performance(DashboardMetric retrievalLatency, DashboardMetric generationLatency,
                              DashboardMetric judgeLatency) {
        public Performance {
            for (var metric : new DashboardMetric[]{retrievalLatency, generationLatency, judgeLatency})
                require(metric, Unit.MILLISECONDS, SourceType.HISTORICAL_REPORT);
        }
    }

    private static void require(DashboardMetric metric, Unit unit, SourceType source) {
        Objects.requireNonNull(metric, "every Dashboard field requires a metric, even when unavailable");
        if (metric.unit() != unit || metric.source().type() != source) {
            throw new IllegalArgumentException("Dashboard field requires " + unit + " from " + source);
        }
    }
}
