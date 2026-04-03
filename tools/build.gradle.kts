/**
 * Tools module - Tool interface and 25+ tool implementations
 * 工具模块 - Tool 接口和 25+ 工具实现
 */
dependencies {
    implementation(project(":core"))
    implementation(project(":services"))
    implementation(libs.jansi)
    implementation(libs.java.diff.utils)
}
