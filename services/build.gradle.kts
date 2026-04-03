/**
 * Services module - API client, MCP, OAuth, hooks, sessions
 * 服务模块 - API 客户端、MCP、OAuth、钩子、会话
 */
dependencies {
    implementation(project(":core"))
    implementation(libs.reactor.netty.http)
    implementation(libs.reactor.core)
}
