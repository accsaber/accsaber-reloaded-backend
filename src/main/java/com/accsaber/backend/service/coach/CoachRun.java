package com.accsaber.backend.service.coach;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

import com.accsaber.backend.model.dto.response.score.CoachingResponse.Clip;
import com.accsaber.backend.model.dto.response.score.CoachingResponse.Finding;
import com.accsaber.backend.model.dto.response.score.CoachingResponse.Kind;
import com.accsaber.backend.model.dto.response.score.CoachingResponse.Peers;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse.Swing;
import com.accsaber.backend.model.dto.response.score.PlayNoteResponse;
import com.accsaber.backend.service.score.NoteLosses;
import com.accsaber.backend.service.score.NoteMotion;
import com.accsaber.backend.service.score.PlayQueryService.PlayedNotes;
import com.accsaber.backend.util.Rounding;

record CoachRun(PlayedNotes played, byte[] difficulties, List<int[]> peers, NoteMotion motion)
        implements NoteLosses {

    static final int MIN_PEERS = 5;

    private static final int MAX_CLIPS = 3;
    private static final double SECONDS_BEFORE = 1;
    private static final double SECONDS_AFTER = 0.8;

    List<PlayNoteResponse> notes() {
        return played.notes();
    }

    @Override
    public int size() {
        return notes().size();
    }

    @Override
    public boolean isHit(int note) {
        return notes().get(note).pre() != null;
    }

    @Override
    public int points(int note) {
        PlayNoteResponse cut = notes().get(note);
        return isHit(note) ? cut.pre() + cut.center() + cut.post() : 0;
    }

    Swing swing(int note) {
        return notes().get(note).swing();
    }

    boolean hasSwings() {
        return IntStream.range(0, size()).filter(this::isHit).allMatch(note -> swing(note) != null);
    }

    int[] hitsOf(int hand) {
        return hits(note -> notes().get(note).hand() == hand);
    }

    double costOf(Gap gap) {
        return costOf(gap.percent(), gap.count());
    }

    double costOf(double percent, int count) {
        return percent * count / size();
    }

    Sample timing(int[] hits) {
        return NoteLosses.sampleOf(IntStream.of(hits).mapToDouble(note -> swing(note).timing()).toArray());
    }

    double percentOfRun(double points) {
        return points / POINTS_PER_PERCENT / size();
    }

    double centerLost(int[] hits) {
        return percentOfRun(IntStream.of(hits).map(note -> MAX_CENTER - notes().get(note).center()).sum());
    }

    Double accuracyOn(int[] some) {
        int[] hits = IntStream.of(some).filter(this::isHit).toArray();
        return hits.length == 0 ? null : Rounding.round(100 - sample(hits).mean(), 1);
    }

    Peers peersOn(int[] some) {
        double own = 100 - sample(IntStream.of(some).filter(this::isHit).toArray()).mean();
        double[] others = peers.stream()
                .mapToDouble(points -> IntStream.of(some).map(note -> points[note]).filter(hit -> hit > 0).average()
                        .orElse(0) / POINTS_PER_PERCENT)
                .filter(accuracy -> accuracy > 0)
                .toArray();
        return others.length < MIN_PEERS ? null
                : new Peers(Rounding.round(NoteLosses.sampleOf(others).mean(), 1), others.length,
                        (int) Arrays.stream(others).filter(accuracy -> accuracy < own).count());
    }

    Finding finding(String id, Kind kind, String tip, Integer hand, String text, String advice, double cost,
            int[] some) {
        return new Finding(id, kind, tip, hand, text, advice, Rounding.round(cost, 2), accuracyOn(some),
                peersOn(some), IntStream.of(some).boxed().toList(), kind == Kind.praise ? List.of() : worst(some),
                best(some));
    }

    Ranked habit(String tip, Integer hand, String text, String advice, double cost, int[] some) {
        return new Ranked(finding(CoachTexts.id(tip, hand), Kind.problem, tip, hand, text, advice, cost, some), cost,
                true);
    }

    private List<Clip> worst(int[] some) {
        double average = sample(hits(note -> true)).mean();
        List<Integer> chosen = new ArrayList<>();
        IntStream.of(some).boxed()
                .filter(note -> lost(note) > average)
                .sorted(Comparator.comparingDouble(this::lost).reversed())
                .forEach(note -> {
                    if (chosen.size() < MAX_CLIPS && chosen.stream().noneMatch(other -> overlap(note, other))) {
                        chosen.add(note);
                    }
                });
        return chosen.stream().map(this::clip).toList();
    }

    private boolean overlap(int note, int other) {
        return Math.abs(notes().get(note).time() - notes().get(other).time()) < SECONDS_BEFORE + SECONDS_AFTER;
    }

    private Clip best(int[] some) {
        return IntStream.of(some).filter(this::isHit).boxed()
                .min(Comparator.comparingDouble(this::lost))
                .filter(note -> lost(note) < sample(hits(any -> true)).mean())
                .map(this::clip)
                .orElse(null);
    }

    private Clip clip(int note) {
        double time = notes().get(note).time();
        return new Clip(note, Rounding.round(Math.max(0, time - SECONDS_BEFORE), 2),
                Rounding.round(time + SECONDS_AFTER, 2));
    }
}
