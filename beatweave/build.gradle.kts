import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

interface Archives {
    @get:Inject
    val operations: ArchiveOperations
}

val beatweaveSources =
    configurations.create("beatweaveSources") {
        isCanBeConsumed = false
        isTransitive = false
    }

dependencies {
    val version = libs.versions.beatweave.get()
    beatweaveSources.name("io.github.adrielggmotion.beatweave:analysis:$version:sources@jar")
    beatweaveSources.name("io.github.adrielggmotion.beatweave:learned-beats:$version:sources@jar")
}

val unpackSources =
    tasks.register<Sync>("unpackBeatWeaveSources") {
        val archives = objects.newInstance<Archives>().operations
        from(beatweaveSources.elements.map { jars -> jars.map { archives.zipTree(it) } })
        // Metrolist runs its own model, so the ONNX Runtime backend in ortMain stays out.
        include("commonMain/**")
        into(layout.buildDirectory.dir("generated/beatweave"))
    }

// BeatWeave publishes no iOS binaries, but its common sources use nothing beyond the Kotlin standard library.
kotlin {
    jvm {
        compilerOptions.jvmTarget.set(JvmTarget.JVM_21)
    }
    iosArm64()
    iosSimulatorArm64()

    jvmToolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }

    sourceSets.commonMain {
        kotlin.srcDir(unpackSources.map { it.destinationDir.resolve("commonMain") })
    }
}
