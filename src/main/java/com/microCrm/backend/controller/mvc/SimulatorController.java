package com.microCrm.backend.controller.mvc;

import com.microCrm.backend.service.IngestionService;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Controller
@RequestMapping("/simulator")
public class SimulatorController {

    private final IngestionService ingestionService;
    private final ObjectMapper objectMapper;

    public SimulatorController(IngestionService ingestionService, ObjectMapper objectMapper) {
        this.ingestionService = ingestionService;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/inject")
    public String injectSimulatedMessage(
            @RequestParam String customerName,
            @RequestParam String phoneNumber,
            @RequestParam String messageText,
            RedirectAttributes redirectAttributes
    ) {
        String wamid = "sim-" + UUID.randomUUID();
        Map<String, Object> payload = Map.of(
                "object", "whatsapp_business_account",
                "entry", List.of(Map.of(
                        "id", "sim-entry",
                        "changes", List.of(Map.of(
                                "field", "messages",
                                "value", Map.of(
                                        "messaging_product", "whatsapp",
                                        "contacts", List.of(Map.of(
                                                "profile", Map.of("name", customerName),
                                                "wa_id", phoneNumber
                                        )),
                                        "messages", List.of(Map.of(
                                                "from", phoneNumber,
                                                "id", wamid,
                                                "type", "text",
                                                "text", Map.of("body", messageText)
                                        ))
                                )
                        ))
                ))
        );

        String syntheticPayload = objectMapper.writeValueAsString(payload);
        ingestionService.ingestRawWebhook(syntheticPayload);
        redirectAttributes.addFlashAttribute(
                "simulatorMessage",
                "Simulated WhatsApp message queued into Redis Stream!"
        );
        return "redirect:/";
    }
}
