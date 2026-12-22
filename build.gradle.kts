import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.jvm.toolchain.JavaLanguageVersion

plugins {
    // Shadow marker on the root classpath so subprojects can apply it.
    alias(libs.plugins.shadow) apply false
}

// Resolve catalog values here: inside configure<T> blocks the extension
// receiver would otherwise shadow the script-level `libs` accessor.
val javaVersion = libs.versions.java.get()
val paperApi = libs.paper.api

val resolvedVersion = (findProperty("pluginVersion") as String?)
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
    ?: "0.1.0"

allprojects {
    group = "com.github.vanes430"
    version = resolvedVersion
}

subprojects {
    apply(plugin = "java-library")
    apply(plugin = "com.gradleup.shadow")

    repositories {
        mavenCentral()
        maven { url = uri("https://repo.papermc.io/repository/maven-public/") }
        maven { url = uri("https://repo.thenextlvl.net/releases") }
        maven { url = uri("https://maven.enginehub.org/repo/") }
        maven { url = uri("https://repo.loohpjames.com/repository/") }
        maven { url = uri("https://repo.codemc.io/repository/maven-public/") }
        maven("https://repo.opencollab.dev/main/") { name = "opencollab-snapshot" }
        maven { url = uri("https://jitpack.io") }
    }

    extensions.configure<JavaPluginExtension> {
        toolchain {
            languageVersion = JavaLanguageVersion.of(javaVersion)
        }
        withSourcesJar()
    }

    dependencies {
        addProvider("compileOnly", paperApi)
    }

    // The plugin jar: shadowJar output IS the artifact (no thin/fat split).
    tasks.named<ProcessResources>("processResources") {
        val ver = project.version.toString()
        inputs.property("version", ver)
        filesMatching("plugin.yml") {
            filter { line ->
                if (line.startsWith("version:")) "version: '$ver'" else line
            }
        }
    }

    tasks.named<ShadowJar>("shadowJar") {
        archiveBaseName.set(project.name)
        archiveClassifier.set("")
        duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    }

    tasks.named<Jar>("jar") {
        enabled = false
    }

    tasks.named("build") {
        dependsOn(tasks.named("shadowJar"))
    }
}

// Collect all five plugin jars into dist/ (no -sources.jar).
tasks.register<Copy>("collectJars") {
    group = "build"
    description = "Copies the five plugin jars into dist/"
    dependsOn(subprojects.map { it.tasks.named("shadowJar") })
    from(subprojects.map { it.layout.buildDirectory.dir("libs") }) {
        include("*.jar")
        exclude("*-sources.jar")
    }
    into(layout.projectDirectory.dir("dist"))
}

// `./gradlew build` also runs collectJars (once per invocation).
gradle.projectsEvaluated {
    subprojects.forEach { subproject ->
        subproject.tasks.named("build").configure {
            finalizedBy(rootProject.tasks.named("collectJars"))
        }
    }
}
