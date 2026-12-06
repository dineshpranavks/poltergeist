package com.microCrm.backend.service;

import com.microCrm.backend.domain.dto.ChatAnalysisResult;
import com.microCrm.backend.domain.entity.Deal;
import com.microCrm.backend.domain.entity.Message;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class AiExtractionService {

    private static final String SYSTEM_PROMPT = """
            You are an autonomous CRM deal analyst for a small business running on WhatsApp.
            Analyze the customer's latest inbound WhatsApp message in the context of the current deal and recent conversation history.
            Extract structured deal insights:
            - customerIntent: e.g. NEW_INQUIRY, PRICE_NEGOTIATION, ORDER_CONFIRMED, COMPLAINT, GENERAL_CHAT
            - itemSummary: concise description of the requested product or service
            - quotedAmount: numeric deal value if mentioned, otherwise null
            - deliveryDeadline: extracted date or timeframe if mentioned, otherwise null
            - recommendedStage: one of NEW_INQUIRY, QUOTED, WON_PAID, LOST
            - confidence: your confidence score from 0.0 to 1.0 for the recommended stage and amount
            - reasoning: 1-2 sentence explanation of why this stage/amount was chosen
            - suggestedReply: polite, concise WhatsApp reply draft tailored to the customer's message
            """;

    private final ChatClient chatClient;
    private final EmbeddingModel embeddingModel;

    public AiExtractionService(ChatClient.Builder chatClientBuilder, EmbeddingModel embeddingModel) {
        this.chatClient = chatClientBuilder.build();
        this.embeddingModel = embeddingModel;
    }

    public ChatAnalysisResult analyzeConversation(
            String customerName,
            Deal currentDeal,
            List<Message> recentHistory,
            String latestMessage
    ) {
        String historyText = formatHistory(recentHistory);
        String userPrompt = """
                Customer Name: %s
                Current Deal Title: %s
                Current Deal Stage: %s
                Current Deal Amount: %s
                Current Delivery Deadline: %s

                Recent Message History (oldest to newest):
                %s

                Latest Inbound Message:
                %s
                """.formatted(
                customerName,
                currentDeal.getTitle(),
                currentDeal.getStage(),
                currentDeal.getAmount(),
                currentDeal.getDeliveryDeadline() != null ? currentDeal.getDeliveryDeadline() : "None",
                historyText,
                latestMessage
        );

        return chatClient.prompt()
                .system(SYSTEM_PROMPT)
                .user(userPrompt)
                .call()
                .entity(ChatAnalysisResult.class);
    }

    public String generateVectorString(String text) {
        float[] vector = embeddingModel.embed(text);
        if (vector.length > 768) {
            float[] truncated = new float[768];
            double normSq = 0.0;
            for (int i = 0; i < 768; i++) {
                truncated[i] = vector[i];
                normSq += (double) truncated[i] * truncated[i];
            }
            double norm = Math.sqrt(normSq);
            if (norm > 0.0) {
                for (int i = 0; i < 768; i++) {
                    truncated[i] = (float) (truncated[i] / norm);
                }
            }
            vector = truncated;
        }
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(vector[i]);
        }
        sb.append(']');
        return sb.toString();
    }

    private String formatHistory(List<Message> recentHistory) {
        if (recentHistory == null || recentHistory.isEmpty()) {
            return "(no prior messages)";
        }
        List<Message> ordered = new java.util.ArrayList<>(recentHistory);
        Collections.reverse(ordered);
        return ordered.stream()
                .map(msg -> "[" + msg.getDirection() + "] " + msg.getContent())
                .collect(Collectors.joining("\n"));
    }
}
