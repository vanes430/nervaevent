plugins {
    `java-library`
}

dependencies {
    compileOnly(project(":eventcore"))

    // TAB API — tablist header/footer, scoreboard, dan bossbar (compileOnly, tidak di-shade).
    compileOnly(libs.tab.api)
}
