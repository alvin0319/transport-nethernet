plugins {
    id("java")
    id("application")
}

dependencies {
    implementation(projects.nethernetImpl)
    runtimeOnly(libs.logback.classic)
    implementation(libs.protocol)
    implementation(libs.network)
    implementation(platform(libs.fastutil.bom))
    implementation(libs.fastutil.long.common)
    implementation(libs.fastutil.long.`object`.maps)
}

application {
    mainClass = "dev.minjae.bedrock.nethernet.example.ExampleServer"
}

java {
}
