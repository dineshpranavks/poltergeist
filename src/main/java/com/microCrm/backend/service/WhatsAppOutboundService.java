package com.microCrm.backend.service;

import com.microCrm.backend.domain.entity.AuditLog;
import com.microCrm.backend.domain.entity.Customer;
import com.microCrm.backend.domain.entity.Deal;
import com.microCrm.backend.domain.entity.Message;
import com.microCrm.backend.domain.enums.MessageDirection;
import com.microCrm.backend.repository.AuditLogRepository;
import com.microCrm.backend.repository.DealRepository;
import com.microCrm.backend.repository.MessageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

    private static final Logger log = LoggerFactory.getLogger(WhatsAppOutboundService.class);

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
    public boolean sendReply(UUID dealId, String replyText) {
        if (replyText == null || replyText.isBlank()) {
            throw new IllegalArgumentException("Reply text cannot be blank");
        }

        Deal deal = dealRepository.findById(dealId)
                .orElseThrow(() -> new IllegalArgumentException("Deal not found: " + dealId));
        Customer customer = deal.getCustomer();
        String recipientPhone = customer.getPhoneNumber();

        String wamid = "local-" + UUID.randomUUID();
        boolean sentToMeta = false;

        try {
            Map<String, Object> payload = Map.of(
                    "messaging_product", "whatsapp",
                    "to", recipientPhone,
                    "type", "text",
                    "text", Map.of("body", replyText)
            );

            String responseBody = restClient.post()
                    .uri("/messages")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .body(String.class);

            String extractedWamid = extractWamid(responseBody);
            if (extractedWamid != null) {
                wamid = extractedWamid;
            }
            sentToMeta = true;
        } catch (Exception ex) {
            log.warn("Meta Graph API delivery skipped/failed for {}: {}", recipientPhone, ex.getMessage());
        }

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
        auditLog.setActor("USER");
        auditLog.setAction("REPLY_SENT");
        auditLog.setNewValue(sentToMeta ? "Delivered via WhatsApp API" : "Recorded locally (Sandbox/Simulated)");
        auditLog.setReasoning("Human approved and sent reply from deal thread");
        auditLog.setConfidence(1.0);
        auditLogRepository.save(auditLog);

        return sentToMeta;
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
