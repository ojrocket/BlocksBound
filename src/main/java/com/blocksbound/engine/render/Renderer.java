package com.blocksbound.engine.render;

import com.blocksbound.engine.core.Game;
import com.blocksbound.engine.window.Window;
import com.blocksbound.engine.world.BlockDrop;
import com.blocksbound.engine.world.BlockHit;
import com.blocksbound.engine.world.Chunk;
import com.blocksbound.engine.world.ChunkMesher;
import com.blocksbound.engine.world.BlockType;
import com.blocksbound.engine.world.TerrainGenerator;
import com.blocksbound.engine.world.World;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

public class Renderer {
    private static final int GL_PROGRAM_POINT_SIZE = 0x8642;
    private static final int HOTBAR_SLOT_COUNT = 10;
    private static final float HOTBAR_SLOT_SIZE = 0.105f;
    private static final float HOTBAR_SLOT_GAP = 0.006f;
    private static final float HOTBAR_BOTTOM = -0.93f;

    private final Window window;
    private final Camera camera = new Camera();
    private final Matrix4f modelMatrix = new Matrix4f();
    private final Map<Long, Mesh> chunkMeshes = new HashMap<>();
    private final Map<BlockType, Mesh> droppedBlockMeshes = new EnumMap<>(BlockType.class);
    private final Map<Integer, Mesh> digitMeshes = new HashMap<>();
    private final Map<Character, Mesh> debugGlyphMeshes = new HashMap<>();
    private final Map<Character, Mesh> fontMeshes = new HashMap<>();
    private final Vector3f debugPosition = new Vector3f();
    private final WaterParticles waterParticles = new WaterParticles();
    private Shader shader;
    private SkyRenderer skyRenderer;
    private DirectionalShadowMap shadowMap;
    private PlanarReflectionBuffer reflectionBuffer;
    private Mesh particleMesh;
    private Mesh blockHighlight;
    private Mesh crosshair;
    private Mesh crosshairOutline;
    private Mesh breakProgressBackground;
    private Mesh breakProgressFill;
    private Mesh hotbarPanel;
    private Mesh hotbarSlotBackground;
    private Mesh hotbarSelectedBackground;
    private Mesh hotbarSlotBorder;
    private Mesh hotbarSelection;
    private Mesh uiPanel;
    private Mesh uiButton;
    private BlockType[] hotbarBlocks = new BlockType[HOTBAR_SLOT_COUNT];
    private int[] hotbarCounts = new int[HOTBAR_SLOT_COUNT];
    private int selectedHotbarSlot;
    private int projectionLocation;
    private int viewLocation;
    private int modelLocation;
    private int lightSpaceLocation;
    private int reflectionMatrixLocation;
    private int shadowMapLocation;
    private int reflectionTextureLocation;
    private int sunDirectionLocation;
    private int ambientColorLocation;
    private int sunIntensityLocation;
    private int shadowStrengthLocation;
    private int reflectionPassLocation;
    private int waterPlaneLocation;
    private int worldPassLocation;
    private int particlePassLocation;
    private int timeLocation;
    private int cameraPositionLocation;
    private float visualTime;
    private float breakProgress;
    private World renderedWorld;
    private boolean debugCoordinatesVisible;
    private boolean hudVisible;

    public Renderer(Window window) {
        this.window = window;
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glClearColor(0.48f, 0.72f, 0.91f, 1.0f);
    }

