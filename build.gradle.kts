plugins {
    id("java-library")
    id("xyz.jpenilla.run-paper") version "3.0.2"
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

val sqlite by configurations.creating
dependencies {
    sqlite("org.xerial:sqlite-jdbc:3.49.1.0") { isTransitive = false }
    compileOnly("io.papermc.paper:paper-api:26.4.build.+")
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

tasks {
    jar {
        from(sqlite.map { zipTree(it) }) {
            exclude("META-INF/versions/**", "META-INF/MANIFEST.MF", "META-INF/services/**", "module-info.class")
        }
    }
    runServer {
        // Configure the Minecraft version for our task.
        // This is the only required configuration besides applying the plugin.
        // Your plugin's jar (or shadowJar if present) will be used automatically.
        minecraftVersion("26.4")
        jvmArgs("-Xms2G", "-Xmx2G")
    }

    processResources {
        val props = mapOf("version" to version)
        inputs.properties(props)
        filesMatching("plugin.yml") {
            expand(props)
        }
    }
}
