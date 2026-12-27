package com.blocksbound.engine.render;

import com.blocksbound.engine.core.DayNightCycle;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;

final class SkyRenderer implements AutoCloseable {
    private final Shader shader;
    private final HdrEnvironment environment;
    private final int vertexArray;
    private final int inverseProjectionLocation;
    private final int inverseViewLocation;
    private final int lightSpaceLocation;
    private final int environmentLocation;
    private final int shadowMapLocation;
    private final int sunDirectionLocation;
    private final int sunIntensityLocation;
    private final Vector3f sunDirection = new Vector3f();
    private float daylight;
    private float sunIntensity;
    private float animationTime;
    private double lastEnvironmentUpdate = -1.0;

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
            uniform mat4 uLightSpaceMatrix;
            uniform samplerCube uEnvironment;
            uniform sampler2D uShadowMap;
            uniform vec3 uSunDirection;
            uniform float uSunIntensity;
            float lightVisibility(vec3 worldPosition) {
                vec4 shadowPosition = uLightSpaceMatrix * vec4(worldPosition, 1.0);
                vec3 projected = shadowPosition.xyz / shadowPosition.w * 0.5 + 0.5;
                if (projected.z < 0.0 || projected.z > 1.0
                        || any(lessThan(projected.xy, vec2(0.0)))
                        || any(greaterThan(projected.xy, vec2(1.0)))) {
                    return 1.0;
                }
                float shadowDepth = texture(uShadowMap, projected.xy).r;
                return projected.z - 0.0025 <= shadowDepth ? 1.0 : 0.0;
            }
            void main() {
                vec2 ndc = vUv * 2.0 - 1.0;
                vec4 viewRay = uInverseProjection * vec4(ndc, -1.0, 1.0);
                vec3 ray = normalize((uInverseView * vec4(normalize(viewRay.xyz / viewRay.w), 0.0)).xyz);
                vec3 hdrColor = texture(uEnvironment, ray).rgb;
                if (uSunIntensity > 0.001) {
                    const int steps = 8;
                    float visibility = 0.0;
                    vec3 cameraPosition = (uInverseView * vec4(0.0, 0.0, 0.0, 1.0)).xyz;
                    for (int sampleIndex = 0; sampleIndex < steps; sampleIndex++) {
                        float distanceAlongRay = (float(sampleIndex) + 0.5) * 9.0;
                        vec3 samplePosition = cameraPosition + ray * distanceAlongRay;
                        visibility += lightVisibility(samplePosition);
                    }
                    float phase = pow(max(dot(ray, normalize(uSunDirection)), 0.0), 20.0);
                    float scattering = visibility / float(steps)
                        * (1.0 - exp(-72.0 * 0.012)) * phase * uSunIntensity * 0.14;
                    hdrColor += vec3(1.0, 0.82, 0.64) * scattering;
                }
                vec3 mappedColor = hdrColor / (hdrColor + vec3(1.0));
                mappedColor = pow(mappedColor, vec3(1.0 / 2.2));
                FragColor = vec4(mappedColor, 1.0);
            }
            """;
        shader = new Shader(vertexSource, fragmentSource);
        inverseProjectionLocation = shader.getUniformLocation("uInverseProjection");
        inverseViewLocation = shader.getUniformLocation("uInverseView");
        lightSpaceLocation = shader.getUniformLocation("uLightSpaceMatrix");
        environmentLocation = shader.getUniformLocation("uEnvironment");
        shadowMapLocation = shader.getUniformLocation("uShadowMap");
        sunDirectionLocation = shader.getUniformLocation("uSunDirection");
        sunIntensityLocation = shader.getUniformLocation("uSunIntensity");
        environment = new HdrEnvironment();
        vertexArray = GL30.glGenVertexArrays();
        GL11.glEnable(GL32.GL_TEXTURE_CUBE_MAP_SEAMLESS);
        update(0.0f, 0.0);
    }

    void update(float deltaSeconds, double elapsedSeconds) {
        animationTime += deltaSeconds;
        sunDirection.set(DayNightCycle.sunDirection(elapsedSeconds));
        daylight = DayNightCycle.daylight(sunDirection.y);
        sunIntensity = daylight;
        if (lastEnvironmentUpdate < 0.0 || elapsedSeconds - lastEnvironmentUpdate >= 0.25) {
            environment.update(sunDirection, daylight, elapsedSeconds + animationTime * 0.02);
            lastEnvironmentUpdate = elapsedSeconds;
        }
    }

    void render(Camera camera, Matrix4f lightSpaceMatrix, int shadowTexture) {
        render(camera.getProjectionMatrix(), camera.getViewMatrix(), lightSpaceMatrix, shadowTexture);
    }

    void render(Matrix4f projectionMatrix, Matrix4f viewMatrix,
            Matrix4f lightSpaceMatrix, int shadowTexture) {
        Matrix4f inverseProjection = new Matrix4f(projectionMatrix).invert();
        Matrix4f inverseView = new Matrix4f(viewMatrix).invert();
        shader.use();
        GL20.glUniformMatrix4fv(inverseProjectionLocation, false, inverseProjection.get(new float[16]));
        GL20.glUniformMatrix4fv(inverseViewLocation, false, inverseView.get(new float[16]));
        GL20.glUniformMatrix4fv(lightSpaceLocation, false, lightSpaceMatrix.get(new float[16]));
        GL20.glUniform3f(sunDirectionLocation, sunDirection.x, sunDirection.y, sunDirection.z);
        GL20.glUniform1f(sunIntensityLocation, sunIntensity);
        GL20.glUniform1i(shadowMapLocation, 1);
        GL20.glUniform1i(environmentLocation, 2);
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, shadowTexture);
        GL13.glActiveTexture(GL13.GL_TEXTURE2);
        GL11.glBindTexture(GL13.GL_TEXTURE_CUBE_MAP, environment.getTexture());
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(false);
        GL30.glBindVertexArray(vertexArray);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
        GL11.glDepthMask(true);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
    }

    Vector3f getSunDirection() {
        return new Vector3f(sunDirection);
    }

    Vector3f getAmbientColor() {
        return environment.getAmbientColor();
    }

    float getSunIntensity() {
        return sunIntensity;
    }

    @Override
    public void close() {
        shader.close();
        environment.close();
        GL30.glDeleteVertexArrays(vertexArray);
    }
}
