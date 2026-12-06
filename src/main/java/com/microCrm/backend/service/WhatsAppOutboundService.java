package com.microCrm.backend.service;

import com.microCrm.backend.domain.entity.AuditLog;
import com.microCrm.backend.domain.entity.Customer;
import com.microCrm.backend.domain.entity.Deal;
import com.microCrm.backend.domain.entity.Message;
import com.microCrm.backend.domain.enums.MessageDirection;
import com.microCrm.backend.repository.AuditLogRepository;
import com.microCrm.backend.repository.DealRepository;
import com.microCrm.backend.repository.MessageRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Service
public class WhatsAppOutboundService {

    private final RestClient restClient;
    private final DealRepository dealRepository;
    private final MessageRepository messageRepository;
    private final AuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;

    public WhatsAppOutboundService(
            @Value("${whatsapp.api-version:v22.0}") String apiVersion,
            @Value("${whatsapp.phone-number-id}") String phoneNumberId,
            @Value("${whatsapp.access-token}") String accessToken,
            DealRepository dealRepository,
            MessageRepository messageRepository,
            AuditLogRepository auditLogRepository,
            ObjectMapper objectMapper
    ) {
        String baseUrl = "https://graph.facebook.com/" + apiVersion + "/" + phoneNumberId;
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .defaultHeader("Authorization", "Bearer " + accessToken)
                .build();
        this.dealRepository = dealRepository;
        this.messageRepository = messageRepository;
        this.auditLogRepository = auditLogRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void sendReply(UUID dealId, String replyText) {
        Deal deal = dealRepository.findById(dealId)
                .orElseThrow(() -> new IllegalArgumentException("Deal not found: " + dealId));
        Customer customer = deal.getCustomer();

        Map<String, Object> payload = Map.of(
                "messaging_product", "whatsapp",
                "to", customer.getPhoneNumber(),
                "type", "text",
                "text", Map.of("body", replyText)
        );

        String responseBody = restClient.post()
                .uri("/messages")
                .contentType(MediaType.APPLICATION_JSON)
                .body(payload)
                .retrieve()
                .body(String.class);

        String wamid = extractWamid(responseBody);

        Message outbound = new Message();
        outbound.setDeal(deal);
        outbound.setDirection(MessageDirection.OUTBOUND);
        outbound.setContent(replyText);
        outbound.setWamid(wamid);
        messageRepository.save(outbound);

        deal.setReplied(true);
        deal.setSuggestedReply(null);
        deal.setUpdatedAt(LocalDateTime.now());
        dealRepository.save(deal);

        AuditLog auditLog = new AuditLog();
        auditLog.setDeal(deal);
        auditLog.setActor("TEAM_USER");
        auditLog.setAction("REPLY_SENT");
        auditLog.setNewValue(replyText);
        auditLog.setReasoning("Approved and sent via dashboard");
        auditLogRepository.save(auditLog);
    }

    private String extractWamid(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            String id = root.path("messages").path(0).path("id").asString("");
            return id.isBlank() ? null : id;
        } catch (Exception ignored) {
            return null;
        }
    }
}
