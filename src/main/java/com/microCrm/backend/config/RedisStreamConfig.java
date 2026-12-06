package com.microCrm.backend.config;

import com.microCrm.backend.service.IngestionService;
import com.microCrm.backend.worker.InboundEventWorker;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.stream.StreamMessageListenerContainer;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

@Configuration
public class RedisStreamConfig {

    private static final Logger log = LoggerFactory.getLogger(RedisStreamConfig.class);

    private final StringRedisTemplate redisTemplate;
    private StreamMessageListenerContainer<String, MapRecord<String, String, String>> container;

    public RedisStreamConfig(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @PostConstruct
    public void ensureConsumerGroup() {
        try {
            redisTemplate.execute((RedisCallback<Object>) connection -> connection.execute(
                    "XGROUP",
                    "CREATE".getBytes(StandardCharsets.UTF_8),
                    IngestionService.STREAM_KEY.getBytes(StandardCharsets.UTF_8),
                    InboundEventWorker.CONSUMER_GROUP.getBytes(StandardCharsets.UTF_8),
                    "0".getBytes(StandardCharsets.UTF_8),
                    "MKSTREAM".getBytes(StandardCharsets.UTF_8)
            ));
            log.info("Created Redis stream consumer group '{}' on '{}'",
                    InboundEventWorker.CONSUMER_GROUP, IngestionService.STREAM_KEY);
        } catch (Exception ex) {
            if (isBusyGroupError(ex)) {
                log.debug("Redis stream consumer group '{}' already exists", InboundEventWorker.CONSUMER_GROUP);
            } else {
                log.warn("Could not initialize Redis stream consumer group '{}': {}",
                        InboundEventWorker.CONSUMER_GROUP, ex.getMessage());
            }
        }
    }

    @Bean
    public StreamMessageListenerContainer<String, MapRecord<String, String, String>> streamMessageListenerContainer(
            RedisConnectionFactory connectionFactory,
            InboundEventWorker inboundEventWorker
    ) {
        StreamMessageListenerContainer.StreamMessageListenerContainerOptions<String, MapRecord<String, String, String>> options =
                StreamMessageListenerContainer.StreamMessageListenerContainerOptions.builder()
                        .pollTimeout(Duration.ofSeconds(1))
                        .build();

        StreamMessageListenerContainer<String, MapRecord<String, String, String>> listenerContainer =
                StreamMessageListenerContainer.create(connectionFactory, options);

        listenerContainer.receive(
                Consumer.from(InboundEventWorker.CONSUMER_GROUP, InboundEventWorker.CONSUMER_NAME),
                StreamOffset.create(IngestionService.STREAM_KEY, ReadOffset.lastConsumed()),
                inboundEventWorker
        );

        listenerContainer.start();
        this.container = listenerContainer;
        return listenerContainer;
    }

    @PreDestroy
    public void stopContainer() {
        if (this.container != null && this.container.isRunning()) {
            this.container.stop();
        }
    }

    private boolean isBusyGroupError(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current.getMessage() != null && current.getMessage().contains("BUSYGROUP")) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
