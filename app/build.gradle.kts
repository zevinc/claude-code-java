/**
 * App module - Main entry point with Picocli CLI
 * 应用模块 - Picocli CLI 主入口
 */
plugins {
    application
    alias(libs.plugins.graalvm.native)
}

dependencies {
    implementation(project(":core"))
    implementation(project(":engine"))
    implementation(project(":tools"))
    implementation(project(":commands"))
    implementation(project(":services"))
    implementation(project(":ui"))
    implementation(libs.picocli)
    annotationProcessor(libs.picocli.codegen)
}

application {
    mainClass.set("com.anthropic.claudecode.Main")
    applicationName = "claude-code"
}

graalvmNative {
    binaries {
        named("main") {
            imageName.set("claude-code")
            mainClass.set("com.anthropic.claudecode.Main")
            buildArgs.add("--no-fallback")
            buildArgs.add("--enable-preview")
            buildArgs.add("-H:+ReportExceptionStackTraces")
            buildArgs.add("-H:IncludeResources=.*\\.properties")
            buildArgs.add("-H:IncludeResources=logback\\.xml")
            buildArgs.add("-O2")
        }
    }
    metadataRepository {
        enabled.set(true)
    }
}

distributions {
    main {
        distributionBaseName.set("claude-code")
    }
}
