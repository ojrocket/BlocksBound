package com.blocksbound.engine.player;

import com.blocksbound.engine.input.Input;
import com.blocksbound.engine.render.Camera;
import com.blocksbound.engine.world.BlockType;
import com.blocksbound.engine.world.Chunk;
import com.blocksbound.engine.world.World;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

public class Player {
    private static final float EYE_HEIGHT = 1.62f;
    private static final float BODY_HEIGHT = 1.8f;
    private static final float RADIUS = 0.30f;
    private static final float COLLISION_EPSILON = 0.01f;
    private static final float GRAVITY = 24.0f;
    private static final float JUMP_SPEED = 8.5f;

    private final World world;
    private final Camera camera;
    private final Input input;
    private final Vector3f position = new Vector3f();
    private final Map<BlockType, Integer> inventory = new EnumMap<>(BlockType.class);
    private float verticalVelocity;
    private boolean grounded;
    private boolean inWater;
    private boolean waterEntryPending;

    public Player(World world, Camera camera, Input input) {
        this.world = world;
        this.camera = camera;
        this.input = input;
        position.set(camera.getPosition());
    }

    public void update(float deltaSeconds) {
        if (input != null) {
            camera.yaw += (float) input.getMouseDeltaX() * 0.16f;
            camera.pitch -= (float) input.getMouseDeltaY() * 0.16f;
            camera.pitch = Math.max(-89.0f, Math.min(89.0f, camera.pitch));
            camera.updateDirection();
        }

        float forwardX = camera.getFront().x;
        float forwardZ = camera.getFront().z;
        float length = (float) Math.sqrt(forwardX * forwardX + forwardZ * forwardZ);
        if (length > 0.0f) {
            forwardX /= length;
            forwardZ /= length;
        }
        float rightX = -forwardZ;
        float rightZ = forwardX;
        float moveX = 0.0f;
        float moveZ = 0.0f;
        if (isKeyDown(GLFW.GLFW_KEY_W)) {
            moveX += forwardX;
            moveZ += forwardZ;
        }
        if (isKeyDown(GLFW.GLFW_KEY_S)) {
            moveX -= forwardX;
            moveZ -= forwardZ;
        }
        if (isKeyDown(GLFW.GLFW_KEY_D)) {
            moveX += rightX;
            moveZ += rightZ;
        }
        if (isKeyDown(GLFW.GLFW_KEY_A)) {
            moveX -= rightX;
            moveZ -= rightZ;
        }
        float moveLength = (float) Math.sqrt(moveX * moveX + moveZ * moveZ);
        float previousX = position.x;
        float previousZ = position.z;
        if (moveLength > 0.0f) {
            float speed = inWater ? 3.4f : isKeyDown(GLFW.GLFW_KEY_LEFT_CONTROL) ? 8.0f : 5.5f;
            moveAxis(moveX / moveLength * speed * deltaSeconds, true);
            moveAxis(moveZ / moveLength * speed * deltaSeconds, false);
        }
        boolean movingHorizontally = position.x != previousX || position.z != previousZ;

        float waterSurface = waterSurfaceAtBody();
        boolean wasInWater = inWater;
        inWater = waterSurface >= 0.0f;
        waterEntryPending = !wasInWater && inWater;
        if (!inWater && grounded && wasKeyPressed(GLFW.GLFW_KEY_SPACE)) {
            verticalVelocity = JUMP_SPEED;
            grounded = false;
        }
        if (inWater) {
            if (isKeyDown(GLFW.GLFW_KEY_SPACE)) {
                verticalVelocity = Math.min(3.0f, verticalVelocity + 8.0f * deltaSeconds);
            } else if (isKeyDown(GLFW.GLFW_KEY_LEFT_CONTROL)) {
                verticalVelocity = Math.max(-3.0f, verticalVelocity - 8.0f * deltaSeconds);
            } else if (movingHorizontally) {
                float floatHeight = waterSurface + EYE_HEIGHT - BODY_HEIGHT * 0.55f;
                verticalVelocity = clamp((floatHeight - position.y) * 4.0f, -2.0f, 2.0f);
            } else {
                verticalVelocity = Math.max(-2.0f, verticalVelocity - 3.0f * deltaSeconds);
            }
        } else {
            verticalVelocity -= GRAVITY * deltaSeconds;
        }
        float nextY = position.y + verticalVelocity * deltaSeconds;
        position.y = nextY;
        if (intersectsWorld()) {
            position.y -= verticalVelocity * deltaSeconds;
            if (verticalVelocity < 0.0f) {
                grounded = true;
            }
            verticalVelocity = 0.0f;
        } else {
            grounded = false;
        }
        camera.getPosition().set(position);
    }

