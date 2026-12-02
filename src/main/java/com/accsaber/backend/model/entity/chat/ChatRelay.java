package com.accsaber.backend.model.entity.chat;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "chat_relays")
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatRelay {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "application_id", nullable = false, updatable = false)
    private UUID applicationId;

    @Column(name = "clan_id", updatable = false)
    private UUID clanId;

    @Column(name = "campaign_id", updatable = false)
    private UUID campaignId;

    @Column(name = "enabled_by", nullable = false, updatable = false)
    private Long enabledBy;

    @Column(name = "external_id", nullable = false, updatable = false, length = 64)
    private String externalId;

    @Column(nullable = false, updatable = false, length = 100)
    private String label;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public UUID chatId() {
        return clanId != null ? clanId : campaignId;
    }
}
