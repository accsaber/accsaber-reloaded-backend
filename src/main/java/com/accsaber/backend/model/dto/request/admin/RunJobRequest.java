package com.accsaber.backend.model.dto.request.admin;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.accsaber.backend.model.admin.JobType;
import com.accsaber.backend.model.entity.map.LeaderboardPlatform;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class RunJobRequest {

        @Schema(description = "Which job to run. Each one only reads the fields it needs, GET /v1/admin/jobs/types "
                        + "has the list.")
        @NotNull
        private JobType type;

        @Schema(description = "Required by RECALCULATE_AP_DIFFICULTY, BACKFILL_SCORES_DIFFICULTY and"
                        + " REMOVE_SCORE.")
        private UUID difficultyId;

        @Schema(description = "Required by RECALCULATE_AP_DIFFICULTIES and BACKFILL_SCORES_DIFFICULTIES.")
        private List<UUID> difficultyIds;

        @Schema(description = "Required by BACKFILL_MILESTONE.")
        private UUID milestoneId;

        @Schema(description = "Optional for RESEQUENCE_ITEM_SERIALS - leave it off to sweep every eligible item.")
        private UUID itemId;

        @Schema(description = "Required by BACKFILL_CAMPAIGN_LEGACY (the campaign must be flagged legacy)"
                        + " and by RESETTLE_CAMPAIGN.")
        private UUID campaignId;

        @Schema(description = "Required by BACKFILL_SCORES_USER, BACKFILL_MILESTONES_USER, RECALCULATE_XP_USER"
                        + " and REMOVE_SCORE."
                        + " Optional for BACKFILL_CAMPAIGN_LEGACY and RESETTLE_CAMPAIGN"
                        + " - leave it off to sweep every participant.")
        private Long userId;

        @Schema(description = "Required by BACKFILL_SCORES_USERS.")
        private List<Long> userIds;

        @Schema(description = "Required by BACKFILL_SCORES_GAP_FILL. Scores set after this point are pulled again.")
        private Instant since;

        @Schema(description = "Optional for BACKFILL_SCORES_GAP_FILL. Leave it off to cover both platforms.")
        private LeaderboardPlatform platform;

        @Schema(description = "Used by the CDN backfills. Pass true to re-mirror files that already look fine.")
        private boolean force;
}