    public void init() {
        String vertexSource = """
            #version 330 core
            layout(location = 0) in vec3 aPos;
            layout(location = 1) in vec3 aColor;
            layout(location = 2) in float aMaterial;
            layout(location = 3) in float aOcclusion;
            uniform mat4 uProjection;
            uniform mat4 uView;
            uniform mat4 uModel;
            uniform mat4 uLightSpaceMatrix;
            uniform mat4 uReflectionMatrix;
            uniform bool uParticlePass;
            out vec3 vColor;
            out vec3 vWorldPosition;
            out vec4 vReflectionPosition;
            out float vMaterial;
            out float vOcclusion;
            void main() {
                vec4 worldPosition = uModel * vec4(aPos, 1.0);
                vColor = aColor;
                vWorldPosition = worldPosition.xyz;
                vReflectionPosition = uReflectionMatrix * worldPosition;
                vMaterial = aMaterial;
                vOcclusion = aOcclusion;
                gl_PointSize = uParticlePass ? 7.0 : 1.0;
                gl_Position = uProjection * uView * worldPosition;
            }
            """;

        String fragmentSource = """
            #version 330 core
            in vec3 vColor;
            in vec3 vWorldPosition;
            in vec4 vReflectionPosition;
            in float vMaterial;
            in float vOcclusion;
            out vec4 FragColor;
            uniform mat4 uLightSpaceMatrix;
            uniform sampler2D uShadowMap;
            uniform sampler2D uReflectionTexture;
            uniform bool uWorldPass;
            uniform bool uParticlePass;
            uniform bool uReflectionPass;
            uniform float uTime;
            uniform float uWaterPlane;
            uniform vec3 uCameraPosition;
            uniform vec3 uSunDirection;
            uniform vec3 uAmbientColor;
            uniform float uSunIntensity;
            uniform float uShadowStrength;
            float hash(vec3 p) {
                p = fract(p * 0.3183099 + vec3(0.1));
                p *= 17.0;
                return fract(p.x * p.y * p.z * (p.x + p.y + p.z));
            }
            float noise(vec3 p) {
                vec3 cell = floor(p);
                vec3 f = fract(p);
                f = f * f * (3.0 - 2.0 * f);
                float a = hash(cell);
                float b = hash(cell + vec3(1.0, 0.0, 0.0));
                float c = hash(cell + vec3(0.0, 1.0, 0.0));
                float d = hash(cell + vec3(1.0, 1.0, 0.0));
                float e = hash(cell + vec3(0.0, 0.0, 1.0));
                float f1 = hash(cell + vec3(1.0, 0.0, 1.0));
                float g = hash(cell + vec3(0.0, 1.0, 1.0));
                float h = hash(cell + vec3(1.0, 1.0, 1.0));
                return mix(mix(mix(a, b, f.x), mix(c, d, f.x), f.y),
                    mix(mix(e, f1, f.x), mix(g, h, f.x), f.y), f.z);
            }
            float surfaceNoise(vec3 p) {
                float value = 0.0;
                float amplitude = 0.5;
                for (int octave = 0; octave < 3; octave++) {
                    value += noise(p) * amplitude;
                    p *= 2.03;
                    amplitude *= 0.5;
                }
                return value;
            }
            float shadowVisibility(vec3 surfaceNormal) {
                vec3 lightDirection = normalize(uSunDirection);
                float normalLight = dot(surfaceNormal, lightDirection);
                float normalOffset = 0.02 + 0.06 * (1.0 - abs(normalLight));
                vec3 offsetDirection = normalLight >= 0.0 ? surfaceNormal : -surfaceNormal;
                vec3 shadowWorldPosition = vWorldPosition + offsetDirection * normalOffset;
                vec4 shadowPosition = uLightSpaceMatrix * vec4(shadowWorldPosition, 1.0);
                vec3 projected = shadowPosition.xyz / shadowPosition.w;
                projected = projected * 0.5 + 0.5;
                if (projected.z < 0.0 || projected.z > 1.0 || any(lessThan(projected.xy, vec2(0.0)))
                        || any(greaterThan(projected.xy, vec2(1.0)))) {
                    return 1.0;
                }
                float bias = 0.00045 + 0.00105 * (1.0 - max(normalLight, 0.0));
                vec2 texelSize = 1.0 / vec2(textureSize(uShadowMap, 0));
                float occlusion = 0.0;
                for (int x = -1; x <= 1; x++) {
                    for (int y = -1; y <= 1; y++) {
                        float nearestDepth = texture(uShadowMap,
                            projected.xy + vec2(float(x), float(y)) * texelSize * 1.5).r;
                        float depthDifference = projected.z - nearestDepth;
                        occlusion += smoothstep(bias - 0.00035, bias + 0.00035, depthDifference);
                    }
                }
                return 1.0 - occlusion / 9.0;
            }
            void main() {
                if (uReflectionPass && (vMaterial > 0.5 || vWorldPosition.y < uWaterPlane)) {
                    discard;
                }
                if (uParticlePass) {
                    if (length(gl_PointCoord - vec2(0.5)) > 0.5) {
                        discard;
                    }
                }
                vec3 color = vColor;
                if (uWorldPass) {
                    float textureNoise = surfaceNoise(vWorldPosition * 0.23);
                    color *= mix(0.92, 1.08, textureNoise);
                    color *= vOcclusion;
                    color *= uAmbientColor;
                    vec3 viewDirection = normalize(uCameraPosition - vWorldPosition);
                    vec3 derivativeNormal = cross(dFdx(vWorldPosition), dFdy(vWorldPosition));
                    float normalLengthSquared = dot(derivativeNormal, derivativeNormal);
                    vec3 surfaceNormal = normalLengthSquared > 1e-8
                        ? derivativeNormal * inversesqrt(normalLengthSquared) : vec3(0.0, 1.0, 0.0);
                    if (dot(surfaceNormal, viewDirection) < 0.0) {
                        surfaceNormal = -surfaceNormal;
                    }
                    float sunlightVisibility = 1.0;
                    if (uShadowStrength > 0.0) {
                        sunlightVisibility = shadowVisibility(surfaceNormal);
                        float sunFacing = max(dot(surfaceNormal, normalize(uSunDirection)), 0.0);
                        float shadowAmount = 0.24 * uShadowStrength * sunFacing
                            * (1.0 - sunlightVisibility);
                        color *= 1.0 - shadowAmount;
                    }
                    if (vMaterial > 0.1 && vMaterial < 0.5) {
                        vec3 lightDirection = normalize(uSunDirection);
                        float backLighting = pow(max(dot(-surfaceNormal, lightDirection), 0.0), 1.4);
                        float forwardScattering = pow(max(dot(-lightDirection, viewDirection), 0.0), 3.0);
                        float transmission = backLighting * forwardScattering * uSunIntensity
                            * mix(0.35, 1.0, sunlightVisibility) * vOcclusion;
                        color += vec3(0.20, 0.46, 0.12) * transmission * 0.55;
                    }
                    if (vMaterial > 0.5) {
                        float roughness = mix(0.07, 0.25,
                            surfaceNoise(vWorldPosition * 1.7 + vec3(uTime * 0.08)));
                        float ripple = sin(vWorldPosition.x * 2.4 + uTime * 1.7)
                            * sin(vWorldPosition.z * 2.1 - uTime * 1.2);
                        vec3 viewDirection = normalize(uCameraPosition - vWorldPosition);
                        vec3 lightDirection = normalize(uSunDirection);
                        vec3 halfDirection = normalize(viewDirection + lightDirection);
                        float fresnel = pow(1.0 - max(dot(viewDirection, vec3(0.0, 1.0, 0.0)), 0.0), 3.0);
                        float specular = pow(max(dot(vec3(0.0, 1.0, 0.0), halfDirection), 0.0),
                            mix(110.0, 24.0, roughness)) * uSunIntensity;
                        if (vMaterial < 1.5) {
                            vec2 reflectionUv = vReflectionPosition.xy / vReflectionPosition.w * 0.5 + 0.5;
                            vec2 distortion = vec2(
                                sin(vWorldPosition.x * 2.4 + uTime * 1.3),
                                cos(vWorldPosition.z * 2.1 - uTime * 1.1)) * 0.004;
                            vec3 reflectedColor = texture(uReflectionTexture,
                                clamp(reflectionUv + distortion, vec2(0.0), vec2(1.0))).rgb;
                            float reflectionAmount = 0.28 + fresnel * 0.52;
                            if (any(lessThan(reflectionUv, vec2(0.0)))
                                    || any(greaterThan(reflectionUv, vec2(1.0)))) {
                                reflectionAmount = 0.0;
                            }
                            color = mix(color, reflectedColor, reflectionAmount);
                        } else {
                            color = mix(color, vec3(0.34, 0.65, 0.88), 0.28 + fresnel * 0.2);
                        }
                        color += vec3(0.35, 0.48, 0.6) * ripple * 0.035;
                        color += vec3(0.9, 0.96, 1.0) * specular * (0.25 + 0.65 * (1.0 - roughness));
                    }
                }
                FragColor = vec4(color, 1.0);
            }
            """;

        shader = new Shader(vertexSource, fragmentSource);
        projectionLocation = shader.getUniformLocation("uProjection");
        viewLocation = shader.getUniformLocation("uView");
        modelLocation = shader.getUniformLocation("uModel");
        lightSpaceLocation = shader.getUniformLocation("uLightSpaceMatrix");
        reflectionMatrixLocation = shader.getUniformLocation("uReflectionMatrix");
        shadowMapLocation = shader.getUniformLocation("uShadowMap");
        reflectionTextureLocation = shader.getUniformLocation("uReflectionTexture");
        sunDirectionLocation = shader.getUniformLocation("uSunDirection");
        ambientColorLocation = shader.getUniformLocation("uAmbientColor");
        sunIntensityLocation = shader.getUniformLocation("uSunIntensity");
        shadowStrengthLocation = shader.getUniformLocation("uShadowStrength");
        reflectionPassLocation = shader.getUniformLocation("uReflectionPass");
        waterPlaneLocation = shader.getUniformLocation("uWaterPlane");
        worldPassLocation = shader.getUniformLocation("uWorldPass");
        particlePassLocation = shader.getUniformLocation("uParticlePass");
        timeLocation = shader.getUniformLocation("uTime");
        cameraPositionLocation = shader.getUniformLocation("uCameraPosition");
        skyRenderer = new SkyRenderer();
        shadowMap = new DirectionalShadowMap();
        reflectionBuffer = new PlanarReflectionBuffer();
        GL11.glEnable(GL_PROGRAM_POINT_SIZE);
        blockHighlight = new Mesh(createBlockOutline(), GL11.GL_LINES);
        for (BlockType type : BlockType.values()) {
            if (type.isSolid()) {
                droppedBlockMeshes.put(type,
                        new Mesh(ChunkMesher.buildBlockCube(type), GL11.GL_TRIANGLES, 8));
            }
        }
        crosshairOutline = new Mesh(createCrosshair(0.015f, 0.004f, 0.025f, 0.0f, 0.0f, 0.0f),
                GL11.GL_LINES);
        crosshair = new Mesh(createCrosshair(0.015f, 0.004f, 0.025f, 1.0f, 1.0f, 1.0f),
                GL11.GL_LINES);
        breakProgressBackground = new Mesh(createBar(-0.035f, -0.028f, 0.035f, -0.022f,
                0.08f, 0.08f, 0.08f));
        breakProgressFill = new Mesh(createBar(-0.035f, -0.028f, 0.035f, -0.022f,
                0.35f, 0.9f, 0.3f));
        hotbarPanel = new Mesh(createBar(-0.5f, -0.5f, 0.5f, 0.5f,
                0.035f, 0.045f, 0.06f));
        hotbarSlotBackground = new Mesh(createBar(-0.5f, -0.5f, 0.5f, 0.5f,
                0.12f, 0.15f, 0.18f));
        hotbarSelectedBackground = new Mesh(createBar(-0.5f, -0.5f, 0.5f, 0.5f,
                0.28f, 0.22f, 0.09f));
        hotbarSlotBorder = new Mesh(createRectangleOutline(0.36f, 0.42f, 0.48f), GL11.GL_LINES);
        hotbarSelection = new Mesh(createRectangleOutline(1.0f, 0.78f, 0.22f), GL11.GL_LINES);
        for (int digit = 0; digit <= 9; digit++) {
            digitMeshes.put(digit, new Mesh(createDigit(digit), GL11.GL_LINES));
        }
        for (char character : "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789".toCharArray()) {
            fontMeshes.put(character, new Mesh(createFontGlyph(character), GL11.GL_TRIANGLES));
        }
        uiPanel = new Mesh(createBar(-0.5f, -0.5f, 0.5f, 0.5f, 0.035f, 0.045f, 0.06f));
        uiButton = new Mesh(createBar(-0.5f, -0.5f, 0.5f, 0.5f, 0.12f, 0.15f, 0.18f));
        debugGlyphMeshes.put('-', new Mesh(createLineGlyph(new float[] {
            -0.5f, 0.0f, 0.5f, 0.0f
        }, 1.0f, 1.0f, 1.0f), GL11.GL_LINES));
        debugGlyphMeshes.put('.', new Mesh(createLineGlyph(new float[] {
            -0.08f, -0.42f, 0.08f, -0.42f
        }, 1.0f, 1.0f, 1.0f), GL11.GL_LINES));
        debugGlyphMeshes.put('X', new Mesh(createLineGlyph(new float[] {
            -0.42f, 0.45f, 0.42f, -0.45f,
            -0.42f, -0.45f, 0.42f, 0.45f
        }, 1.0f, 0.34f, 0.30f), GL11.GL_LINES));
        debugGlyphMeshes.put('Y', new Mesh(createLineGlyph(new float[] {
            -0.42f, 0.45f, 0.0f, 0.0f,
            0.42f, 0.45f, 0.0f, 0.0f,
            0.0f, 0.0f, 0.0f, -0.45f
        }, 0.40f, 1.0f, 0.45f), GL11.GL_LINES));
        debugGlyphMeshes.put('Z', new Mesh(createLineGlyph(new float[] {
            -0.42f, 0.45f, 0.42f, 0.45f,
            0.42f, 0.45f, -0.42f, -0.45f,
            -0.42f, -0.45f, 0.42f, -0.45f
        }, 0.38f, 0.65f, 1.0f), GL11.GL_LINES));
    }

