package com.accsaber.backend.service.score;

import java.util.function.Function;

import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public enum ReplayFile {
    bsor(BsorFormat::write),
    dat(ScoreSaberFormat::write),
    tarf(TarfFormat::write);

    private final Function<PlayRecording, byte[]> format;

    byte[] write(PlayRecording play) {
        return format.apply(play);
    }
}
