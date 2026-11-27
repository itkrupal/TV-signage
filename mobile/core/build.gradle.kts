plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.serialization")
}

kotlin { jvmToolchain(17) }

dependencies {
    api("com.squareup.okhttp3:okhttp:4.12.0")
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
}

tasks.test {
    // Integration tests talk to a real KPCC server; see mobile/README.md.
    systemProperty("kpcc.url", System.getProperty("kpcc.url") ?: "")
    systemProperty("kpcc.user", System.getProperty("kpcc.user") ?: "admin")
    systemProperty("kpcc.pass", System.getProperty("kpcc.pass") ?: "")
    systemProperty("kpcc.scan", System.getProperty("kpcc.scan") ?: "")
    testLogging { events("passed", "skipped", "failed"); showStandardStreams = true; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
