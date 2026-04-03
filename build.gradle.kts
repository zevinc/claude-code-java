/**
 * Root build configuration for Claude Code Java port
 * Claude Code Java 移植版的根构建配置
 */
plugins {
    alias(libs.plugins.freefair.lombok) apply false
    alias(libs.plugins.graalvm.native) apply false
}

subprojects {
    group = "com.anthropic"
    version = "0.1.0-SNAPSHOT"

    apply(plugin = "java-library")
    apply(plugin = "io.freefair.lombok")

    // Java 21 configuration
    configure<JavaPluginExtension> {
        toolchain {
            languageVersion.set(JavaLanguageVersion.of(21))
        }
    }

    tasks.withType<JavaCompile> {
        options.encoding = "UTF-8"
        options.compilerArgs.addAll(listOf(
            "--enable-preview",
            "-parameters"
        ))
    }

    dependencies {
        val implementation by configurations
        val testImplementation by configurations

        // Logging
        implementation(rootProject.libs.slf4j.api)
        implementation(rootProject.libs.logback.classic)

        // Jackson (common across all modules)
        implementation(rootProject.libs.jackson.databind)
        implementation(rootProject.libs.jackson.annotations)
        implementation(rootProject.libs.jackson.datatype.jdk8)
        implementation(rootProject.libs.jackson.datatype.jsr310)
        implementation(rootProject.libs.jackson.module.parameter.names)

        // RxJava 3
        implementation(rootProject.libs.rxjava3)

        // Testing
        testImplementation(rootProject.libs.junit.jupiter.api)
        testImplementation(rootProject.libs.junit.jupiter.engine)
        testImplementation(rootProject.libs.mockito.core)
        testImplementation(rootProject.libs.mockito.junit.jupiter)
        testImplementation(rootProject.libs.assertj.core)
    }

    tasks.withType<Test> {
        useJUnitPlatform()
        jvmArgs("--enable-preview")
    }

    tasks.withType<JavaExec> {
        jvmArgs("--enable-preview")
    }

    tasks.withType<Javadoc> {
        val opts = options as StandardJavadocDocletOptions
        opts.addStringOption("-enable-preview", "")
        opts.addStringOption("source", "21")
    }
}

tasks.register("allDeps") {
    description = "Shows dependencies for all subprojects"
    group = "help"
    dependsOn(subprojects.map { "${it.path}:dependencies" })
}
