package com.fantastic.user.messaging;

import com.fantastic.user.entity.OutboxEvent;
import com.fantastic.user.repository.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.KafkaException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.ExecutionException;

@Component
public class OutboxEventRelay
{
    private static final Logger LOGGER = LoggerFactory.getLogger(OutboxEventRelay.class);

    private final OutboxEventRepository outboxEventRepository;
    private final UserEventPublisher userEventPublisher;

    public OutboxEventRelay(OutboxEventRepository outboxEventRepository,
                            UserEventPublisher userEventPublisher)
    {
        this.outboxEventRepository = outboxEventRepository;
        this.userEventPublisher = userEventPublisher;
    }

    @Scheduled(fixedDelay = 1000)
    public void publishPendingEvents()
    {
        List<OutboxEvent> pendingEvents =
                outboxEventRepository.findTop100ByPublishedAtIsNullOrderByCreatedAtAsc();

        for (OutboxEvent event : pendingEvents)
        {
            try
            {
                userEventPublisher.publish(event).get();
            }
            catch (InterruptedException exception)
            {
                Thread.currentThread().interrupt();
                LOGGER.warn("Interrupted while publishing outbox event {}", event.getId(), exception);
                return;
            }
            catch (ExecutionException | KafkaException exception)
            {
                LOGGER.error("Failed to publish outbox event {}", event.getId(), exception);
                continue;
            }

            event.markPublished(Instant.now());
            outboxEventRepository.save(event);
            LOGGER.info("Published outbox event {} to topic {}", event.getId(), event.getTopic());
        }
    }
}
