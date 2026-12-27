package com.blocksbound.engine.render;

import java.nio.FloatBuffer;
import org.joml.Vector3f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;

final class HdrEnvironment implements AutoCloseable {
    private static final int FACE_SIZE = 64;
    private static final int FACE_COUNT = 6;

    private final int cubeTexture;
    private final FloatBuffer facePixels = BufferUtils.createFloatBuffer(FACE_SIZE * FACE_SIZE * 4);
    private final Vector3f ambientColor = new Vector3f();
    private float daylight;

    HdrEnvironment() {
        cubeTexture = GL11.glGenTextures();
        GL11.glBindTexture(GL13.GL_TEXTURE_CUBE_MAP, cubeTexture);
        for (int face = 0; face < FACE_COUNT; face++) {
            GL11.glTexImage2D(GL13.GL_TEXTURE_CUBE_MAP_POSITIVE_X + face, 0, GL30.GL_RGBA16F,
                    FACE_SIZE, FACE_SIZE, 0, GL11.GL_RGBA, GL11.GL_FLOAT, (FloatBuffer) null);
        }
        GL11.glTexParameteri(GL13.GL_TEXTURE_CUBE_MAP, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL13.GL_TEXTURE_CUBE_MAP, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL13.GL_TEXTURE_CUBE_MAP, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL13.GL_TEXTURE_CUBE_MAP, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL13.GL_TEXTURE_CUBE_MAP, GL12.GL_TEXTURE_WRAP_R, GL12.GL_CLAMP_TO_EDGE);
        GL11.glBindTexture(GL13.GL_TEXTURE_CUBE_MAP, 0);
    }

    void update(Vector3f sunDirection, float daylight, double elapsedSeconds) {
        this.daylight = daylight;
        ambientColor.set(
                mix(0.15f, 0.82f, daylight),
                mix(0.19f, 0.88f, daylight),
                mix(0.30f, 0.98f, daylight));
        GL11.glBindTexture(GL13.GL_TEXTURE_CUBE_MAP, cubeTexture);
        Vector3f ray = new Vector3f();
        float[] radiance = new float[3];
        for (int face = 0; face < FACE_COUNT; face++) {
            facePixels.clear();
            for (int y = 0; y < FACE_SIZE; y++) {
                for (int x = 0; x < FACE_SIZE; x++) {
                    float u = ((x + 0.5f) / FACE_SIZE) * 2.0f - 1.0f;
                    float v = ((y + 0.5f) / FACE_SIZE) * 2.0f - 1.0f;
                    faceDirection(face, u, v, ray);
                    ray.normalize();
                    skyRadiance(ray.x, ray.y, ray.z, sunDirection, elapsedSeconds, radiance);
                    facePixels.put(radiance[0]).put(radiance[1]).put(radiance[2]).put(1.0f);
                }
            }
            facePixels.flip();
            GL11.glTexSubImage2D(GL13.GL_TEXTURE_CUBE_MAP_POSITIVE_X + face, 0,
                    0, 0, FACE_SIZE, FACE_SIZE, GL11.GL_RGBA, GL11.GL_FLOAT, facePixels);
        }
        GL11.glBindTexture(GL13.GL_TEXTURE_CUBE_MAP, 0);
    }

    int getTexture() {
        return cubeTexture;
    }

    Vector3f getAmbientColor() {
        return new Vector3f(ambientColor);
    }

