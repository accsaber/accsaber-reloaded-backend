package com.accsaber.backend.util;

import java.util.List;

public record Chart(List<ChartNote> notes, Tempo tempo) {
}
