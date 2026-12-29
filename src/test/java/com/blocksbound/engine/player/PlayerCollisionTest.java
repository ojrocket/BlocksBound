package com.blocksbound.engine.player;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.blocksbound.engine.render.Camera;
import com.blocksbound.engine.world.BlockType;
import com.blocksbound.engine.world.Chunk;
import com.blocksbound.engine.world.World;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class PlayerCollisionTest {
    @Test
    void inventoryStacksCanExceedSixtyFourAndDisappearWhenEmptied() {
        Player player = new Player(new World(1L), new Camera(), null);

        player.addToInventory(BlockType.STONE, 100);

        assertEquals(100, player.getInventoryCount(BlockType.STONE));
        assertTrue(player.removeFromInventory(BlockType.STONE, 100));
        assertEquals(0, player.getInventoryCount(BlockType.STONE));
        assertFalse(player.removeFromInventory(BlockType.STONE, 1));
    }

    @Test
    void standingOnGroundDoesNotCountAsOverlappingTheGroundBlock() {
        World world = emptyWorld();
        world.setBlockAtWorld(0, 20, 0, BlockType.STONE.getId());

        assertFalse(Player.intersectsWorld(world, new Vector3f(0.5f, 20.0f + 1.62f + 1.0f, 0.5f)));
    }

    @Test
    void smallGroundContactPenetrationDoesNotBlockHorizontalMovement() {
        World world = emptyWorld();
        world.setBlockAtWorld(0, 20, 0, BlockType.STONE.getId());

        assertFalse(Player.intersectsWorld(world, new Vector3f(0.5f, 20.0f + 1.62f + 0.995f, 0.5f)));
    }

    @Test
    void realPenetrationIntoGroundStillCollides() {
        World world = emptyWorld();
        world.setBlockAtWorld(0, 20, 0, BlockType.STONE.getId());

        assertTrue(Player.intersectsWorld(world, new Vector3f(0.5f, 20.0f + 1.62f + 0.95f, 0.5f)));
    }

    @Test
    void crouchingLowersTheCameraAndHitboxWhileKeepingFeetInPlace() {
        World world = emptyWorld();
        world.setBlockAtWorld(0, 20, 0, BlockType.STONE.getId());
        Camera camera = new Camera();
        Player player = new Player(world, camera, null);
        player.setPosition(new Vector3f(0.5f, 22.62f, 0.5f));
        float feetBeforeCrouch = player.getPosition().y - 1.62f;

        player.updateCrouching(true);

        assertTrue(player.isCrouching());
        assertEquals(feetBeforeCrouch, player.getPosition().y - 1.0f, 0.0001f);
        assertEquals(player.getPosition(), camera.getPosition());
        assertTrue(player.occupiesBlock(0, 21, 0));
        assertFalse(player.occupiesBlock(0, 22, 0));
        player.updateCrouching(false);
        assertTrue(player.occupiesBlock(0, 22, 0));
    }

    @Test
    void crouchingLeansCameraPastEdgeWhilePlayerRemainsSupported() {
        World world = emptyWorld();
        world.setBlockAtWorld(0, 20, 0, BlockType.STONE.getId());
        Camera camera = new Camera();
        Player player = new Player(world, camera, null);
        player.setPosition(new Vector3f(0.5f, 22.62f, 0.5f));
        player.updateCrouching(true);

        player.moveAxis(0.5f, true);
        assertEquals(1.0f, player.getPosition().x, 0.0001f);
        for (int step = 0; step < 10; step++) {
            player.moveAxis(0.05f, true);
        }

        assertEquals(1.0f, player.getPosition().x, 0.0001f);
        assertTrue(camera.getPosition().x > 1.3f);
    }

    @Test
    void crouchedPlayerCannotStandUpIntoALowCeiling() {
        World world = emptyWorld();
        world.setBlockAtWorld(0, 20, 0, BlockType.STONE.getId());
        world.setBlockAtWorld(0, 22, 0, BlockType.STONE.getId());
        Player player = new Player(world, new Camera(), null);
        player.setPosition(new Vector3f(0.5f, 22.62f, 0.5f));
        player.updateCrouching(true);
        player.moveAxis(0.1f, true);

        player.updateCrouching(false);

        assertTrue(player.isCrouching());
        assertEquals(0.6f, player.getPosition().x, 0.0001f);
    }

    @Test
    void crouchingAllowsPlacingBesideTheSupportingBlockDespiteContactEpsilon() {
        World world = emptyWorld();
        world.setBlockAtWorld(0, 20, 0, BlockType.STONE.getId());
        Player player = new Player(world, new Camera(), null);
        player.setPosition(new Vector3f(1.0f, 22.61f, 0.5f));
        player.updateCrouching(true);

        assertFalse(player.occupiesBlock(1, 20, 0));
    }

    @Test
    void enteringWaterTriggersSplashAndAnIdlePlayerSlowlySinks() {
        World world = emptyWorld();
        Camera camera = new Camera();
        Player player = new Player(world, camera, null);
        player.setPosition(new Vector3f(0.5f, 22.0f, 0.5f));
        for (int y = 20; y <= 24; y++) {
            world.setBlockAtWorld(0, y, 0, BlockType.WATER.getId());
        }

        player.update(1.0f / 60.0f);

        assertTrue(player.isInWater());
        assertEquals(25.0f, player.getWaterSurfaceY());
        assertTrue(player.consumeWaterEntry());
        float yAfterEntering = player.getPosition().y;
        player.update(1.0f / 60.0f);

        assertTrue(player.getPosition().y < yAfterEntering);
    }

    private static World emptyWorld() {
        World world = new World(1L);
        world.putLoadedChunk(0, 0, new Chunk());
        return world;
    }
}