    private static void skyRadiance(float rayX, float rayY, float rayZ, Vector3f sunDirection,
            double elapsedSeconds, float[] radiance) {
        float elevation = clamp(rayY, 0.0f, 1.0f);
        float gradient = (float) Math.pow(elevation, 0.55);
        float sunDaylight = daylightForSun(sunDirection.y);
        float red = mix(
                mix(0.012f, 0.002f, gradient),
                mix(0.70f, 0.14f, gradient),
                sunDaylight);
        float green = mix(
                mix(0.020f, 0.006f, gradient),
                mix(0.82f, 0.36f, gradient),
                sunDaylight);
        float blue = mix(
                mix(0.055f, 0.026f, gradient),
                mix(1.02f, 0.82f, gradient),
                sunDaylight);
        float twilight = (1.0f - smoothstep(0.03f, 0.42f, Math.abs(sunDirection.y)))
                * (1.0f - sunDaylight);
        red += twilight * (1.0f - gradient) * 0.52f;
        green += twilight * (1.0f - gradient) * 0.20f;

        float cloudHeight = Math.max(rayY, 0.08f);
        float cloudX = rayX / cloudHeight * 1.8f + (float) elapsedSeconds * 0.00035f;
        float cloudZ = rayZ / cloudHeight * 1.8f;
        float cloudNoise = valueNoise(cloudX, cloudZ) * 0.65f
                + valueNoise(cloudX * 2.1f + 9.0f, cloudZ * 2.1f - 5.0f) * 0.35f;
        float clouds = smoothstep(0.60f, 0.78f, cloudNoise)
                * smoothstep(0.02f, 0.24f, rayY);
        float cloudBrightness = 0.62f + sunDaylight * 0.35f;
        float cloudAmount = clouds * 0.68f;
        red = mix(red, cloudBrightness, cloudAmount);
        green = mix(green, cloudBrightness * 1.02f, cloudAmount);
        blue = mix(blue, cloudBrightness * 1.08f, cloudAmount);

        float sunDot = Math.max(rayX * sunDirection.x + rayY * sunDirection.y
                + rayZ * sunDirection.z, 0.0f);
        float sunDisk = smoothstep(0.9992f, 0.9999f, sunDot);
        float sunHalo = (float) Math.exp((sunDot - 1.0f) * 1800.0f);
        red += sunDaylight * (sunDisk * 16.0f + sunHalo * 1.8f);
        green += sunDaylight * (sunDisk * 11.5f + sunHalo * 1.15f);
        blue += sunDaylight * (sunDisk * 6.5f + sunHalo * 0.55f);

        if (rayY < 0.0f) {
            float groundAmount = Math.max(0.0f, rayY + 1.0f);
            red = mix(mix(0.004f, 0.075f, sunDaylight), red, groundAmount);
            green = mix(mix(0.007f, 0.068f, sunDaylight), green, groundAmount);
            blue = mix(mix(0.018f, 0.060f, sunDaylight), blue, groundAmount);
        }
        radiance[0] = red;
        radiance[1] = green;
        radiance[2] = blue;
    }

    private static void faceDirection(int face, float u, float v, Vector3f direction) {
        switch (face) {
            case 0 -> direction.set(1.0f, -v, -u);
            case 1 -> direction.set(-1.0f, -v, u);
            case 2 -> direction.set(u, 1.0f, v);
            case 3 -> direction.set(u, -1.0f, -v);
            case 4 -> direction.set(u, -v, 1.0f);
            case 5 -> direction.set(-u, -v, -1.0f);
            default -> throw new IllegalArgumentException("Invalid cubemap face: " + face);
        }
    }

    private static float valueNoise(float x, float y) {
        int x0 = (int) Math.floor(x);
        int y0 = (int) Math.floor(y);
        float tx = fade(x - x0);
        float ty = fade(y - y0);
        float a = hash(x0, y0);
        float b = hash(x0 + 1, y0);
        float c = hash(x0, y0 + 1);
        float d = hash(x0 + 1, y0 + 1);
        return mix(mix(a, b, tx), mix(c, d, tx), ty);
    }

    private static float hash(int x, int y) {
        int value = x * 0x632BE5AB + y * 0x85157AF5;
        value = (value ^ (value >>> 13)) * 0xC2B2AE35;
        value ^= value >>> 16;
        return (value & 0x7fffffff) / (float) Integer.MAX_VALUE;
    }

    private static float daylightForSun(float sunHeight) {
        return smoothstep(-0.16f, 0.12f, sunHeight);
    }

    private static float smoothstep(float edge0, float edge1, float value) {
        float amount = clamp((value - edge0) / (edge1 - edge0), 0.0f, 1.0f);
        return amount * amount * (3.0f - 2.0f * amount);
    }

    private static float fade(float value) {
        return value * value * value * (value * (value * 6.0f - 15.0f) + 10.0f);
    }

    private static float clamp(float value, float minimum, float maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static float mix(float start, float end, float amount) {
        return start + (end - start) * amount;
    }

    @Override
    public void close() {
        GL11.glDeleteTextures(cubeTexture);
    }
}
