[← README](../README.md) | [Architecture & EventCore API](architecture.md) | [PvPBattleground](pvpbattleground.md) | [RisingLava](risinglava.md) | [Commands & Permissions](commands-and-permissions.md) | **Development & Release**

---

# Development & Release

This guide covers building the **Nerva Event** multi-module Gradle project locally, generating `EventCore` Javadocs, how plugin versions are stamped, and how the GitHub Actions `Release` workflow publishes versioned GitHub Releases.

## Prerequisites

| Requirement | Version / Notes |
| --- | --- |
| **JDK** | **21** — enforced by the Gradle Java toolchain (`libs.versions.java = "21"`) |
| **Gradle** | Use the bundled wrapper (`./gradlew`, `gradlew.bat`); `gradle-wrapper.jar` is tracked in git |
| **Paper API** | `1.21.11-R0.1-SNAPSHOT` (`paper-api`, `compileOnly`) |
| **Server runtime** | Paper **1.21.11** |
| **Required server plugins** | `Worlds` (3.12.x), `FastAsyncWorldEdit` (2.16.x), `PlaceholderAPI` (2.11.x), `Chunky` (1.4.x), `TAB` (6.3.x API); `packetevents` (required by `PvPBattleground`) |
| **Optional server plugins** | `Floodgate` (Bedrock spectators in `PvPBattleground`), `EssentialsX` (`plugins/Essentials/spawn.yml` lobby spawn fallback) |

`gradle.properties` sets `org.gradle.jvmargs=-Xmx2g -Dfile.encoding=UTF-8`, enables the build cache (`org.gradle.caching=true`) and parallel execution (`org.gradle.parallel=true`).

## Repository Layout

```
.
├── settings.gradle.kts        # rootProject "vanes430-events"; includes 5 modules
├── build.gradle.kts           # shared config: shadowJar, processResources, collectJars
├── gradle/libs.versions.toml  # version catalog (Java, Paper, Shadow, Worlds, FAWE, ...)
├── gradle.properties          # JVM args + caching/parallel flags
├── gradlew / gradlew.bat      # Gradle wrapper
├── .github/workflows/release.yml
├── eventcore/                 # shared library plugin (EventCore)
├── pvpbattleground/           # team PvP minigame (PvPBattleGround)
├── risinglava/                # solo survival minigame (RisingLava)
├── capturetheflag/            # team flag-capture minigame
├── pacman/                    # solo arcade minigame
├── docs/                      # documentation (this folder)
└── dist/                      # generated: all plugin jars collected by collectJars
```

Each module is a standard Gradle subproject with `src/main/java` and `src/main/resources` (`plugin.yml`, `config.yml`, `messages.yml`). All modules apply `java-library` and `com.gradleup.shadow` from the root build script; `EventCore` is a `compileOnly(project(":eventcore"))` dependency of the minigames (it is not shaded into them).

### Source Package Layout

Every module keeps its entry plugin class in the root package (`plugin.yml` `main:`) and groups all other classes into category sub-packages:

- **`eventcore/`** — root: `EventCore`, `EventCorePlugin`; sub-packages: `combat/`, `command/`, `config/`, `effects/`, `listener/`, `placeholder/`, `registration/`, `ui/`, `util/`, `winner/`, `world/`.
- **`pvpbattleground/`** — root: `PvPBattleGroundPlugin`; sub-packages: `arena/`, `combat/` (`PvPBattlegroundCombatService`, `ReviveSpectateService`, `DamageHandler`, `PvPBattlegroundTeamGlowService`, `PvPBattlegroundParticipantRegistry`), `config/`, `effects/`, `listener/`, `session/`, `spectator/`, `team/`, `ui/`.
- **`risinglava/`** — root: `RisingLavaPlugin`; sub-packages: `arena/`, `combat/` (`RisingLavaRespawnService`, `PlayerBuffService`, `RisingLavaHazardService`, `RisingLavaParticipantRegistry`), `config/`, `effects/`, `listener/`, `phase/`, `session/`, `ui/`.
- **`pacman/`** — root: `PacmanPlugin`; sub-packages: `arena/`, `combat/` (`EatCombatService`, `TopFiveGlowService`), `config/`, `food/`, `listener/`, `session/`, `size/`, `sprint/`, `ui/` (requires `EventCore` and `packetevents`).
- **`capturetheflag/`** — root: `CaptureTheFlagPlugin`; sub-packages: `arena/`, `combat/` (`CtfCombatService`, `CtfTeamGlowService`), `config/`, `flag/`, `kit/`, `listener/`, `session/`, `team/`, `ui/` (requires `EventCore` and `packetevents`).

