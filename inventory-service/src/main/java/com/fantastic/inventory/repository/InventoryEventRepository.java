package com.fantastic.inventory.repository;

import com.fantastic.inventory.entity.InventoryEvent;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;
import java.util.UUID;

public interface InventoryEventRepository extends JpaRepository<InventoryEvent, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<InventoryEvent> findFirstByPublishedAtIsNullOrderByOccurredAtAscEventIdAsc();
}
