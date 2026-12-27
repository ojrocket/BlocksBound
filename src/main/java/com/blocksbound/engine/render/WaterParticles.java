package com.blocksbound.engine.render;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import org.joml.Vector3f;

final class WaterParticles {
    private final List<Particle> particles = new ArrayList<>();

    void spawnSplash(Vector3f position) {
        for (int index = 0; index < 12; index++) {
            double angle = index * Math.PI * 2.0 / 12.0;
            float speed = 0.7f + (index % 4) * 0.12f;
            particles.add(new Particle(
                    new Vector3f(position.x, position.y, position.z),
                    new Vector3f((float) Math.cos(angle) * speed,
                            1.0f + (index % 3) * 0.22f, (float) Math.sin(angle) * speed),
                    0.8f + (index % 4) * 0.08f));
        }
    }

    void update(float deltaSeconds) {
        Iterator<Particle> iterator = particles.iterator();
        while (iterator.hasNext()) {
            Particle particle = iterator.next();
            particle.velocity.y -= 4.0f * deltaSeconds;
            particle.position.fma(deltaSeconds, particle.velocity);
            particle.lifetime -= deltaSeconds;
            if (particle.lifetime <= 0.0f) {
                iterator.remove();
            }
        }
    }

    float[] buildVertices() {
        float[] vertices = new float[particles.size() * 6];
        int offset = 0;
        for (Particle particle : particles) {
            float fade = Math.min(1.0f, particle.lifetime * 1.8f);
            vertices[offset++] = particle.position.x;
            vertices[offset++] = particle.position.y;
            vertices[offset++] = particle.position.z;
            vertices[offset++] = 0.55f * fade;
            vertices[offset++] = 0.82f * fade;
            vertices[offset++] = 1.0f * fade;
        }
        return vertices;
    }

    private static final class Particle {
        private final Vector3f position;
        private final Vector3f velocity;
        private float lifetime;

        private Particle(Vector3f position, Vector3f velocity, float lifetime) {
            this.position = position;
            this.velocity = velocity;
            this.lifetime = lifetime;
        }
    }
}
