package com.accsaber.backend.service.mission;

record ComplexityBand(int index) {

    private static final double MIN = 1.0;
    private static final double MAX = 15.0;
    private static final double SIZE = 3.0;
    private static final int COUNT = (int) Math.ceil((MAX - MIN) / SIZE);

    static ComplexityBand of(double complexity) {
        double clamped = Math.max(MIN, Math.min(MAX, complexity));
        return new ComplexityBand(Math.min((int) Math.floor((clamped - MIN) / SIZE), COUNT - 1));
    }

    double from() {
        return MIN + SIZE * index;
    }

    double to() {
        return from() + SIZE;
    }
}
