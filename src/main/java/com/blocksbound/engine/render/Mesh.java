package com.blocksbound.engine.render;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

public class Mesh implements AutoCloseable {
    private static final int BASIC_STRIDE = 6;
    private static final int WORLD_STRIDE = 8;

    private final int vaoId;
    private final int vboId;
    private final int stride;
    private int vertexCount;
    private final int primitive;

    public Mesh(float[] vertices) {
        this(vertices, GL11.GL_TRIANGLES);
    }

    public Mesh(float[] vertices, int primitive) {
        this(vertices, primitive, BASIC_STRIDE);
    }

    public Mesh(float[] vertices, int primitive, int stride) {
        if ((stride != BASIC_STRIDE && stride != WORLD_STRIDE) || vertices.length % stride != 0) {
            throw new IllegalArgumentException("Vertex data must contain position and color values");
        }
        this.stride = stride;
        this.primitive = primitive;
        vaoId = GL30.glGenVertexArrays();
        vboId = GL15.glGenBuffers();

        GL30.glBindVertexArray(vaoId);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vboId);
        GL15.glBufferData(GL15.GL_ARRAY_BUFFER, vertices, GL15.GL_STATIC_DRAW);

        GL20.glEnableVertexAttribArray(0);
        GL20.glVertexAttribPointer(0, 3, GL20.GL_FLOAT, false, stride * Float.BYTES, 0L);
        GL20.glEnableVertexAttribArray(1);
        GL20.glVertexAttribPointer(1, 3, GL20.GL_FLOAT, false, stride * Float.BYTES, 3L * Float.BYTES);
        if (stride == WORLD_STRIDE) {
            GL20.glEnableVertexAttribArray(2);
            GL20.glVertexAttribPointer(2, 1, GL20.GL_FLOAT, false, stride * Float.BYTES, 6L * Float.BYTES);
            GL20.glEnableVertexAttribArray(3);
            GL20.glVertexAttribPointer(3, 1, GL20.GL_FLOAT, false, stride * Float.BYTES, 7L * Float.BYTES);
        }

        GL30.glBindVertexArray(0);
        vertexCount = vertices.length / stride;
    }

    public void render() {
        GL30.glBindVertexArray(vaoId);
        if (stride == BASIC_STRIDE) {
            GL20.glVertexAttrib1f(2, 0.0f);
            GL20.glVertexAttrib1f(3, 1.0f);
        }
        GL11.glDrawArrays(primitive, 0, vertexCount);
    }

    public void updateVertices(float[] vertices) {
        if (vertices.length % stride != 0) {
            throw new IllegalArgumentException("Vertex data does not match the mesh stride");
        }
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vboId);
        GL15.glBufferData(GL15.GL_ARRAY_BUFFER, vertices, GL15.GL_DYNAMIC_DRAW);
        vertexCount = vertices.length / stride;
    }

    @Override
    public void close() {
        GL15.glDeleteBuffers(vboId);
        GL30.glDeleteVertexArrays(vaoId);
    }
}
