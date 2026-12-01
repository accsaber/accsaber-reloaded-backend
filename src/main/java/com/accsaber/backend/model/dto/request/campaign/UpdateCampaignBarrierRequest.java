package com.accsaber.backend.model.dto.request.campaign;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.accsaber.backend.model.entity.campaign.BarrierConditionType;
import com.accsaber.backend.model.entity.campaign.CampaignLabelPosition;
import com.accsaber.backend.model.entity.campaign.CampaignPrerequisiteMode;
import com.accsaber.backend.validation.CleanText;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class UpdateCampaignBarrierRequest {

    private BarrierConditionType conditionType;

    private Double conditionValue;

    private Double conditionValueMax;

    private Set<CampaignBound> clear;

    private CampaignPrerequisiteMode prerequisiteMode;

    @Size(max = 1000)
    @CleanText
    private String description;

    @Size(max = 80)
    @CleanText
    private String checkpointLabel;

    private CampaignLabelPosition checkpointLabelPosition;

    @Size(max = 512)
    @Pattern(regexp = "^$|^https?://[^\\s\"'<>]+$", message = "must be a valid http(s) URL")
    private String checkpointAvatarUrl;

    @Pattern(regexp = "^$|^#?[A-Za-z0-9]{1,32}$", message = "must be a hex or named color")
    private String checkpointColor;

    @PositiveOrZero
    private Integer checkpointSize;

    private Double positionX;

    private Double positionY;

    private Double xp;

    @Valid
    @Size(max = 25)
    private List<CampaignConnectionRequest> prerequisites;

    @Size(max = 100)
    private List<UUID> affectedCampaignDifficultyIds;
}
