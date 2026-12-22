package com.accsaber.backend.model.dto.request.score;

import com.fasterxml.jackson.annotation.JsonFormat;

public record PluginNote(
        @JsonFormat(with = JsonFormat.Feature.READ_UNKNOWN_ENUM_VALUES_AS_NULL) ScoreType scoreType,
        @JsonFormat(with = JsonFormat.Feature.READ_UNKNOWN_ENUM_VALUES_AS_NULL) Hand hand,
        Integer maxScore,
        CutInfo cutInfo,
        Float beat,
        Integer posX,
        Integer posY) {

    public enum ScoreType {
        normal,
        miss,
        badCut,
        bomb
    }

    public enum Hand {
        left,
        right
    }

    public record CutInfo(
            Integer preSwingValue,
            Integer preSwingMax,
            Integer accValue,
            Integer postSwingValue,
            Integer postSwingMax,
            Double offset,
            Double angle,
            Double preSwingAngle,
            Double postSwingAngle,
            Integer timing,
            Integer speed) {
    }
}
