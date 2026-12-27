package com.blocksbound.engine.render;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

final class SkyRenderer implements AutoCloseable {
    private final Shader shader;
    private final int vertexArray;
    private final int inverseProjectionLocation;
    private final int inverseViewLocation;
    private final int sunDirectionLocation;
    private final int timeLocation;
    private final Vector3f sunDirection = new Vector3f(-0.4f, 0.75f, -0.5f).normalize();
    private float time;

    SkyRenderer() {
        String vertexSource = """
            #version 330 core
            out vec2 vUv;
            void main() {
                vec2 point = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
                vUv = point;
                gl_Position = vec4(point * 2.0 - 1.0, 0.0, 1.0);
            }
            """;
        String fragmentSource = """
            #version 330 core
            in vec2 vUv;
            out vec4 FragColor;
            uniform mat4 uInverseProjection;
            uniform mat4 uInverseView;
            uniform vec3 uSunDirection;
            uniform float uTime;
            float hash(vec2 p) {
                return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
            }
            float noise(vec2 p) {
                vec2 cell = floor(p);
                vec2 f = fract(p);
                f = f * f * (3.0 - 2.0 * f);
                float a = hash(cell);
                float b = hash(cell + vec2(1.0, 0.0));
                float c = hash(cell + vec2(0.0, 1.0));
                float d = hash(cell + vec2(1.0, 1.0));
                return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
            }
            void main() {
                vec2 ndc = vUv * 2.0 - 1.0;
                vec4 viewRay = uInverseProjection * vec4(ndc, -1.0, 1.0);
                vec3 ray = normalize((uInverseView * vec4(normalize(viewRay.xyz / viewRay.w), 0.0)).xyz);
                vec3 horizon = vec3(0.77, 0.84, 0.91);
                vec3 zenith = vec3(0.12, 0.37, 0.72);
                vec3 sky = mix(horizon, zenith, smoothstep(-0.08, 0.72, ray.y));
                float cloudHeight = max(ray.y, 0.08);
                vec2 cloudUv = ray.xz / cloudHeight * 0.025 + vec2(uTime * 0.003, 0.0);
                float cloud = smoothstep(0.63, 0.78, noise(cloudUv));
                float cloudMask = cloud * smoothstep(0.02, 0.28, ray.y) * 0.34;
                sky = mix(sky, vec3(0.94, 0.96, 0.98), cloudMask);
                float sun = max(dot(ray, normalize(uSunDirection)), 0.0);
                sky += vec3(1.0, 0.78, 0.48) * pow(sun, 900.0);
                sky += vec3(1.0, 0.83, 0.62) * pow(sun, 24.0) * 0.18;
                FragColor = vec4(sky, 1.0);
            }
            """;
        shader = new Shader(vertexSource, fragmentSource);
        inverseProjectionLocation = shader.getUniformLocation("uInverseProjection");
        inverseViewLocation = shader.getUniformLocation("uInverseView");
        sunDirectionLocation = shader.getUniformLocation("uSunDirection");
        timeLocation = shader.getUniformLocation("uTime");
        vertexArray = GL30.glGenVertexArrays();
    }

    void update(float deltaSeconds) {
        time += deltaSeconds;
    }

    void render(Camera camera) {
        render(camera.getProjectionMatrix(), camera.getViewMatrix());
    }

    void render(Matrix4f projectionMatrix, Matrix4f viewMatrix) {
        Matrix4f inverseProjection = new Matrix4f(projectionMatrix).invert();
        Matrix4f inverseView = new Matrix4f(viewMatrix).invert();
        shader.use();
        GL20.glUniformMatrix4fv(inverseProjectionLocation, false, inverseProjection.get(new float[16]));
        GL20.glUniformMatrix4fv(inverseViewLocation, false, inverseView.get(new float[16]));
        GL20.glUniform3f(sunDirectionLocation, sunDirection.x, sunDirection.y, sunDirection.z);
        GL20.glUniform1f(timeLocation, time);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(false);
        GL30.glBindVertexArray(vertexArray);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
        GL11.glDepthMask(true);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
    }

    @Override
    public void close() {
        shader.close();
        GL30.glDeleteVertexArrays(vertexArray);
    }
}
