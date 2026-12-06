package com.microCrm.backend.service;

import com.microCrm.backend.domain.entity.InboundEvent;
import com.microCrm.backend.domain.enums.EventStatus;
import com.microCrm.backend.repository.InboundEventRepository;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.UUID;

@Service
public class IngestionService {

    public static final String STREAM_KEY = "poltergeist:inbound";

    private final InboundEventRepository inboundEventRepository;
    private final StringRedisTemplate stringRedisTemplate;
    private final ObjectMapper objectMapper;

    public IngestionService(
            InboundEventRepository inboundEventRepository,
            StringRedisTemplate stringRedisTemplate,
            ObjectMapper objectMapper
    ) {
        this.inboundEventRepository = inboundEventRepository;
        this.stringRedisTemplate = stringRedisTemplate;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void ingestRawWebhook(String rawPayload) {
        String idempotencyKey = extractIdempotencyKey(rawPayload);
        if (inboundEventRepository.existsByIdempotencyKey(idempotencyKey)) {
            return;
        }

        InboundEvent event = new InboundEvent();
        event.setIdempotencyKey(idempotencyKey);
        event.setRawPayload(rawPayload);
        event.setStatus(EventStatus.QUEUED);

        InboundEvent saved = inboundEventRepository.save(event);
        String eventId = saved.getId().toString();

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    stringRedisTemplate.opsForStream().add(
                            STREAM_KEY,
                            Map.of("eventId", eventId)
                    );
                }
            });
        } else {
            stringRedisTemplate.opsForStream().add(
                    STREAM_KEY,
                    Map.of("eventId", eventId)
            );
        }
    }

    private String extractIdempotencyKey(String rawPayload) {
        try {
            JsonNode root = objectMapper.readTree(rawPayload);
            JsonNode idNode = root.path("entry").path(0)
                    .path("changes").path(0)
                    .path("value")
                    .path("messages").path(0)
                    .path("id");
            if (!idNode.isMissingNode() && !idNode.isNull()) {
                String messageId = idNode.asString("");
                if (!messageId.isBlank()) {
                    return messageId;
                }
            }
        } catch (Exception ignored) {
            // Fall back to a generated event key when the payload is not a standard message event.
        }
        return "evt-" + UUID.randomUUID();
    }
}
