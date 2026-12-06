package com.microCrm.backend.domain.dto;

import com.microCrm.backend.domain.enums.DealStage;

public record ChatAnalysisResult(
        String customerIntent,
        String itemSummary,
        Double quotedAmount,
        String deliveryDeadline,
        DealStage recommendedStage,
        double confidence,
        String reasoning,
        String suggestedReply
) {
}
