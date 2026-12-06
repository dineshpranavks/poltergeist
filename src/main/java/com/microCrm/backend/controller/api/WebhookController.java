package com.microCrm.backend.controller.api;

import com.microCrm.backend.service.IngestionService;
import com.microCrm.backend.service.WebhookSignatureValidator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/webhooks/whatsapp")
public class WebhookController {

    private final String verifyToken;
    private final WebhookSignatureValidator signatureValidator;
    private final IngestionService ingestionService;

    public WebhookController(
            @Value("${whatsapp.verify-token}") String verifyToken,
            WebhookSignatureValidator signatureValidator,
            IngestionService ingestionService
    ) {
        this.verifyToken = verifyToken;
        this.signatureValidator = signatureValidator;
        this.ingestionService = ingestionService;
    }

    @GetMapping
    public ResponseEntity<String> verifyWebhook(
            @RequestParam(name = "hub.mode", required = false) String mode,
            @RequestParam(name = "hub.verify_token", required = false) String token,
            @RequestParam(name = "hub.challenge", required = false) String challenge
    ) {
        if ("subscribe".equals(mode) && verifyToken.equals(token)) {
            return ResponseEntity.ok(challenge != null ? challenge : "");
        }
        return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    }

    @PostMapping
    public ResponseEntity<String> handleWebhook(
            @RequestHeader(name = "X-Hub-Signature-256", required = false) String signature,
            @RequestBody String rawPayload
    ) {
        if (!signatureValidator.isValid(signature, rawPayload)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        ingestionService.ingestRawWebhook(rawPayload);
        return ResponseEntity.ok("EVENT_RECEIVED");
    }
}