    public boolean isInWater() {
        return inWater;
    }

    public boolean consumeWaterEntry() {
        boolean entered = waterEntryPending;
        waterEntryPending = false;
        return entered;
    }

    public float getWaterSurfaceY() {
        return waterSurfaceAtBody();
    }

    public Vector3f getPosition() {
        return new Vector3f(position);
    }

    public boolean isGrounded() {
        return grounded;
    }

    public void addToInventory(BlockType type, int amount) {
        if (type == null || !type.isSolid() || amount <= 0) {
            throw new IllegalArgumentException("Inventory additions require a solid block and positive amount");
        }
        inventory.merge(type, amount, Math::addExact);
    }

    public int getInventoryCount(BlockType type) {
        return inventory.getOrDefault(type, 0);
    }

    public boolean removeFromInventory(BlockType type, int amount) {
        if (type == null || !type.isSolid() || amount <= 0) {
            throw new IllegalArgumentException("Inventory removals require a solid block and positive amount");
        }
        int available = getInventoryCount(type);
        if (available < amount) {
            return false;
        }
        if (available == amount) {
            inventory.remove(type);
        } else {
            inventory.put(type, available - amount);
        }
        return true;
    }

    public Map<BlockType, Integer> getInventory() {
        return Collections.unmodifiableMap(new EnumMap<>(inventory));
    }

    public void setPosition(Vector3f newPosition) {
        position.set(newPosition);
        verticalVelocity = 0.0f;
        inWater = waterSurfaceAtBody() >= 0.0f;
        waterEntryPending = false;
        grounded = intersectsWorld(world, new Vector3f(position).add(0.0f, -COLLISION_EPSILON * 2.0f, 0.0f));
        camera.getPosition().set(position);
    }

    public boolean occupiesBlock(int blockX, int blockY, int blockZ) {
        float feet = position.y - EYE_HEIGHT;
        float head = feet + BODY_HEIGHT;
        return position.x + RADIUS > blockX && position.x - RADIUS < blockX + 1
                && head > blockY && feet < blockY + 1
                && position.z + RADIUS > blockZ && position.z - RADIUS < blockZ + 1;
    }

    private void moveAxis(float amount, boolean xAxis) {
        if (xAxis) {
            position.x += amount;
        } else {
            position.z += amount;
        }
        if (intersectsWorld()) {
            if (xAxis) {
                position.x -= amount;
            } else {
                position.z -= amount;
            }
        }
    }

    private boolean intersectsWorld() {
        return intersectsWorld(world, position);
    }

    private float waterSurfaceAtBody() {
        float feet = position.y - EYE_HEIGHT;
        float head = feet + BODY_HEIGHT;
        int minX = (int) Math.floor(position.x - RADIUS);
        int maxX = (int) Math.floor(position.x + RADIUS);
        int minY = Math.max(0, (int) Math.floor(feet));
        int maxY = Math.min(Chunk.HEIGHT - 1, (int) Math.floor(head));
        int minZ = (int) Math.floor(position.z - RADIUS);
        int maxZ = (int) Math.floor(position.z + RADIUS);
        int highestWaterSurface = -1;
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    if (world.getBlockAtWorld(x, y, z) == BlockType.WATER.getId()) {
                        int surface = y + 1;
                        while (surface < Chunk.HEIGHT
                                && world.getBlockAtWorld(x, surface, z) == BlockType.WATER.getId()) {
                            surface++;
                        }
                        highestWaterSurface = Math.max(highestWaterSurface, surface);
                    }
                }
            }
        }
        return highestWaterSurface < 0 ? -1.0f : highestWaterSurface;
    }

    private boolean isKeyDown(int key) {
        return input != null && input.isKeyDown(key);
    }

    private boolean wasKeyPressed(int key) {
        return input != null && input.wasKeyPressed(key);
    }

    private static float clamp(float value, float minimum, float maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    static boolean intersectsWorld(World world, Vector3f position) {
        float feet = position.y - EYE_HEIGHT;
        float head = feet + BODY_HEIGHT;
        int minX = (int) Math.floor(position.x - RADIUS + COLLISION_EPSILON);
        int maxX = (int) Math.floor(position.x + RADIUS - COLLISION_EPSILON);
        int minY = (int) Math.floor(feet + COLLISION_EPSILON);
        int maxY = (int) Math.floor(head - COLLISION_EPSILON);
        int minZ = (int) Math.floor(position.z - RADIUS + COLLISION_EPSILON);
        int maxZ = (int) Math.floor(position.z + RADIUS - COLLISION_EPSILON);
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    int block = world.getBlockAtWorld(x, y, z);
                    if (block != BlockType.AIR.getId() && BlockType.fromId(block).isSolid()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
