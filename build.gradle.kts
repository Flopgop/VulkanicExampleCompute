plugins {
    id("java")
}

group = "net.flamgop"
version = "1.0-SNAPSHOT"

repositories {
    mavenLocal()
    mavenCentral()
}

dependencies {
    implementation("net.flamgop:vulkanic:0.0.1")
}