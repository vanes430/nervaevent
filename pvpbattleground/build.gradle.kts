plugins {
    `java-library`
}

repositories {
    maven { url = uri("https://repo.codemc.io/repository/maven-releases/") }
    maven { url = uri("https://repo.codemc.io/repository/maven-snapshots/") }
}

dependencies {
    compileOnly(project(":eventcore"))
    compileOnly(libs.floodgate.api)
    compileOnly("com.github.retrooper:packetevents-spigot:2.15.1")

    // TAB API — scoreboard dan bossbar (compileOnly, tidak di-shade).
    compileOnly(libs.tab.api)
}
