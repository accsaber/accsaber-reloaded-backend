package com.accsaber.backend.model.entity.score;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "plays")
@IdClass(Play.Key.class)
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Play {

    @Id
    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Id
    @Column(name = "ended_at", nullable = false)
    private Instant endedAt;

    @Column(name = "map_difficulty_id", nullable = false)
    private UUID mapDifficultyId;

    @Enumerated(EnumType.STRING)
    @Column(name = "end_type")
    private PlayEndType endType;

    private Integer pauses;

    @Column(name = "finished_time")
    private Float finishedTime;

    @Column(name = "modifier_ids", nullable = false)
    private UUID[] modifierIds;

    @Column(nullable = false)
    private byte[] cuts;

    private byte[] swings;

    @Column(name = "bomb_hits", nullable = false)
    private byte[] bombHits;

    @Column(name = "wall_hits")
    private byte[] wallHits;

    @Column(name = "pause_info")
    private Float[] pauseInfo;

    @Column(name = "replay_id")
    private UUID replayId;

    @Column(name = "replay_bytes")
    private Integer replayBytes;

    @NoArgsConstructor
    @AllArgsConstructor
    @EqualsAndHashCode
    public static class Key implements Serializable {

        private Long userId;

        private Instant endedAt;
    }
}
