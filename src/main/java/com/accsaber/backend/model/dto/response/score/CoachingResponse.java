package com.accsaber.backend.model.dto.response.score;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

public record CoachingResponse(List<String> top, List<Section> sections, List<Finding> findings) {

    public enum Kind {
        problem, praise
    }

    public record Finding(String id, Kind kind, String tip, Integer hand, String text,
            @JsonProperty("try") String advice, double cost, Double accuracy, Peers peers, List<Integer> notes,
            List<Clip> worst, Clip best) {
    }

    public record Section(double from, double to, int firstNote, int lastNote, Double accuracy, int missed,
            Double difficulty, Peers peers, List<String> findings) {
    }

    public record Peers(double accuracy, int players, int beaten) {
    }

    public record Clip(int note, double from, double to) {
    }
}
