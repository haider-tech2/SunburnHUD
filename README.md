# SUNBURN Tactical HUD (Fabric 1.21.1)

Client-side Minecraft 1.21.1 Fabric mod providing:
- **Top Sliding Compass** with dark translucent backing, neon green accent strip, and bearing readout (`000°–359°`)
- **Scaling Plate Bar** rendered cleanly above the vanilla health/hunger HUD (maps armor `0–20` to 3 tactical plates out of the box)
- **Full-Screen Red Damage Vignette** with smooth alpha decay on hit + pulsing low-HP warning (`<= 3 hearts`)

## Build Instructions

Requires **Java 21**.

1. Extract this zip.
2. If you don't already have the Gradle wrapper (`gradlew`), run:
   ```bash
   gradle wrapper --gradle-version 8.10
   ```
   (Or open the folder directly in **IntelliJ IDEA** — it auto-imports and builds via Loom.)
3. Compile the JAR:
   ```bash
   ./gradlew build
   ```
4. Grab the compiled mod JAR from:
   ```
   build/libs/dmzhud-1.0.0.jar
   ```
5. Drop it in `.minecraft/mods` alongside **Fabric API** for `1.21.1`.
