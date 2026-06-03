plugins {
    id("java-library")
}

dependencies {
    api(libs.protocol)
    api(libs.webrtc.java)
    api(libs.netty.codec.http)
    api(libs.netty.codec.haproxy)
    api(libs.netty.handler)
    api(libs.jose4j)

    runtimeOnly("dev.onvoid.webrtc:webrtc-java:${libs.versions.webrtc.get()}:linux-x86_64")
    runtimeOnly("dev.onvoid.webrtc:webrtc-java:${libs.versions.webrtc.get()}:windows-x86_64")
    runtimeOnly("dev.onvoid.webrtc:webrtc-java:${libs.versions.webrtc.get()}:macos-x86_64")
    runtimeOnly("dev.onvoid.webrtc:webrtc-java:${libs.versions.webrtc.get()}:macos-aarch64")

    compileOnly(libs.network)

    testImplementation("org.junit.jupiter:junit-jupiter:5.10.1")
    testImplementation(libs.netty.buffer)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
    withSourcesJar()
}

tasks.test {
    useJUnitPlatform()
}