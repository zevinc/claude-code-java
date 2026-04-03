/**
 * UI module - Lanterna terminal UI components
 * UI 模块 - Lanterna 终端 UI 组件
 */
dependencies {
    implementation(project(":core"))
    implementation(project(":engine"))
    implementation(project(":services"))
    implementation(project(":tools"))
    implementation(project(":commands"))
    implementation(libs.lanterna)
    implementation(libs.jansi)
}