## Multi-Module Gradle Build

All commands run from the repository root. On a machine where `JAVA_HOME` does not already point to JDK 21, set it first (for example `export JAVA_HOME=/path/to/jdk-21` and `export PATH="$JAVA_HOME/bin:$PATH"`).

### Build one module

```bash
# Shared core library
./gradlew :eventcore:build --no-daemon --console=plain

# A single minigame (skip collectJars to avoid touching dist/)
./gradlew :risinglava:build -x :collectJars --no-daemon --console=plain
./gradlew :pvpbattleground:build -x :collectJars --no-daemon --console=plain
```

The shadow JAR is written to `<module>/build/libs/<module>.jar` (for example `risinglava/build/libs/risinglava.jar`). The `jar` task is disabled — the `shadowJar` output **is** the plugin artifact (no thin/fat split), with `archiveBaseName = project.name`, empty classifier, and `duplicatesStrategy = EXCLUDE`. A `-sources.jar` is also produced by `withSourcesJar()`.

### Build everything and collect into `dist/`

```bash
./gradlew build --no-daemon --console=plain
```

- `build` depends on `shadowJar` in every subproject.
- Each subproject's `build` is `finalizedBy(rootProject.collectJars)`, so a full build copies all five plugin jars (`*/build/libs/*.jar`, excluding `*-sources.jar`) into `dist/`.
- `dist/` is ignored by git (`.gitignore`); it is the artifact folder uploaded by the release workflow.

### Versioned local build

```bash
./gradlew build -PpluginVersion=0.1.0-build.42 --no-daemon --console=plain
```

`-PpluginVersion` sets `allprojects { version = resolvedVersion }`; when omitted the version defaults to `0.1.0`. During `processResources`, every line starting with `version:` in each module's `plugin.yml` is rewritten to `version: '<resolvedVersion>'` (the task declares the version as an input so Gradle re-runs it when the property changes). This means the JAR's `plugin.yml` reports the exact build version, e.g. `0.1.0-build.42`.

## Generating EventCore Javadocs

```bash
./gradlew :eventcore:javadoc --no-daemon --console=plain
```

Output is written to `eventcore/build/docs/javadoc/` (open `index.html`). The task succeeds with exit code 0; the build currently prints Javadoc warnings for missing `@param` / `@return` tags on some public static methods in `EventCore.java` — these are warnings only and do not fail the build. To build the JAR and Javadocs together:

```bash
./gradlew build :eventcore:javadoc --no-daemon --console=plain
```

## Versioning

- **Local default:** `0.1.0` (used when `-PpluginVersion` is not passed).
- **CI / release builds:** `-PpluginVersion=<base>-build.<N>`, e.g. `0.1.0-build.1`, `0.1.0-build.2`, …
- **Stamping:** the resolved version is written into every module's `plugin.yml` via the `processResources` filter, so `/version` and plugin listings show the build number.
- **Artifacts:** `dist/<module>.jar` for all five modules (`eventcore.jar`, `pvpbattleground.jar`, `risinglava.jar`, `capturetheflag.jar`, `pacman.jar`).

## GitHub Actions `Release` Workflow

Defined in `.github/workflows/release.yml`:

```mermaid
flowchart LR
    A["Push to main<br/>paths: **.java, **.kts, **.yml"] --> C["release job (ubuntu-latest)"]
    B["workflow_dispatch<br/>input: base_version (default 0.1.0)"] --> C
    C --> D["actions/checkout@v4<br/>fetch-depth: 0"]
    D --> E["actions/setup-java@v4<br/>temurin 21"]
    E --> F["gradle/actions/setup-gradle@v4<br/>(caching)"]
    F --> G["Compute next build version<br/>tags v<base>-build.* → N+1"]
    G --> H["./gradlew build<br/>-PpluginVersion=<base>-build.<N>"]
    H --> I["gh release create v<version><br/>dist/*.jar --generate-notes"]
```

