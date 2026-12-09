package com.fantastic.order.repository;

import com.fantastic.order.entity.OutboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {

    /**
     * The oldest unpublished events, locked until the calling transaction ends.
     * SKIP LOCKED lets a second order-service replica take the next batch
     * instead of waiting for, or re-sending, this one.
     */
    @Query(value = """
            select * from outbox
            where published_at is null
            order by created_at
            limit :limit
            for update skip locked""", nativeQuery = true)
    List<OutboxEvent> lockUnpublished(@Param("limit") int limit);

    long countByPublishedAtIsNull();
}
