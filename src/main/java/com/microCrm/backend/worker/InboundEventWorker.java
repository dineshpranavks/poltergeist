package com.microCrm.backend.worker;

import com.microCrm.backend.domain.entity.InboundEvent;
import com.microCrm.backend.domain.enums.EventStatus;
import com.microCrm.backend.repository.InboundEventRepository;
import com.microCrm.backend.service.DealStateEngine;
import com.microCrm.backend.service.IngestionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.stream.StreamListener;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class InboundEventWorker implements StreamListener<String, MapRecord<String, String, String>> {

    public static final String CONSUMER_GROUP = "poltergeist-workers";
    public static final String CONSUMER_NAME = "worker-1";

    private static final Logger log = LoggerFactory.getLogger(InboundEventWorker.class);

    private final InboundEventRepository inboundEventRepository;
    private final DealStateEngine dealStateEngine;
    private final StringRedisTemplate redisTemplate;

    public InboundEventWorker(
            InboundEventRepository inboundEventRepository,
            DealStateEngine dealStateEngine,
            StringRedisTemplate redisTemplate
    ) {
        this.inboundEventRepository = inboundEventRepository;
        this.dealStateEngine = dealStateEngine;
        this.redisTemplate = redisTemplate;
    }

    @Override
    public void onMessage(MapRecord<String, String, String> record) {
        String eventIdStr = record.getValue().get("eventId");
        if (eventIdStr == null || eventIdStr.isBlank()) {
            log.warn("Received Redis stream record {} without eventId; acknowledging", record.getId());
            acknowledge(record);
            return;
        }

        InboundEvent event = null;
        try {
            UUID eventId = UUID.fromString(eventIdStr);
            event = inboundEventRepository.findById(eventId).orElse(null);
            if (event == null) {
                log.warn("InboundEvent {} not found; acknowledging stream record {}", eventId, record.getId());
                acknowledge(record);
                return;
            }

            event.setStatus(EventStatus.PROCESSING);
            event = inboundEventRepository.save(event);

            dealStateEngine.processInboundWhatsAppPayload(event.getRawPayload());

            event.setStatus(EventStatus.COMPLETED);
            inboundEventRepository.save(event);
            acknowledge(record);
            log.info("Processed inbound event {} -> COMPLETED", eventId);
        } catch (Exception ex) {
            log.error("Failed processing inbound event {}: {}", eventIdStr, ex.getMessage(), ex);
            if (event != null) {
                event.setStatus(EventStatus.DEAD_LETTER);
                event.setErrorMessage(ex.getMessage());
                inboundEventRepository.save(event);
            }
            acknowledge(record);
        }
    }

    private void acknowledge(MapRecord<String, String, String> record) {
        redisTemplate.opsForStream().acknowledge(
                IngestionService.STREAM_KEY,
                CONSUMER_GROUP,
                record.getId()
        );
    }
}