### Triggers

- **Automatic:** `push` to `main` when changed files match `**.java`, `**.kts`, or `**.yml`. Documentation-only or other non-matching changes do not trigger a release.
- **Manual:** `workflow_dispatch` with an optional `base_version` input (default `0.1.0`).

### Permissions & job

- `permissions: contents: write` (needed for `gh release create` with `GITHUB_TOKEN`).
- Single job `release` on `ubuntu-latest`.

### Steps

1. **Checkout repository** — `actions/checkout@v4` with `fetch-depth: 0` so all git tags are available.
2. **Set up JDK 21** — `actions/setup-java@v4`, distribution `temurin`, `java-version: "21"`.
3. **Set up Gradle (with caching)** — `gradle/actions/setup-gradle@v4`.
4. **Compute next build version** — lists tags matching `v${BASE_VERSION}-build.*`, extracts the numeric suffix, sorts numerically, takes the highest (`LAST_BUILD`), and computes `NEXT_BUILD = LAST_BUILD + 1` (or `1` when no tag exists). Outputs:
   - `version` = `${BASE_VERSION}-build.${NEXT_BUILD}`
   - `tag` = `v${BASE_VERSION}-build.${NEXT_BUILD}`
5. **Build plugins** — `chmod +x gradlew` then `./gradlew build -PpluginVersion="${{ steps.version.outputs.version }}" --no-daemon --console=plain`, producing the version-stamped jars in `dist/`.
6. **Create GitHub Release** — `gh release create "$TAG" dist/*.jar --title "Release $TAG" --generate-notes` using the workflow's `GITHUB_TOKEN` (`GH_TOKEN` env var).

### Release checklist

1. Merge changes to `main` (touching `.java`, `.kts`, or `.yml`) or run the workflow manually with a `base_version`.
2. Wait for the `Release` workflow to finish; confirm the new tag `v<base>-build.<N>` and attached `dist/*.jar` assets.
3. Download the jars from the GitHub Release onto the Paper 1.21.11 server (`plugins/`) alongside the required server plugins (`Worlds`, `FastAsyncWorldEdit`, `PlaceholderAPI`, `Chunky`, `TAB`, `packetevents`; optional `Floodgate`, `EssentialsX`).
4. Restart the server and verify `/version` shows the stamped build version and all plugins enable cleanly.

## Troubleshooting & FAQ

- **`Unsupported class file major version` / toolchain error:** Gradle requires JDK 21. Point `JAVA_HOME` at a JDK 21 installation or let Gradle's toolchain auto-provision it.
- **`dist/` is empty after a single-module build:** `collectJars` only runs when `build` is invoked (it is wired via `finalizedBy`). Run `./gradlew build` or `./gradlew collectJars`.
- **`plugin.yml` still shows `0.1.0`:** `-PpluginVersion` must be passed to the same Gradle invocation that runs `processResources` / `build`; the value is cached as a task input, so changing the property re-runs resource processing.
- **Release workflow did not run on a push:** the `paths` filter only matches `**.java`, `**.kts`, and `**.yml`. Changes to Markdown, JSON, or other files alone do not trigger it — use `workflow_dispatch` if you need a release without code changes.
- **Tag/version collision:** the workflow always increments past the highest existing `v<base>-build.<N>` tag; to start a new series, dispatch with a different `base_version` (e.g. `0.2.0`).
- **Javadoc warnings:** `:eventcore:javadoc` exits successfully despite warnings about missing `@param` / `@return` tags; add the tags in `EventCore.java` if you want a clean Javadoc log.
- **Standard tooling only:** everything builds with the Gradle wrapper and standard JDK tools.

---

[← README](../README.md) | [Architecture & EventCore API](architecture.md) | [PvPBattleground](pvpbattleground.md) | [RisingLava](risinglava.md) | [Commands & Permissions](commands-and-permissions.md) | **Development & Release**
