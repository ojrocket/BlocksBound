package com.blocksbound.engine.core;

import org.joml.Vector3f;

public final class DayNightCycle {
    public static final double CYCLE_DURATION_SECONDS = 1_200.0;
    private static final double TWO_PI = Math.PI * 2.0;

    private DayNightCycle() {
    }

    public static Vector3f sunDirection(double elapsedSeconds) {
        if (!Double.isFinite(elapsedSeconds) || elapsedSeconds < 0.0) {
            throw new IllegalArgumentException("Elapsed game time must be finite and non-negative");
        }
        double phase = elapsedSeconds % CYCLE_DURATION_SECONDS
                / CYCLE_DURATION_SECONDS * TWO_PI + Math.PI * 0.5;
        return new Vector3f((float) Math.cos(phase), (float) Math.sin(phase), 0.18f).normalize();
    }

    public static float daylight(float sunHeight) {
        if (!Float.isFinite(sunHeight)) {
            throw new IllegalArgumentException("Sun height must be finite");
        }
        float amount = Math.max(0.0f, Math.min(1.0f, (sunHeight + 0.16f) / 0.28f));
        return amount * amount * (3.0f - 2.0f * amount);
    }
}
