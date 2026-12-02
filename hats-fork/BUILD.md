# Building the DuSMP edition of Hats Renewed

Use JDK 21, the supplied Gradle 8.10 wrapper, NeoForge 21.1.248 and Minecraft 1.21.1.

From the DuOS phone checkout run `gradlew.bat :hats-fork:check :hats-fork:jar :jar`. On Linux or macOS use `./gradlew`. The library is produced in `hats-fork/build/libs`. The phone JAR contains it as a separate library at `META-INF/jarjar/net.dusmp.hats.hats-fork-21.1.3-mc1.21.1.jar`. NeoForge discovers the `hats` mod inside this archive.

The corresponding-source distribution also contains the Gradle wrapper. From the directory containing the fork's own `settings.gradle` and `build.gradle`, run `gradlew.bat check jar` (or use the supplied wrapper's full path with `-p path/to/hats-fork`). This produces the independently replaceable `build/libs/hats-fork-21.1.3-mc1.21.1.jar`. To relink, replace exactly the nested library at the path above in a copy of the phone archive, retaining a single ZIP entry of that name and the original metadata. Keep the existing identity/version for compatibility with the DuSMP Sync adapter. Use the same distribution on client and server.

ModDevGradle 2.0.141 resolves the NeoForge and Minecraft inputs through its normal Gradle repositories. The fork build downloads Architectury API 13.0.11 from the pinned Modrinth URL and verifies its SHA-256. For offline builds, prime Gradle's caches with an online build, and seed `build/compile-deps/architectury.jar` under the invocation's root project with the pinned file. Then add `--offline` to the build. Architectury remains a separately installed mod in the server and client packs.

- [Architectury 13.0.11 for NeoForge 1.21.1](https://cdn.modrinth.com/data/lhGA9TYQ/versions/1IiqEQGl/architectury-13.0.11-neoforge.jar)
- [Hats Renewed pinned upstream](https://github.com/Antikythera-Studios/Hats-renewed/tree/022eaa6f3cfab580b9fa61a23e10c8fbaad64066)

The optional `gradlew.bat -p hats-fork -PhatTextureCheck runTextureCheck` graphical test uses the real Minecraft texture manager, uploads 280 different slider values and checks eviction and disconnect cleanup. It requires a graphical desktop and opens a separate disposable client.

See `NOTICE`, `COPYING` and `COPYING.LESSER` for attribution and licensing. Model files retain their original contents.
