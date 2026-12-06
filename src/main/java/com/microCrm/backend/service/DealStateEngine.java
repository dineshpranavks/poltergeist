package com.microCrm.backend.service;

import com.microCrm.backend.domain.dto.ChatAnalysisResult;
import com.microCrm.backend.domain.entity.AuditLog;
import com.microCrm.backend.domain.entity.Customer;
import com.microCrm.backend.domain.entity.Deal;
import com.microCrm.backend.domain.entity.Message;
import com.microCrm.backend.domain.enums.DealStage;
import com.microCrm.backend.domain.enums.MessageDirection;
import com.microCrm.backend.repository.AuditLogRepository;
import com.microCrm.backend.repository.CustomerRepository;
import com.microCrm.backend.repository.DealRepository;
import com.microCrm.backend.repository.MessageRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class DealStateEngine {

    private static final double CONFIDENCE_THRESHOLD = 0.75;
    private static final String DEFAULT_TITLE_SUFFIX = "WhatsApp Inquiry";

    private final CustomerRepository customerRepository;
    private final DealRepository dealRepository;
    private final MessageRepository messageRepository;
    private final AuditLogRepository auditLogRepository;
    private final AiExtractionService aiExtractionService;
    private final ObjectMapper objectMapper;

    public DealStateEngine(
            CustomerRepository customerRepository,
            DealRepository dealRepository,
            MessageRepository messageRepository,
            AuditLogRepository auditLogRepository,
            AiExtractionService aiExtractionService,
            ObjectMapper objectMapper
    ) {
        this.customerRepository = customerRepository;
        this.dealRepository = dealRepository;
        this.messageRepository = messageRepository;
        this.auditLogRepository = auditLogRepository;
        this.aiExtractionService = aiExtractionService;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void processInboundWhatsAppPayload(String rawPayload) {
        JsonNode valueNode = objectMapper.readTree(rawPayload)
                .path("entry").path(0)
                .path("changes").path(0)
                .path("value");

        JsonNode messagesNode = valueNode.path("messages");
        if (!messagesNode.isArray() || messagesNode.isEmpty()) {
            return;
        }

        JsonNode msgNode = messagesNode.get(0);
        String phoneNumber = msgNode.path("from").asString("");
        if (phoneNumber.isBlank()) {
            return;
        }

        String wamid = msgNode.path("id").asString("");
        String content = extractMessageContent(msgNode);
        String displayName = extractDisplayName(valueNode, phoneNumber);

        Customer customer = customerRepository.findByPhoneNumber(phoneNumber)
                .orElseGet(() -> createCustomer(phoneNumber, displayName));

        Deal deal = dealRepository
                .findFirstByCustomerIdAndStageNotInOrderByUpdatedAtDesc(
                        customer.getId(),
                        List.of(DealStage.WON_PAID, DealStage.LOST)
                )
                .orElseGet(() -> createDeal(customer, displayName));

        Message inboundMessage = new Message();
        inboundMessage.setDeal(deal);
        inboundMessage.setDirection(MessageDirection.INBOUND);
        inboundMessage.setWamid(wamid.isBlank() ? null : wamid);
        inboundMessage.setContent(content);
        Message savedMessage = messageRepository.save(inboundMessage);

        List<Message> recentHistory = messageRepository.findTop5ByDealIdOrderByCreatedAtDesc(deal.getId());
        ChatAnalysisResult analysis = aiExtractionService.analyzeConversation(
                displayName,
                deal,
                recentHistory,
                content
        );

        String itemSummary = analysis.itemSummary() != null ? analysis.itemSummary() : "";
        savedMessage.setAiSummary(itemSummary);
        savedMessage = messageRepository.save(savedMessage);

        String vectorInput = content + " | " + itemSummary;
        String vectorStr = aiExtractionService.generateVectorString(vectorInput);
        messageRepository.updateEmbedding(savedMessage.getId(), vectorStr);

        applyGuardrailsAndAudit(deal, displayName, analysis);
    }

    private String extractMessageContent(JsonNode msgNode) {
        String type = msgNode.path("type").asString("text");
        if ("text".equals(type)) {
            String body = msgNode.path("text").path("body").asString("");
            if (!body.isBlank()) {
                return body;
            }
        }
        return "[Media message: " + type + "]";
    }

    private String extractDisplayName(JsonNode valueNode, String fallbackPhone) {
        String name = valueNode.path("contacts").path(0).path("profile").path("name").asString("");
        return name.isBlank() ? fallbackPhone : name;
    }

    private Customer createCustomer(String phoneNumber, String displayName) {
        Customer customer = new Customer();
        customer.setPhoneNumber(phoneNumber);
        customer.setDisplayName(displayName);
        return customerRepository.save(customer);
    }

    private Deal createDeal(Customer customer, String displayName) {
        Deal deal = new Deal();
        deal.setCustomer(customer);
        deal.setStage(DealStage.NEW_INQUIRY);
        deal.setTitle(displayName + " - " + DEFAULT_TITLE_SUFFIX);
        deal.setAmount(BigDecimal.ZERO);
        deal.setReplied(false);
        return dealRepository.save(deal);
    }

    private void applyGuardrailsAndAudit(Deal deal, String displayName, ChatAnalysisResult analysis) {
        LocalDateTime now = LocalDateTime.now();
        deal.setLastCustomerMsgAt(now);
        deal.setWindowExpiresAt(now.plusHours(24));
        deal.setReplied(false);
        deal.setSuggestedReply(analysis.suggestedReply());
        deal.setUpdatedAt(now);

        if (analysis.itemSummary() != null && !analysis.itemSummary().isBlank()
                && deal.getTitle() != null && deal.getTitle().endsWith(DEFAULT_TITLE_SUFFIX)) {
            deal.setTitle(displayName + " - " + analysis.itemSummary());
        }

        if (analysis.deliveryDeadline() != null && !analysis.deliveryDeadline().isBlank()) {
            deal.setDeliveryDeadline(analysis.deliveryDeadline());
        }

        if (analysis.quotedAmount() != null && analysis.quotedAmount() > 0
                && analysis.confidence() >= CONFIDENCE_THRESHOLD) {
            BigDecimal newAmount = BigDecimal.valueOf(analysis.quotedAmount());
            AuditLog amountAudit = new AuditLog();
            amountAudit.setDeal(deal);
            amountAudit.setActor("AI_AGENT");
            amountAudit.setAction("AMOUNT_UPDATED");
            amountAudit.setOldValue(deal.getAmount() != null ? deal.getAmount().toPlainString() : "0");
            amountAudit.setNewValue(newAmount.toPlainString());
            amountAudit.setReasoning(nonBlankReasoning(analysis.reasoning()));
            amountAudit.setConfidence(analysis.confidence());
            auditLogRepository.save(amountAudit);

            deal.setAmount(newAmount);
        }

        if (analysis.recommendedStage() != null
                && analysis.recommendedStage() != deal.getStage()
                && analysis.confidence() >= CONFIDENCE_THRESHOLD) {
            AuditLog stageAudit = new AuditLog();
            stageAudit.setDeal(deal);
            stageAudit.setActor("AI_AGENT");
            stageAudit.setAction("STAGE_CHANGED");
            stageAudit.setOldValue(deal.getStage().name());
            stageAudit.setNewValue(analysis.recommendedStage().name());
            stageAudit.setReasoning(nonBlankReasoning(analysis.reasoning()));
            stageAudit.setConfidence(analysis.confidence());
            auditLogRepository.save(stageAudit);

            deal.setStage(analysis.recommendedStage());
        }

        dealRepository.save(deal);
    }

    private String nonBlankReasoning(String reasoning) {
        return (reasoning == null || reasoning.isBlank()) ? "AI analysis confidence threshold met" : reasoning;
    }
}
