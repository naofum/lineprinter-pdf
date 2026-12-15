/*
 * Copyright 2026 Naofumi Fukue
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
plugins {
    java
    checkstyle
    id("com.vanniktech.maven.publish") version "0.37.0" apply false
}

allprojects {
    group = "io.github.naofum"

    repositories {
        mavenCentral()
        // Development versions of JCOBOL, from gradlew publishToMavenLocal in the jcobol project.
        mavenLocal {
            mavenContent {
                snapshotsOnly()
                includeGroup("io.github.naofum")
            }
        }
    }
}

subprojects {
    apply(plugin = "java-library")
    apply(plugin = "checkstyle")

    extensions.configure<JavaPluginExtension> {
        toolchain {
            languageVersion.set(JavaLanguageVersion.of(21))
        }
    }

    extensions.configure<CheckstyleExtension> {
        toolVersion = "14.5.0"
        configFile = rootProject.file("config/checkstyle/checkstyle.xml")
        configProperties = mapOf("charset" to "UTF-8")
        maxWarnings = 0
    }

    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.release.set(21)
    }

    tasks.withType<Jar>().configureEach {
        from(rootProject.file("LICENSE")) {
            into("META-INF")
        }
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
    }
}

configure(subprojects) {
    apply(plugin = "com.vanniktech.maven.publish")
    description = "Prints text and SYSOUT listings as line printer PDF on green bar or custom forms"

    // The published API must stay fully documented: any javadoc warning fails the build.
    tasks.withType<Javadoc>().configureEach {
        (options as StandardJavadocDocletOptions).apply {
            addBooleanOption("Werror", true)
            locale = "en"
        }
    }

    tasks.named<Jar>("jar") {
        manifest {
            attributes(
                "Automatic-Module-Name" to "io.github.naofum.lineprinter",
                "Implementation-Title" to "Line Printer PDF",
                "Implementation-Version" to project.version.toString(),
            )
        }
    }

    extensions.configure<com.vanniktech.maven.publish.MavenPublishBaseExtension> {
        publishToMavenCentral()
        // Central requires signatures; local builds without a key publish unsigned to mavenLocal.
        if (providers.gradleProperty("signingInMemoryKey").isPresent ||
            providers.gradleProperty("signing.keyId").isPresent
        ) {
            signAllPublications()
        }
        coordinates(project.group.toString(), project.name, project.version.toString())
        pom {
            name.set("Line Printer PDF")
            description.set(project.description)
            inceptionYear.set("2026")
            url.set("https://github.com/naofum/lineprinter-pdf")
            licenses {
                license {
                    name.set("The Apache License, Version 2.0")
                    url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                    distribution.set("repo")
                }
            }
            developers {
                developer {
                    id.set("naofum")
                    name.set("Naofumi Fukue")
                    url.set("https://github.com/naofum/")
                }
            }
            scm {
                url.set("https://github.com/naofum/lineprinter-pdf")
                connection.set("scm:git:git://github.com/naofum/lineprinter-pdf.git")
                developerConnection.set("scm:git:ssh://git@github.com/naofum/lineprinter-pdf.git")
            }
            issueManagement {
                system.set("GitHub")
                url.set("https://github.com/naofum/lineprinter-pdf/issues")
            }
        }
    }
}