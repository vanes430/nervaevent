plugins {
    `java-library`
}

dependencies {
    // Worlds API — 3.12.4 is the 1.21.11 line (4.x targets Paper 26.x).
    compileOnly(libs.worlds.api)

    // FastAsyncWorldEdit — BOM pins 2.15.0; explicit 2.16.3 (Modrinth 1.21.11).
    implementation(platform(libs.intellectualsites.bom))
    compileOnly(libs.fawe.core)
    compileOnly(libs.fawe.bukkit) {
        isTransitive = false
    }

    compileOnly(libs.placeholderapi)

    // Chunky API — 1.4.40 matches Chunky-Bukkit 1.4.40 (Modrinth, 1.21.11).
    compileOnly(libs.chunky.common)

    // TAB API — scoreboard/tablist/nametag, disediakan plugin TAB di server.
    compileOnly(libs.tab.api)
}
