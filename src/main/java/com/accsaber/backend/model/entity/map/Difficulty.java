package com.accsaber.backend.model.entity.map;

import com.accsaber.backend.model.entity.DbEnum;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum Difficulty implements DbEnum {
    EASY("Easy", 1, "Easy"),
    NORMAL("Normal", 3, "Normal"),
    HARD("Hard", 5, "Hard"),
    EXPERT("Expert", 7, "Expert"),
    EXPERT_PLUS("ExpertPlus", 9, "Expert+");

    private final String dbValue;
    private final int numericValue;
    private final String label;

    public static Difficulty fromDbValue(String value) {
        return DbEnum.fromDbValue(values(), value, "difficulty");
    }
}
