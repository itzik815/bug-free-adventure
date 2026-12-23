import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins { alias(libs.plugins.kotlin.jvm) }

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    compileOnly(libs.json) // Android ships org.json itself
    testImplementation(libs.json)
    testImplementation(libs.junit)
}

// Runs a real game host on this computer: ./gradlew :core:devHost
tasks.register<JavaExec>("devHost") {
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("zira.DevHostKt")
    args("${rootDir}/app/src/main/assets/www")
    standardInput = System.`in`
}
