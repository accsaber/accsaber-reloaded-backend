package com.accsaber.backend.repository.chat;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.model.entity.chat.ChatRelay;

public interface ChatRelayRepository extends JpaRepository<ChatRelay, UUID> {

    List<ChatRelay> findByClanId(UUID clanId);

    List<ChatRelay> findByCampaignId(UUID campaignId);

    List<ChatRelay> findByApplicationId(UUID applicationId);

    boolean existsByApplicationIdAndExternalId(UUID applicationId, String externalId);

    @Modifying
    @Query("DELETE FROM ChatRelay r WHERE r.applicationId = :applicationId")
    int deleteByApplication(@Param("applicationId") UUID applicationId);

    default ChatRelay require(UUID id) {
        return findById(id).orElseThrow(() -> new ResourceNotFoundException("ChatRelay", id));
    }
}