    public void render(Game game, float alpha) {
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        int width = window.getWidth();
        int height = window.getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        GL11.glViewport(0, 0, width, height);
        shader.use();
        GL20.glUniform1i(worldPassLocation, 0);
        GL20.glUniform1i(particlePassLocation, 0);
        GL20.glUniform1i(reflectionPassLocation, 0);
        camera.updateProjection(width, height);
        camera.updateView();
        GL20.glUniformMatrix4fv(projectionLocation, false, camera.getProjectionMatrix().get(new float[16]));
        GL20.glUniformMatrix4fv(viewLocation, false, camera.getViewMatrix().get(new float[16]));
        game.render();
        if (hudVisible) {
            renderCrosshair(width, height, breakProgress);
        }
    }

    public void renderWorld(World world, int centerChunkX, int centerChunkZ, int renderRadius,
            Optional<BlockHit> highlightedBlock, float breakProgress, BlockType[] hotbarBlocks,
            int[] hotbarCounts, int selectedHotbarSlot) {
        if (hotbarBlocks.length != HOTBAR_SLOT_COUNT || hotbarCounts.length != HOTBAR_SLOT_COUNT
                || selectedHotbarSlot < 0 || selectedHotbarSlot >= HOTBAR_SLOT_COUNT) {
            throw new IllegalArgumentException("Hotbar must contain ten slots and a valid selection");
        }

        this.breakProgress = Math.max(0.0f, Math.min(1.0f, breakProgress));
        this.hotbarBlocks = hotbarBlocks.clone();
        this.hotbarCounts = hotbarCounts.clone();
        this.selectedHotbarSlot = selectedHotbarSlot;
        shader.use();
        GL20.glUniform1i(worldPassLocation, 1);
        GL20.glUniform1i(particlePassLocation, 0);
        GL20.glUniform1f(timeLocation, visualTime);
        Vector3f cameraPosition = camera.getPosition();
        GL20.glUniform3f(cameraPositionLocation, cameraPosition.x, cameraPosition.y, cameraPosition.z);
        setWorldLightingUniforms();
        if (renderedWorld != world) {
            for (Mesh mesh : chunkMeshes.values()) {
                mesh.close();
            }
            chunkMeshes.clear();
            renderedWorld = world;
        }
        Iterator<Map.Entry<Long, Mesh>> iterator = chunkMeshes.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Long, Mesh> entry = iterator.next();
            int chunkX = World.unpackChunkX(entry.getKey());
            int chunkZ = World.unpackChunkZ(entry.getKey());
            if (Math.abs(chunkX - centerChunkX) > renderRadius
                    || Math.abs(chunkZ - centerChunkZ) > renderRadius) {
                entry.getValue().close();
                iterator.remove();
            }
        }
        for (Map.Entry<Long, Chunk> entry : world.getLoadedChunks()) {
            long key = entry.getKey();
            int chunkX = World.unpackChunkX(key);
            int chunkZ = World.unpackChunkZ(key);
            if (Math.abs(chunkX - centerChunkX) > renderRadius
                    || Math.abs(chunkZ - centerChunkZ) > renderRadius) {
                continue;
            }
            Chunk chunk = entry.getValue();
            Mesh mesh = chunkMeshes.get(key);
            if (chunk.isDirty() || mesh == null) {
                if (mesh != null) {
                    mesh.close();
                }
                mesh = new Mesh(ChunkMesher.build(world, chunkX, chunkZ, chunk), GL11.GL_TRIANGLES, 8);
                chunkMeshes.put(key, mesh);
                chunk.markClean();
            }
        }

