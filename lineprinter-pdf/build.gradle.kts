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
    application
}

dependencies {
    api("org.apache.pdfbox:pdfbox:3.0.8")
    implementation("io.github.naofum:thinreports-java:2.1.1")
    // The JCOBOL SYSOUT writer: JCOBOL provides jcobol-jcl when it loads the writer.
    compileOnly("io.github.naofum:jcobol-jcl:${property("jcobolVersion")}")
    testImplementation("io.github.naofum:jcobol-jcl:${property("jcobolVersion")}")

    testImplementation("org.junit.jupiter:junit-jupiter:5.11.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.11.3")
    testImplementation("org.assertj:assertj-core:3.26.3")
}

application {
    mainClass.set("io.github.naofum.lineprinter.Main")
    applicationName = "lp2pdf"
}

/** One runnable jar with all dependencies, for java -jar and registered commands. */
val allJar = tasks.register<Jar>("allJar") {
    group = "build"
    description = "Assembles a runnable jar that includes the dependencies"
    archiveClassifier.set("all")
    manifest {
        attributes("Main-Class" to "io.github.naofum.lineprinter.Main")
    }
    from(sourceSets.main.get().output)
    dependsOn(configurations.runtimeClasspath)
    from({ configurations.runtimeClasspath.get().filter { it.name.endsWith(".jar") }.map { zipTree(it) } })
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/versions/*/module-info.class",
        "module-info.class")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

tasks.named("assemble") {
    dependsOn(allJar)
}