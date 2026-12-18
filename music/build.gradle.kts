plugins {
    kotlin("jvm")
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}

tasks.register<JavaExec>("replayScroll") {
    description = "Replay a local diagnostic trace through the current scroll controller"
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("ru.centhis.songbook.reader.ScrollReplayKt")
    args(providers.gradleProperty("trace").orElse("").get())
}