        Matrix4f lightSpaceMatrix = renderShadowPass(world, centerChunkX, centerChunkZ, renderRadius);
        skyRenderer.render(camera, lightSpaceMatrix, shadowMap.getDepthTexture());
        shader.use();
        Matrix4f reflectionMatrix = renderReflectionPass(world, centerChunkX, centerChunkZ, renderRadius,
                lightSpaceMatrix, window.getWidth(), window.getHeight());
        shader.use();
        GL20.glUniformMatrix4fv(projectionLocation, false, camera.getProjectionMatrix().get(new float[16]));
        GL20.glUniformMatrix4fv(viewLocation, false, camera.getViewMatrix().get(new float[16]));
        GL20.glUniformMatrix4fv(lightSpaceLocation, false, lightSpaceMatrix.get(new float[16]));
        GL20.glUniformMatrix4fv(reflectionMatrixLocation, false, reflectionMatrix.get(new float[16]));
        GL20.glUniform1i(worldPassLocation, 1);
        GL20.glUniform1i(particlePassLocation, 0);
        GL20.glUniform1i(reflectionPassLocation, 0);
        GL20.glUniform1f(timeLocation, visualTime);
        GL20.glUniform3f(cameraPositionLocation, cameraPosition.x, cameraPosition.y, cameraPosition.z);
        setWorldLightingUniforms();
        GL20.glUniform1i(shadowMapLocation, 1);
        GL20.glUniform1i(reflectionTextureLocation, 0);
        GL20.glUniform1f(waterPlaneLocation, TerrainGenerator.SEA_LEVEL + 1.0f);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, reflectionBuffer.getColorTexture());
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, shadowMap.getDepthTexture());
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        for (Map.Entry<Long, Chunk> entry : world.getLoadedChunks()) {
            long key = entry.getKey();
            int chunkX = World.unpackChunkX(key);
            int chunkZ = World.unpackChunkZ(key);
            if (Math.abs(chunkX - centerChunkX) > renderRadius
                    || Math.abs(chunkZ - centerChunkZ) > renderRadius) {
                continue;
            }
            modelMatrix.identity().translation(chunkX * (float) Chunk.SIZE, 0.0f,
                    chunkZ * (float) Chunk.SIZE);
            GL20.glUniformMatrix4fv(modelLocation, false, modelMatrix.get(new float[16]));
            chunkMeshes.get(key).render();
        }
        for (BlockDrop drop : world.getDroppedBlocks()) {
            int dropChunkX = Math.floorDiv((int) Math.floor(drop.x()), Chunk.SIZE);
            int dropChunkZ = Math.floorDiv((int) Math.floor(drop.z()), Chunk.SIZE);
            if (Math.abs(dropChunkX - centerChunkX) > renderRadius
                    || Math.abs(dropChunkZ - centerChunkZ) > renderRadius) {
                continue;
            }
            modelMatrix.identity().translation(drop.x() - 0.15f, drop.y() - 0.15f, drop.z() - 0.15f)
                    .scale(0.3f);
            GL20.glUniformMatrix4fv(modelLocation, false, modelMatrix.get(new float[16]));
            droppedBlockMeshes.get(drop.type()).render();
        }
        GL20.glUniform1i(worldPassLocation, 0);
        renderWaterParticles();
        highlightedBlock.ifPresent(this::renderBlockHighlight);
        hudVisible = true;
    }

    private Matrix4f renderShadowPass(World world, int centerChunkX, int centerChunkZ, int renderRadius) {
        Matrix4f lightSpaceMatrix = shadowMap.begin(camera.getPosition(), skyRenderer.getSunDirection());
        try {
            for (Map.Entry<Long, Chunk> entry : world.getLoadedChunks()) {
                long key = entry.getKey();
                int chunkX = World.unpackChunkX(key);
                int chunkZ = World.unpackChunkZ(key);
                if (Math.abs(chunkX - centerChunkX) > renderRadius
                        || Math.abs(chunkZ - centerChunkZ) > renderRadius) {
                    continue;
                }
                Mesh mesh = chunkMeshes.get(key);
                if (mesh != null) {
                    shadowMap.renderChunk(mesh, chunkX, chunkZ);
                }
            }
        } finally {
            shadowMap.end(window.getWidth(), window.getHeight());
        }
        return lightSpaceMatrix;
    }

    private Matrix4f renderReflectionPass(World world, int centerChunkX, int centerChunkZ, int renderRadius,
            Matrix4f lightSpaceMatrix, int viewportWidth, int viewportHeight) {
        float waterPlane = TerrainGenerator.SEA_LEVEL + 1.0f;
        Matrix4f reflectionTransform = new Matrix4f()
                .translation(0.0f, waterPlane * 2.0f, 0.0f)
                .scale(1.0f, -1.0f, 1.0f);
        Matrix4f reflectedView = new Matrix4f(camera.getViewMatrix()).mul(reflectionTransform);
        Vector3f reflectedCameraPosition = new Vector3f(camera.getPosition()).mulPosition(reflectionTransform);
        Matrix4f reflectionMatrix = new Matrix4f(camera.getProjectionMatrix()).mul(reflectedView);

        reflectionBuffer.begin(viewportWidth, viewportHeight);
        try {
            skyRenderer.render(camera.getProjectionMatrix(), reflectedView,
                    lightSpaceMatrix, shadowMap.getDepthTexture());
            shader.use();
            GL20.glUniformMatrix4fv(projectionLocation, false,
                    camera.getProjectionMatrix().get(new float[16]));
            GL20.glUniformMatrix4fv(viewLocation, false, reflectedView.get(new float[16]));
            GL20.glUniformMatrix4fv(lightSpaceLocation, false, lightSpaceMatrix.get(new float[16]));
            GL20.glUniformMatrix4fv(reflectionMatrixLocation, false, reflectionMatrix.get(new float[16]));
            GL20.glUniform1i(worldPassLocation, 1);
            GL20.glUniform1i(particlePassLocation, 0);
            GL20.glUniform1i(reflectionPassLocation, 1);
            GL20.glUniform1f(timeLocation, visualTime);
            GL20.glUniform1f(waterPlaneLocation, waterPlane);
            GL20.glUniform3f(cameraPositionLocation, reflectedCameraPosition.x,
                    reflectedCameraPosition.y, reflectedCameraPosition.z);
            setWorldLightingUniforms();
            GL20.glUniform1i(shadowMapLocation, 1);
            GL20.glUniform1i(reflectionTextureLocation, 0);
            GL13.glActiveTexture(GL13.GL_TEXTURE1);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, shadowMap.getDepthTexture());
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glFrontFace(GL11.GL_CW);
            for (Map.Entry<Long, Chunk> entry : world.getLoadedChunks()) {
                long key = entry.getKey();
                int chunkX = World.unpackChunkX(key);
                int chunkZ = World.unpackChunkZ(key);
                if (Math.abs(chunkX - centerChunkX) > renderRadius
                        || Math.abs(chunkZ - centerChunkZ) > renderRadius) {
                    continue;
                }
                Mesh mesh = chunkMeshes.get(key);
                if (mesh != null) {
                    modelMatrix.identity().translation(chunkX * (float) Chunk.SIZE, 0.0f,
                            chunkZ * (float) Chunk.SIZE);
                    GL20.glUniformMatrix4fv(modelLocation, false, modelMatrix.get(new float[16]));
                    mesh.render();
                }
            }
            for (BlockDrop drop : world.getDroppedBlocks()) {
                int dropChunkX = Math.floorDiv((int) Math.floor(drop.x()), Chunk.SIZE);
                int dropChunkZ = Math.floorDiv((int) Math.floor(drop.z()), Chunk.SIZE);
                if (Math.abs(dropChunkX - centerChunkX) > renderRadius
                        || Math.abs(dropChunkZ - centerChunkZ) > renderRadius) {
                    continue;
                }
                modelMatrix.identity().translation(drop.x() - 0.15f, drop.y() - 0.15f, drop.z() - 0.15f)
                        .scale(0.3f);
                GL20.glUniformMatrix4fv(modelLocation, false, modelMatrix.get(new float[16]));
                droppedBlockMeshes.get(drop.type()).render();
            }
        } finally {
            GL11.glFrontFace(GL11.GL_CCW);
            reflectionBuffer.end(viewportWidth, viewportHeight);
        }
        return reflectionMatrix;
    }

    private void setWorldLightingUniforms() {
        Vector3f sunDirection = skyRenderer.getSunDirection();
        Vector3f ambientColor = skyRenderer.getAmbientColor();
        GL20.glUniform3f(sunDirectionLocation, sunDirection.x, sunDirection.y, sunDirection.z);
        GL20.glUniform3f(ambientColorLocation, ambientColor.x, ambientColor.y, ambientColor.z);
        GL20.glUniform1f(sunIntensityLocation, skyRenderer.getSunIntensity());
        GL20.glUniform1f(shadowStrengthLocation, skyRenderer.getSunIntensity());
    }

    public void updateVisualEffects(float deltaSeconds, double elapsedSeconds) {
        if (!Float.isFinite(deltaSeconds) || deltaSeconds < 0.0f
                || !Double.isFinite(elapsedSeconds) || elapsedSeconds < 0.0) {
            throw new IllegalArgumentException("Visual effect time must be finite and non-negative");
        }
        visualTime += deltaSeconds;
        skyRenderer.update(deltaSeconds, elapsedSeconds);
        waterParticles.update(deltaSeconds);
        if (particleMesh != null) {
            float[] vertices = waterParticles.buildVertices();
            if (vertices.length == 0) {
                particleMesh.close();
                particleMesh = null;
            } else {
                particleMesh.updateVertices(vertices);
            }
        }
    }

    public void spawnWaterSplash(Vector3f position) {
        waterParticles.spawnSplash(new Vector3f(position));
        float[] vertices = waterParticles.buildVertices();
        if (particleMesh == null) {
            particleMesh = new Mesh(vertices, GL11.GL_POINTS);
        } else {
            particleMesh.updateVertices(vertices);
        }
    }

    private void renderWaterParticles() {
        if (particleMesh == null) {
            return;
        }
        GL20.glUniform1i(particlePassLocation, 1);
        particleMesh.render();
        GL20.glUniform1i(particlePassLocation, 0);
    }

    public void renderTitleScreen(String message, boolean hasSavedWorld) {
        hudVisible = false;
        renderUiBackground();
        renderText("BLOCKSBOUND", 0.0f, 0.76f, 0.060f);
        renderButton("NEW WORLD", 0.05f);
        renderButton("REJOIN WORLD", -0.10f);
        renderButton("FULLSCREEN", -0.25f);
        renderButton("QUIT GAME", -0.40f);
        if (!hasSavedWorld) {
            renderText("NO SAVED WORLD", 0.0f, -0.54f, 0.026f);
        } else if (!message.isBlank()) {
            renderText(message, 0.0f, -0.54f, 0.026f);
        }
        finishUiOverlay();
    }

    public void renderPauseScreen() {
        hudVisible = false;
        renderUiBackground();
        renderText("PAUSED", 0.0f, 0.50f, 0.055f);
        renderButton("RESUME", 0.20f);
        renderButton("RETURN TO TITLE SCREEN", 0.05f);
        renderButton("SAVE AND QUIT", -0.10f);
        renderButton("QUIT GAME", -0.25f);
        finishUiOverlay();
    }

    public boolean isPointerOverButton(double x, double y, float centerY) {
        return x >= -0.36 && x <= 0.36 && y >= centerY - 0.055 && y <= centerY + 0.055;
    }

    public Camera getCamera() {
        return camera;
    }

    private void renderUiBackground() {
        shader.use();
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(false);
        GL20.glUniformMatrix4fv(projectionLocation, false, new Matrix4f().get(new float[16]));
        GL20.glUniformMatrix4fv(viewLocation, false, new Matrix4f().get(new float[16]));
        modelMatrix.identity().scale(1.0f, 1.0f, 1.0f);
        GL20.glUniformMatrix4fv(modelLocation, false, modelMatrix.get(new float[16]));
        uiPanel.render();
    }

    private void renderButton(String label, float centerY) {
        float aspectScale = (float) window.getHeight() / window.getWidth();
        modelMatrix.identity().translation(0.0f, centerY, 0.0f)
                .scale(0.72f * aspectScale, 0.11f, 1.0f);
        GL20.glUniformMatrix4fv(modelLocation, false, modelMatrix.get(new float[16]));
        uiButton.render();
        renderText(label, 0.0f, centerY - 0.022f, 0.021f);
    }

    private void finishUiOverlay() {
        GL11.glDepthMask(true);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
    }

    private void renderText(String text, float centerX, float centerY, float height) {
        float aspectScale = (float) window.getHeight() / window.getWidth();
        float characterWidth = height * 5.0f / 7.0f;
        float gap = height * 0.35f;
        float totalWidth = 0.0f;
        for (int index = 0; index < text.length(); index++) {
            totalWidth += text.charAt(index) == ' ' ? characterWidth * 0.65f : characterWidth;
            if (index + 1 < text.length()) {
                totalWidth += gap;
            }
        }
        float x = centerX - totalWidth * 0.5f;
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            float width = character == ' ' ? characterWidth * 0.65f : characterWidth;
            if (character != ' ') {
                Mesh glyph = fontMeshes.get(character);
                modelMatrix.identity().translation((x + width * 0.5f) * aspectScale, centerY, 0.1f)
                        .scale(width * aspectScale / 5.0f, height / 7.0f, 1.0f);
                GL20.glUniformMatrix4fv(modelLocation, false, modelMatrix.get(new float[16]));
                glyph.render();
            }
            x += width + gap;
        }
    }

    public void setDebugCoordinates(boolean visible, Vector3f position) {
        debugCoordinatesVisible = visible;
        if (visible) {
            debugPosition.set(position);
        }
    }

    private void renderBlockHighlight(BlockHit hit) {
        shader.use();
        float expansion = 0.003f;
        modelMatrix.identity()
                .translation(hit.x() - expansion, hit.y() - expansion, hit.z() - expansion)
                .scale(1.0f + expansion * 2.0f);
        GL20.glUniformMatrix4fv(modelLocation, false, modelMatrix.get(new float[16]));
        GL11.glLineWidth(2.0f);
        blockHighlight.render();
        GL11.glLineWidth(1.0f);
    }

    private void renderCrosshair(int width, int height, float breakProgress) {
        shader.use();
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(false);
        GL20.glUniformMatrix4fv(projectionLocation, false, new Matrix4f().get(new float[16]));
        GL20.glUniformMatrix4fv(viewLocation, false, new Matrix4f().get(new float[16]));
        modelMatrix.identity().scaling((float) height / width, 1.0f, 1.0f);
        GL20.glUniformMatrix4fv(modelLocation, false, modelMatrix.get(new float[16]));
        GL11.glLineWidth(4.0f);
        crosshairOutline.render();
        GL11.glLineWidth(2.0f);
        crosshair.render();
        GL11.glLineWidth(1.0f);
        if (breakProgress > 0.0f) {
            modelMatrix.identity().scaling((float) height / width, 1.0f, 1.0f);
            GL20.glUniformMatrix4fv(modelLocation, false, modelMatrix.get(new float[16]));
            breakProgressBackground.render();
            modelMatrix.identity()
                    .translation(-0.035f * ((float) height / width) * (1.0f - breakProgress), 0.0f, 0.0f)
                    .scaling((float) height / width * breakProgress, 1.0f, 1.0f);
            GL20.glUniformMatrix4fv(modelLocation, false, modelMatrix.get(new float[16]));
            breakProgressFill.render();
        }
        if (debugCoordinatesVisible) {
            renderDebugCoordinates(width);
        }
        renderHotbar(width);
        GL11.glDepthMask(true);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
    }

    private void renderDebugCoordinates(int width) {
        float aspectScale = (float) window.getHeight() / width;
        float panelWidth = 0.58f;
        float panelHeight = 0.205f;
        float margin = 0.018f * aspectScale;
        float left = -1.0f + margin;
        float top = 0.96f;
        float panelCenterX = left + panelWidth * aspectScale * 0.5f;
        float panelCenterY = top - panelHeight * 0.5f;
        modelMatrix.identity().translation(panelCenterX, panelCenterY, 0.0f)
                .scale(panelWidth * aspectScale, panelHeight, 1.0f);
        GL20.glUniformMatrix4fv(modelLocation, false, modelMatrix.get(new float[16]));
        hotbarPanel.render();

        float labelX = left + 0.035f * aspectScale;
        float valueX = left + 0.095f * aspectScale;
        float rowTop = top - 0.047f;
        float rowGap = 0.060f;
        String[] coordinates = {
            String.format(java.util.Locale.ROOT, "%.1f", debugPosition.x),
            String.format(java.util.Locale.ROOT, "%.1f", debugPosition.y),
            String.format(java.util.Locale.ROOT, "%.1f", debugPosition.z)
        };
        char[] axes = {'X', 'Y', 'Z'};
        for (int row = 0; row < axes.length; row++) {
            float centerY = rowTop - row * rowGap;
            renderDebugGlyph(axes[row], labelX, centerY, 0.025f * aspectScale, 0.030f);
            renderDebugText(coordinates[row], valueX, centerY, 0.018f, 0.030f, aspectScale);
        }
    }

    private void renderDebugText(String text, float startX, float centerY,
            float characterWidth, float characterHeight, float aspectScale) {
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            float x = startX + (index + 0.5f) * characterWidth * aspectScale;
            if (Character.isDigit(character)) {
                renderDigit(character - '0', x, centerY, characterWidth * aspectScale, characterHeight);
            } else {
                renderDebugGlyph(character, x, centerY, characterWidth * aspectScale, characterHeight);
            }
        }
    }

    private void renderDebugGlyph(char character, float centerX, float centerY, float width, float height) {
        Mesh glyph = debugGlyphMeshes.get(character);
        if (glyph == null) {
            throw new IllegalArgumentException("Unsupported debug text character: " + character);
        }
        modelMatrix.identity().translation(centerX, centerY, 0.0f).scale(width, height, 1.0f);
        GL20.glUniformMatrix4fv(modelLocation, false, modelMatrix.get(new float[16]));
        glyph.render();
    }

    private void renderHotbar(int width) {
        float aspectScale = (float) window.getHeight() / width;
        float totalWidth = HOTBAR_SLOT_COUNT * HOTBAR_SLOT_SIZE + (HOTBAR_SLOT_COUNT - 1) * HOTBAR_SLOT_GAP;
        float left = -totalWidth * 0.5f;
        float top = HOTBAR_BOTTOM + HOTBAR_SLOT_SIZE;
        float panelWidth = totalWidth + 0.026f;
        float panelHeight = HOTBAR_SLOT_SIZE + 0.032f;
        modelMatrix.identity()
                .translation(0.0f, HOTBAR_BOTTOM + HOTBAR_SLOT_SIZE * 0.5f, 0.0f)
                .scale(panelWidth * aspectScale, panelHeight, 1.0f);
        GL20.glUniformMatrix4fv(modelLocation, false, modelMatrix.get(new float[16]));
        hotbarPanel.render();

        for (int slot = 0; slot < HOTBAR_SLOT_COUNT; slot++) {
            float slotLeft = left + slot * (HOTBAR_SLOT_SIZE + HOTBAR_SLOT_GAP);
            float centerX = slotLeft + HOTBAR_SLOT_SIZE * 0.5f;
            float centerY = HOTBAR_BOTTOM + HOTBAR_SLOT_SIZE * 0.5f;
            modelMatrix.identity()
                    .translation(centerX * aspectScale, centerY, 0.0f)
                    .scale(HOTBAR_SLOT_SIZE * aspectScale, HOTBAR_SLOT_SIZE, 1.0f);
            GL20.glUniformMatrix4fv(modelLocation, false, modelMatrix.get(new float[16]));
            (slot == selectedHotbarSlot ? hotbarSelectedBackground : hotbarSlotBackground).render();

            modelMatrix.identity()
                    .translation(centerX * aspectScale, centerY, 0.0f)
                    .scale(HOTBAR_SLOT_SIZE * aspectScale, HOTBAR_SLOT_SIZE, 1.0f);
            GL20.glUniformMatrix4fv(modelLocation, false, modelMatrix.get(new float[16]));
            hotbarSlotBorder.render();

            if (slot == selectedHotbarSlot) {
                modelMatrix.identity()
                        .translation(centerX * aspectScale, centerY, 0.0f)
                        .scale(HOTBAR_SLOT_SIZE * aspectScale, HOTBAR_SLOT_SIZE, 1.0f);
                GL20.glUniformMatrix4fv(modelLocation, false, modelMatrix.get(new float[16]));
                GL11.glLineWidth(2.0f);
                hotbarSelection.render();
                GL11.glLineWidth(1.0f);
            }

            renderDigit(slot == 9 ? 0 : slot + 1, (slotLeft + 0.017f) * aspectScale,
                    top - 0.018f, 0.018f * aspectScale, 0.026f);

            BlockType block = hotbarBlocks[slot];
            if (block != null && hotbarCounts[slot] > 0) {
                float iconSize = 0.038f;
                modelMatrix.identity()
                        .translation((centerX - iconSize * 0.5f) * aspectScale,
                                centerY - iconSize * 0.5f, 0.025f)
                        .scale(iconSize * aspectScale, iconSize, iconSize);
                GL20.glUniformMatrix4fv(modelLocation, false, modelMatrix.get(new float[16]));
                droppedBlockMeshes.get(block).render();
                renderCount(hotbarCounts[slot], (slotLeft + HOTBAR_SLOT_SIZE - 0.008f) * aspectScale,
                        HOTBAR_BOTTOM + 0.014f, aspectScale);
            }
        }
    }

    private void renderCount(int count, float right, float centerY, float aspectScale) {
        String digits = Integer.toString(count);
        float gap = 0.001f;
        float digitWidth = Math.min(0.012f,
                (HOTBAR_SLOT_SIZE * 0.82f - (digits.length() - 1) * gap) / digits.length());
        float digitHeight = 0.020f * (digitWidth / 0.012f);
        float totalWidth = digits.length() * digitWidth + (digits.length() - 1) * gap;
        float start = right - totalWidth * aspectScale;
        for (int index = 0; index < digits.length(); index++) {
            int digit = digits.charAt(index) - '0';
            renderDigit(digit, start + (index * (digitWidth + gap) + digitWidth * 0.5f) * aspectScale,
                    centerY, digitWidth * aspectScale, digitHeight);
        }
    }

    private void renderDigit(int digit, float centerX, float centerY, float width, float height) {
        modelMatrix.identity().translation(centerX, centerY, 0.0f).scale(width, height, 1.0f);
        GL20.glUniformMatrix4fv(modelLocation, false, modelMatrix.get(new float[16]));
        digitMeshes.get(digit).render();
    }

    private static float[] createBlockOutline() {
        float[] vertices = new float[12 * 2 * 6];
        int[][] edges = {
            {0, 1}, {1, 2}, {2, 3}, {3, 0},
            {4, 5}, {5, 6}, {6, 7}, {7, 4},
            {0, 4}, {1, 5}, {2, 6}, {3, 7}
        };
        float[][] corners = {
            {0.0f, 0.0f, 0.0f}, {1.0f, 0.0f, 0.0f},
            {1.0f, 1.0f, 0.0f}, {0.0f, 1.0f, 0.0f},
            {0.0f, 0.0f, 1.0f}, {1.0f, 0.0f, 1.0f},
            {1.0f, 1.0f, 1.0f}, {0.0f, 1.0f, 1.0f}
        };
        int offset = 0;
        for (int[] edge : edges) {
            for (int cornerIndex : edge) {
                float[] corner = corners[cornerIndex];
                vertices[offset++] = corner[0];
                vertices[offset++] = corner[1];
                vertices[offset++] = corner[2];
                vertices[offset++] = 1.0f;
                vertices[offset++] = 0.88f;
                vertices[offset++] = 0.12f;
            }
        }
        return vertices;
    }

    private static float[] createCrosshair(float arm, float gap, float z, float red, float green, float blue) {
        float[] positions = {
            -arm, 0.0f, z, -gap, 0.0f, z,
            gap, 0.0f, z, arm, 0.0f, z,
            0.0f, -arm, z, 0.0f, -gap, z,
            0.0f, gap, z, 0.0f, arm, z
        };
        float[] vertices = new float[positions.length / 3 * 6];
        for (int vertex = 0; vertex < positions.length / 3; vertex++) {
            int positionOffset = vertex * 3;
            int vertexOffset = vertex * 6;
            vertices[vertexOffset] = positions[positionOffset];
            vertices[vertexOffset + 1] = positions[positionOffset + 1];
            vertices[vertexOffset + 2] = positions[positionOffset + 2];
            vertices[vertexOffset + 3] = red;
            vertices[vertexOffset + 4] = green;
            vertices[vertexOffset + 5] = blue;
        }
        return vertices;
    }

    private static float[] createBar(float left, float bottom, float right, float top,
            float red, float green, float blue) {
        float[] vertices = new float[6 * 6];
        float[][] positions = {
            {left, bottom}, {right, bottom}, {right, top},
            {left, bottom}, {right, top}, {left, top}
        };
        for (int vertex = 0; vertex < positions.length; vertex++) {
            int offset = vertex * 6;
            vertices[offset] = positions[vertex][0];
            vertices[offset + 1] = positions[vertex][1];
            vertices[offset + 2] = 0.025f;
            vertices[offset + 3] = red;
            vertices[offset + 4] = green;
            vertices[offset + 5] = blue;
        }
        return vertices;
    }

    private static float[] createRectangleOutline(float red, float green, float blue) {
        float[] points = {
            -0.5f, -0.5f, 0.5f, -0.5f,
            0.5f, -0.5f, 0.5f, 0.5f,
            0.5f, 0.5f, -0.5f, 0.5f,
            -0.5f, 0.5f, -0.5f, -0.5f
        };
        float[] vertices = new float[points.length / 2 * 6];
        for (int vertex = 0; vertex < points.length / 2; vertex++) {
            int pointOffset = vertex * 2;
            int vertexOffset = vertex * 6;
            vertices[vertexOffset] = points[pointOffset];
            vertices[vertexOffset + 1] = points[pointOffset + 1];
            vertices[vertexOffset + 2] = 0.025f;
            vertices[vertexOffset + 3] = red;
            vertices[vertexOffset + 4] = green;
            vertices[vertexOffset + 5] = blue;
        }
        return vertices;
    }

    private static float[] createDigit(int digit) {
        boolean[][] segments = {
            {true, true, true, true, true, true, false},
            {false, true, true, false, false, false, false},
            {true, true, false, true, true, false, true},
            {true, true, true, true, false, false, true},
            {false, true, true, false, false, true, true},
            {true, false, true, true, false, true, true},
            {true, false, true, true, true, true, true},
            {true, true, true, false, false, false, false},
            {true, true, true, true, true, true, true},
            {true, true, true, true, false, true, true}
        };
        float[][] endpoints = {
            {-0.38f, 0.45f, 0.38f, 0.45f},
            {0.38f, 0.45f, 0.38f, 0.04f},
            {0.38f, -0.04f, 0.38f, -0.45f},
            {-0.38f, -0.45f, 0.38f, -0.45f},
            {-0.38f, -0.04f, -0.38f, -0.45f},
            {-0.38f, 0.45f, -0.38f, 0.04f},
            {-0.38f, 0.0f, 0.38f, 0.0f}
        };
        float[] vertices = new float[7 * 2 * 6];
        int vertex = 0;
        for (int segment = 0; segment < 7; segment++) {
            if (!segments[digit][segment]) {
                continue;
            }
            for (int point = 0; point < 2; point++) {
                int endpointOffset = point * 2;
                int vertexOffset = vertex++ * 6;
                vertices[vertexOffset] = endpoints[segment][endpointOffset];
                vertices[vertexOffset + 1] = endpoints[segment][endpointOffset + 1];
                vertices[vertexOffset + 2] = 0.025f;
                vertices[vertexOffset + 3] = 1.0f;
                vertices[vertexOffset + 4] = 1.0f;
                vertices[vertexOffset + 5] = 1.0f;
            }
        }
        return java.util.Arrays.copyOf(vertices, vertex * 6);
    }

    private static float[] createLineGlyph(float[] points, float red, float green, float blue) {
        float[] vertices = new float[points.length / 2 * 6];
        for (int point = 0; point < points.length / 2; point++) {
            int vertexOffset = point * 6;
            int pointOffset = point * 2;
            vertices[vertexOffset] = points[pointOffset];
            vertices[vertexOffset + 1] = points[pointOffset + 1];
            vertices[vertexOffset + 2] = 0.025f;
            vertices[vertexOffset + 3] = red;
            vertices[vertexOffset + 4] = green;
            vertices[vertexOffset + 5] = blue;
        }
        return vertices;
    }

    private static float[] createFontGlyph(char character) {
        String[] rows = switch (character) {
            case 'A' -> new String[] {"01110", "10001", "10001", "11111", "10001", "10001", "10001"};
            case 'B' -> new String[] {"11110", "10001", "10001", "11110", "10001", "10001", "11110"};
            case 'C' -> new String[] {"01111", "10000", "10000", "10000", "10000", "10000", "01111"};
            case 'D' -> new String[] {"11110", "10001", "10001", "10001", "10001", "10001", "11110"};
            case 'E' -> new String[] {"11111", "10000", "10000", "11110", "10000", "10000", "11111"};
            case 'F' -> new String[] {"11111", "10000", "10000", "11110", "10000", "10000", "10000"};
            case 'G' -> new String[] {"01111", "10000", "10000", "10111", "10001", "10001", "01111"};
            case 'H' -> new String[] {"10001", "10001", "10001", "11111", "10001", "10001", "10001"};
            case 'I' -> new String[] {"11111", "00100", "00100", "00100", "00100", "00100", "11111"};
            case 'J' -> new String[] {"00111", "00010", "00010", "00010", "00010", "10010", "01100"};
            case 'K' -> new String[] {"10001", "10010", "10100", "11000", "10100", "10010", "10001"};
            case 'L' -> new String[] {"10000", "10000", "10000", "10000", "10000", "10000", "11111"};
            case 'M' -> new String[] {"10001", "11011", "10101", "10101", "10001", "10001", "10001"};
            case 'N' -> new String[] {"10001", "11001", "10101", "10011", "10001", "10001", "10001"};
            case 'O' -> new String[] {"01110", "10001", "10001", "10001", "10001", "10001", "01110"};
            case 'P' -> new String[] {"11110", "10001", "10001", "11110", "10000", "10000", "10000"};
            case 'Q' -> new String[] {"01110", "10001", "10001", "10001", "10101", "10010", "01101"};
            case 'R' -> new String[] {"11110", "10001", "10001", "11110", "10100", "10010", "10001"};
            case 'S' -> new String[] {"01111", "10000", "10000", "01110", "00001", "00001", "11110"};
            case 'T' -> new String[] {"11111", "00100", "00100", "00100", "00100", "00100", "00100"};
            case 'U' -> new String[] {"10001", "10001", "10001", "10001", "10001", "10001", "01110"};
            case 'V' -> new String[] {"10001", "10001", "10001", "10001", "10001", "01010", "00100"};
            case 'W' -> new String[] {"10001", "10001", "10001", "10101", "10101", "11011", "10001"};
            case 'X' -> new String[] {"10001", "10001", "01010", "00100", "01010", "10001", "10001"};
            case 'Y' -> new String[] {"10001", "10001", "01010", "00100", "00100", "00100", "00100"};
            case 'Z' -> new String[] {"11111", "00001", "00010", "00100", "01000", "10000", "11111"};
            default -> new String[] {"11111", "10001", "10011", "10101", "11001", "10001", "11111"};
        };
        float[] vertices = new float[rows.length * 5 * 6 * 6];
        int vertex = 0;
        for (int row = 0; row < rows.length; row++) {
            for (int column = 0; column < rows[row].length(); column++) {
                if (rows[row].charAt(column) != '1') {
                    continue;
                }
                float left = column;
                float right = column + 1.0f;
                float top = 7.0f - row;
                float bottom = top - 1.0f;
                float[][] points = {
                    {left, bottom}, {right, bottom}, {right, top},
                    {left, bottom}, {right, top}, {left, top}
                };
                for (float[] point : points) {
                    int offset = vertex++ * 6;
                    vertices[offset] = point[0];
                    vertices[offset + 1] = point[1];
                    vertices[offset + 2] = 0.1f;
                    vertices[offset + 3] = 0.95f;
                    vertices[offset + 4] = 0.95f;
                    vertices[offset + 5] = 1.0f;
                }
            }
        }
        return java.util.Arrays.copyOf(vertices, vertex * 6);
    }

    public void shutdown() {
        if (reflectionBuffer != null) {
            reflectionBuffer.close();
        }
        if (shadowMap != null) {
            shadowMap.close();
        }
        if (skyRenderer != null) {
            skyRenderer.close();
        }
        if (particleMesh != null) {
            particleMesh.close();
            particleMesh = null;
        }
        for (Mesh mesh : chunkMeshes.values()) {
            mesh.close();
        }
        chunkMeshes.clear();
        for (Mesh mesh : droppedBlockMeshes.values()) {
            mesh.close();
        }
        droppedBlockMeshes.clear();
        if (blockHighlight != null) {
            blockHighlight.close();
        }
        if (crosshair != null) {
            crosshair.close();
        }
        if (crosshairOutline != null) {
            crosshairOutline.close();
        }
        if (breakProgressBackground != null) {
            breakProgressBackground.close();
        }
        if (breakProgressFill != null) {
            breakProgressFill.close();
        }
        if (hotbarPanel != null) {
            hotbarPanel.close();
        }
        if (hotbarSlotBackground != null) {
            hotbarSlotBackground.close();
        }
        if (hotbarSelectedBackground != null) {
            hotbarSelectedBackground.close();
        }
        if (hotbarSlotBorder != null) {
            hotbarSlotBorder.close();
        }
        if (hotbarSelection != null) {
            hotbarSelection.close();
        }
        for (Mesh mesh : digitMeshes.values()) {
            mesh.close();
        }
        digitMeshes.clear();
        for (Mesh mesh : debugGlyphMeshes.values()) {
            mesh.close();
        }
        debugGlyphMeshes.clear();
        for (Mesh mesh : fontMeshes.values()) {
            mesh.close();
        }
        fontMeshes.clear();
        if (uiPanel != null) {
            uiPanel.close();
        }
        if (uiButton != null) {
            uiButton.close();
        }
        if (shader != null) {
            shader.close();
        }
    }
}
