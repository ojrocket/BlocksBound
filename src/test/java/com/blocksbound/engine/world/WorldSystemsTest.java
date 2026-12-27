package com.blocksbound.engine.world;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Map;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorldSystemsTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void terrainGenerationIsDeterministicForASeed() {
        Chunk first = TerrainGenerator.generate(1234L, -2, 7);
        Chunk second = TerrainGenerator.generate(1234L, -2, 7);

        assertArrayEquals(first.copyBlocks(), second.copyBlocks());
        assertTrue(first.getBlock(8, TerrainGenerator.heightAt(1234L, -24, 120), 8) != BlockType.AIR.getId());
    }

    @Test
    void terrainGenerationIncludesTreesAndMountainPeaks() {
        boolean foundWood = false;
        boolean foundLeaves = false;
        for (int chunkX = -6; chunkX <= 6 && !(foundWood && foundLeaves); chunkX++) {
            for (int chunkZ = -6; chunkZ <= 6 && !(foundWood && foundLeaves); chunkZ++) {
                Chunk chunk = TerrainGenerator.generate(1234L, chunkX, chunkZ);
                for (short block : chunk.copyBlocks()) {
                    foundWood |= (block & 0xFFFF) == BlockType.WOOD.getId();
                    foundLeaves |= (block & 0xFFFF) == BlockType.LEAVES.getId();
                }
            }
        }

        int maximumHeight = 0;
        for (int worldX = -512; worldX <= 512; worldX += 8) {
            for (int worldZ = -512; worldZ <= 512; worldZ += 8) {
                maximumHeight = Math.max(maximumHeight, TerrainGenerator.heightAt(1234L, worldX, worldZ));
            }
        }

        assertTrue(foundWood, "Generated terrain should contain tree trunks");
        assertTrue(foundLeaves, "Generated terrain should contain tree canopies");
        assertTrue(maximumHeight >= 40, "Generated terrain should include mountain-height peaks");
    }

    @Test
    void chunkMesherEmitsOnlyExposedFaces() {
        World world = new World(5L);
        Chunk chunk = new Chunk();
        chunk.setBlock(4, 40, 4, BlockType.STONE.getId());
        chunk.setBlock(5, 40, 4, BlockType.STONE.getId());
        world.putLoadedChunk(0, 0, chunk);

        float[] vertices = ChunkMesher.build(world, 0, 0, chunk);

        assertEquals(60 * 8, vertices.length);
    }

    @Test
    void foliageAboveTerrainAddsAmbientOcclusionToItsSurfaceVertices() {
        World world = new World(5L);
        Chunk chunk = new Chunk();
        chunk.setBlock(4, 20, 4, BlockType.STONE.getId());
        chunk.setBlock(4, 25, 4, BlockType.LEAVES.getId());
        world.putLoadedChunk(0, 0, chunk);

        float[] vertices = ChunkMesher.build(world, 0, 0, chunk);
        boolean foundOccludedTopVertex = false;
        for (int offset = 0; offset < vertices.length; offset += 8) {
            if (vertices[offset + 1] == 21.0f && vertices[offset + 7] < 1.0f) {
                foundOccludedTopVertex = true;
                break;
            }
        }

        assertTrue(foundOccludedTopVertex);
    }

    @Test
    void waterTopAndSideFacesUseDistinctReflectionMaterials() {
        World world = new World(5L);
        Chunk chunk = new Chunk();
        chunk.setBlock(4, 20, 4, BlockType.WATER.getId());
        world.putLoadedChunk(0, 0, chunk);

        float[] vertices = ChunkMesher.build(world, 0, 0, chunk);
        boolean foundReflectiveTop = false;
        boolean foundNonReflectiveSide = false;
        for (int offset = 0; offset < vertices.length; offset += 8) {
            foundReflectiveTop |= vertices[offset + 6] == 1.0f && vertices[offset + 1] == 21.0f;
            foundNonReflectiveSide |= vertices[offset + 6] == 2.0f;
        }

        assertTrue(foundReflectiveTop);
        assertTrue(foundNonReflectiveSide);
    }

    @Test
    void foliageFacesCarrySubsurfaceMaterial() {
        World world = new World(5L);
        Chunk chunk = new Chunk();
        chunk.setBlock(4, 20, 4, BlockType.LEAVES.getId());
        world.putLoadedChunk(0, 0, chunk);

        float[] vertices = ChunkMesher.build(world, 0, 0, chunk);

        assertTrue(vertices.length > 0);
        for (int offset = 0; offset < vertices.length; offset += 8) {
            assertEquals(0.25f, vertices[offset + 6]);
        }
    }

    @Test
    void worldCoordinatesHandleNegativeChunksAndDirtyBorderMeshes() {
        World world = new World(7L);
        Chunk left = world.getChunk(-1, 0);
        Chunk right = world.getChunk(0, 0);
        left.markClean();
        right.markClean();
        int worldX = -1;
        int worldY = 40;
        int worldZ = 3;

        world.setBlockAtWorld(worldX, worldY, worldZ, BlockType.WOOD.getId());

        assertEquals(BlockType.WOOD.getId(), world.getBlockAtWorld(worldX, worldY, worldZ));
        assertTrue(left.isDirty());
        assertTrue(right.isDirty());
    }

    @Test
    void breakingBlocksDropsThemForNearbyPickup() {
        World world = new World(12L);
        world.setBlockAtWorld(2, 50, 0, BlockType.STONE.getId());

        assertEquals(BlockType.STONE, world.breakBlockAtWorld(2, 50, 0).orElseThrow());
        assertEquals(BlockType.AIR.getId(), world.getBlockAtWorld(2, 50, 0));
        assertEquals(1, world.getDroppedBlocks().size());
        assertTrue(world.collectDroppedBlocksNear(0.5f, 50.5f, 0.5f, 1.0f).isEmpty());

        assertEquals(BlockType.STONE, world.collectDroppedBlocksNear(2.5f, 50.5f, 0.5f, 1.0f)
                .get(0).type());
        assertTrue(world.getDroppedBlocks().isEmpty());
        assertTrue(world.breakBlockAtWorld(2, 50, 0).isEmpty());
    }

    @Test
    void raycasterReturnsTheTargetAndPlacementCell() {
        World world = new World(9L);
        world.setBlockAtWorld(2, 50, 0, BlockType.STONE.getId());

        BlockHit hit = Raycaster.cast(world, new Vector3f(0.5f, 50.5f, 0.5f),
                new Vector3f(1.0f, 0.0f, 0.0f), 6.0f).orElseThrow();

        assertEquals(2, hit.x());
        assertEquals(1, hit.previousX());
        assertEquals(1.5f, hit.distance());
    }

    @Test
    void worldSaveRestoresSeedBlocksAndPlayerPosition() throws Exception {
        World world = new World(42L);
        world.setBlockAtWorld(-1, 40, 2, BlockType.LEAVES.getId());
        world.addDroppedBlock(new BlockDrop(BlockType.SAND, 3.5f, 42.5f, -1.5f));
        Vector3f playerPosition = new Vector3f(-4.5f, 31.25f, 12.0f);
        Path saveFile = temporaryDirectory.resolve("world.dat");

        WorldStorage.save(saveFile, world, playerPosition, Map.of(BlockType.DIRT, 3));
        WorldStorage.SavedWorld loaded = WorldStorage.load(saveFile).orElseThrow();

        assertEquals(42L, loaded.world().getSeed());
        assertEquals(BlockType.LEAVES.getId(), loaded.world().getBlockAtWorld(-1, 40, 2));
        assertEquals(new BlockDrop(BlockType.SAND, 3.5f, 42.5f, -1.5f),
                loaded.world().getDroppedBlocks().get(0));
        assertEquals(Map.of(BlockType.DIRT, 3), loaded.inventory());
        assertEquals(playerPosition, loaded.playerPosition());
    }
}
