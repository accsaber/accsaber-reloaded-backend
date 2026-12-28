package com.accsaber.backend.model.entity.map;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "map_note_layouts")
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class MapNoteLayout {

    @Id
    @Column(name = "map_difficulty_id", nullable = false)
    private UUID mapDifficultyId;

    @Column(nullable = false)
    private byte[] notes;

    private byte[] tempo;

    private byte[] difficulties;
}
