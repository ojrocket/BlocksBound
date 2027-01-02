<div align="center">
  <img src="header.svg" alt="BlocksBound - Custom Java Voxel Game" width="800" />
</div>

# BlocksBound

BlocksBound is an original first-person voxel sandbox game built with Java 21, LWJGL, and OpenGL. The project combines a small custom game engine with hands-on world exploration, building, and procedural visuals.

It is inspired by the broad voxel-sandbox genre, but its code, world, and gameplay are independently developed. The focus is a playable, understandable game that can grow through tested, incremental improvements.

## Project Goals

- Make exploration and block building feel responsive and reliable.
- Grow a custom voxel engine around the needs of the game.
- Generate deterministic terrain and load nearby chunks as the player explores.
- Improve lighting, water, and atmosphere while keeping rendering compatible with the project's OpenGL 3.3 core context.
- Build focused gameplay systems, then test and refine them before expanding scope.
- Keep world saves local and straightforward; database-backed persistence is not part of the current direction.
- Package and document playable releases so people can run the game easily.

## Current Playable Slice

- Seeded procedural terrain with grass, dirt, stone, sand, trees, and water, organized in 16 x 64 x 16 chunks.
- First-person mouse-look and WASD movement, jumping, gravity, and block collision.
- Hold Shift to crouch: the player hitbox and view lower, movement slows, the body keeps at least half its footprint supported, and the camera can lean past an edge to aim at its side.
- Target blocks with the crosshair; hold left mouse to break one block at a time and right-click to place a selected block. Number keys 1-6 choose hotbar slots.
- A local inventory, collectible block drops, and synthesized sounds for key actions.
- F5 saves the world and player position; F9 loads the save. Saves are local at `.blocksbound/world.dat` under the user's home directory.
- Procedural surface variation, local voxel occlusion, a procedural HDR cubemap, and a repeating four-minute day/night cycle.
- Directional soft shadows, shadow-guided atmospheric sun shafts, and approximate backlit leaf transmission.
- Water highlights, planar reflections, splash particles, swimming, rising, diving, and gradual sinking while idle in water.

## Engine Components

The game is split into a few small cooperating systems:

| Component | What it does |
| --- | --- |
| Core and window | Runs the game loop, tracks time, and manages the GLFW window. |
| Input and player | Reads keyboard/mouse input and updates movement, collision, crouching, and water behavior. |
| World and chunks | Stores blocks, generates seeded terrain, and rebuilds meshes after edits. |
| Renderer | Draws the world, interface, sky, shadows, water reflections, and particles with OpenGL. |
| Audio and saves | Plays local synthesized effects and reads/writes local world data. |

<div align="center">
  <img src="architecture.svg" alt="BlocksBound engine and game architecture" width="760" />
</div>

## Technology

- Java 21
- LWJGL 3.3.4: GLFW, OpenGL, and STB bindings
- OpenGL 3.3 core
- JOML for vectors and matrices
- Gradle for builds and tests
- JUnit 5 for automated tests
- GitHub Actions for the tagged Windows release workflow

## Build and Test

On Windows, with a Java 21 JDK installed:

```powershell
.\gradlew.bat test
.\gradlew.bat run
```

To build the regular application distributions:

```powershell
.\gradlew.bat clean build
```

## Project Philosophy

BlocksBound is built by learning through implementation: keep each system small enough to understand, connect it to real gameplay, and verify changes with tests and in-game checks. Prefer a dependable playable core over a long list of unfinished features. Add complexity when it improves the experience and can be maintained.

The goal is not to reproduce another game feature-for-feature. It is to make a distinctive voxel world, develop the engine that supports it, and steadily turn experiments into a reliable game.
