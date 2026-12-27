package com.blocksbound.engine.render;

import com.blocksbound.engine.world.Chunk;
import java.nio.ByteBuffer;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

final class DirectionalShadowMap implements AutoCloseable {
    private static final int RESOLUTION = 1024;
    private static final float HALF_EXTENT = 120.0f;
    private static final float LIGHT_DISTANCE = 120.0f;

    private final Shader depthShader;
    private final int framebuffer;
    private final int depthTexture;
    private final int lightSpaceLocation;
    private final int modelLocation;
    private final Vector3f lightDirection = new Vector3f(-0.4f, 0.75f, -0.5f).normalize();
    private final Matrix4f lightSpaceMatrix = new Matrix4f();
    private final Matrix4f modelMatrix = new Matrix4f();

    DirectionalShadowMap() {
        String vertexSource = """
            #version 330 core
            layout(location = 0) in vec3 aPos;
            layout(location = 2) in float aMaterial;
            uniform mat4 uLightSpaceMatrix;
            uniform mat4 uModel;
            out float vMaterial;
            void main() {
                vMaterial = aMaterial;
                gl_Position = uLightSpaceMatrix * uModel * vec4(aPos, 1.0);
            }
            """;
        String fragmentSource = """
            #version 330 core
            in float vMaterial;
            void main() {
                if (vMaterial > 0.5) {
                    discard;
                }
            }
            """;
        depthShader = new Shader(vertexSource, fragmentSource);
        lightSpaceLocation = depthShader.getUniformLocation("uLightSpaceMatrix");
        modelLocation = depthShader.getUniformLocation("uModel");
        framebuffer = GL30.glGenFramebuffers();
        depthTexture = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, depthTexture);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_DEPTH_COMPONENT24,
                RESOLUTION, RESOLUTION, 0, GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT, (ByteBuffer) null);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL13.GL_CLAMP_TO_BORDER);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL13.GL_CLAMP_TO_BORDER);
        GL11.glTexParameterfv(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_BORDER_COLOR,
                new float[] {1.0f, 1.0f, 1.0f, 1.0f});
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT,
                GL11.GL_TEXTURE_2D, depthTexture, 0);
        GL11.glDrawBuffer(GL11.GL_NONE);
        GL11.glReadBuffer(GL11.GL_NONE);
        int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
        if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
            close();
            throw new IllegalStateException("Shadow map framebuffer is incomplete: 0x"
                    + Integer.toHexString(status));
        }
    }

    Matrix4f begin(Vector3f center) {
        Vector3f up = Math.abs(lightDirection.y) > 0.98f
                ? new Vector3f(0.0f, 0.0f, 1.0f)
                : new Vector3f(0.0f, 1.0f, 0.0f);
        Vector3f lightForward = new Vector3f(lightDirection).negate();
        Vector3f lightRight = lightForward.cross(up, new Vector3f()).normalize();
        Vector3f lightUp = lightRight.cross(lightForward, new Vector3f()).normalize();
        float texelWorldSize = HALF_EXTENT * 2.0f / RESOLUTION;
        float centerRight = center.dot(lightRight);
        float centerUp = center.dot(lightUp);
        float snapRight = Math.round(centerRight / texelWorldSize) * texelWorldSize - centerRight;
        float snapUp = Math.round(centerUp / texelWorldSize) * texelWorldSize - centerUp;
        Vector3f snappedCenter = new Vector3f(center)
                .fma(snapRight, lightRight)
                .fma(snapUp, lightUp);
        Vector3f lightPosition = new Vector3f(snappedCenter).fma(LIGHT_DISTANCE, lightDirection);
        Matrix4f lightView = new Matrix4f().lookAt(lightPosition, snappedCenter, up);
        lightSpaceMatrix.identity()
                .ortho(-HALF_EXTENT, HALF_EXTENT, -HALF_EXTENT, HALF_EXTENT, 0.1f, 240.0f)
                .mul(lightView);

        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GL11.glViewport(0, 0, RESOLUTION, RESOLUTION);
        GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
        depthShader.use();
        GL20.glUniformMatrix4fv(lightSpaceLocation, false, lightSpaceMatrix.get(new float[16]));
        return lightSpaceMatrix;
    }

    void renderChunk(Mesh mesh, int chunkX, int chunkZ) {
        modelMatrix.identity().translation(chunkX * (float) Chunk.SIZE, 0.0f, chunkZ * (float) Chunk.SIZE);
        GL20.glUniformMatrix4fv(modelLocation, false, modelMatrix.get(new float[16]));
        mesh.render();
    }

    void end(int viewportWidth, int viewportHeight) {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
        GL11.glViewport(0, 0, viewportWidth, viewportHeight);
    }

    int getDepthTexture() {
        return depthTexture;
    }

    @Override
    public void close() {
        depthShader.close();
        GL11.glDeleteTextures(depthTexture);
        GL30.glDeleteFramebuffers(framebuffer);
    }
}
