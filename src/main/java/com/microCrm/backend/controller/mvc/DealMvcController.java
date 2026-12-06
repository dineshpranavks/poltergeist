package com.microCrm.backend.controller.mvc;

import com.microCrm.backend.domain.entity.AuditLog;
import com.microCrm.backend.domain.entity.Deal;
import com.microCrm.backend.domain.entity.Message;
import com.microCrm.backend.domain.enums.DealStage;
import com.microCrm.backend.repository.AuditLogRepository;
import com.microCrm.backend.repository.DealRepository;
import com.microCrm.backend.repository.MessageRepository;
import com.microCrm.backend.service.WhatsAppOutboundService;
import org.hibernate.Hibernate;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Controller
@RequestMapping("/deals")
public class DealMvcController {

    private final DealRepository dealRepository;
    private final MessageRepository messageRepository;
    private final AuditLogRepository auditLogRepository;
    private final WhatsAppOutboundService whatsAppOutboundService;

    public DealMvcController(
            DealRepository dealRepository,
            MessageRepository messageRepository,
            AuditLogRepository auditLogRepository,
            WhatsAppOutboundService whatsAppOutboundService
    ) {
        this.dealRepository = dealRepository;
        this.messageRepository = messageRepository;
        this.auditLogRepository = auditLogRepository;
        this.whatsAppOutboundService = whatsAppOutboundService;
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public String dealDetail(@PathVariable UUID id, Model model) {
        Deal deal = dealRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Deal not found: " + id));
        Hibernate.initialize(deal.getCustomer());

        List<Message> messages = messageRepository.findByDealIdOrderByCreatedAtAsc(id);
        List<AuditLog> auditLogs = auditLogRepository.findByDealIdOrderByCreatedAtDesc(id);

        model.addAttribute("deal", deal);
        model.addAttribute("messages", messages);
        model.addAttribute("auditLogs", auditLogs);
        model.addAttribute("stages", DealStage.values());
        return "deal-detail";
    }

    @PostMapping("/{id}/reply")
    public String sendReply(
            @PathVariable UUID id,
            @RequestParam String replyText,
            RedirectAttributes redirectAttributes
    ) {
        try {
            boolean sentToMeta = whatsAppOutboundService.sendReply(id, replyText);
            if (sentToMeta) {
                redirectAttributes.addFlashAttribute("toast", "Reply sent via WhatsApp!");
            } else {
                redirectAttributes.addFlashAttribute("warning", "Reply saved locally (Meta sandbox skipped)");
            }
        } catch (Exception ex) {
            redirectAttributes.addFlashAttribute("warning", "Could not send reply: " + ex.getMessage());
        }
        return "redirect:/deals/" + id;
    }

    @PostMapping("/{id}/stage")
    @Transactional
    public String overrideStage(@PathVariable UUID id, @RequestParam DealStage stage) {
        Deal deal = dealRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Deal not found: " + id));

        DealStage oldStage = deal.getStage();
        if (oldStage != stage) {
            AuditLog auditLog = new AuditLog();
            auditLog.setDeal(deal);
            auditLog.setActor("TEAM_USER");
            auditLog.setAction("MANUAL_STAGE_OVERRIDE");
            auditLog.setOldValue(oldStage.name());
            auditLog.setNewValue(stage.name());
            auditLog.setReasoning("Manual stage override via dashboard");
            auditLogRepository.save(auditLog);

            deal.setStage(stage);
            deal.setUpdatedAt(LocalDateTime.now());
            dealRepository.save(deal);
        }

        return "redirect:/";
    }
}
