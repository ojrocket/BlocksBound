package com.blocksbound.engine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DayNightCycleTest {
    @Test
    void sunMovesFromNoonThroughSunsetMidnightAndSunrise() {
        assertTrue(DayNightCycle.sunDirection(0.0).y > 0.98f);
        assertEquals(0.0f, DayNightCycle.sunDirection(60.0).y, 0.01f);
        assertTrue(DayNightCycle.sunDirection(120.0).y < -0.98f);
        assertEquals(0.0f, DayNightCycle.sunDirection(180.0).y, 0.01f);
        assertEquals(DayNightCycle.sunDirection(0.0), DayNightCycle.sunDirection(240.0));
        assertEquals(DayNightCycle.sunDirection(60.0), DayNightCycle.sunDirection(300.0));
    }

    @Test
    void daylightSmoothlyDisappearsWhenTheSunIsBelowTheHorizon() {
        assertEquals(1.0f, DayNightCycle.daylight(0.8f));
        assertEquals(0.5f, DayNightCycle.daylight(-0.02f), 0.0001f);
        assertEquals(0.0f, DayNightCycle.daylight(-0.8f));
    }
}
