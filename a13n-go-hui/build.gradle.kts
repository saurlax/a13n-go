plugins {
    kotlin("jvm")
}

group = "com.saurlax.a13ngo"
version = "dev"

repositories {
    mavenCentral()
}

dependencies {
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
}
