/*
 * FreeXMLToolkit - Universal Toolkit for XML
 * Copyright (c) Karl Kauc 2024.
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 *
 */

import java.awt.Color as AwtColor
import java.awt.image.BufferedImage
import java.io.StringReader
import java.io.StringWriter
import java.net.URI
import java.util.Date as JavaUtilDate
import java.net.URLEncoder
import java.nio.file.FileSystems
import java.nio.file.Files as NioFiles
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

buildscript {
    repositories {
        mavenCentral()
    }
    dependencies {
        // exact file times in the portable ZIPs (addExactZipTimes)
        classpath("org.apache.commons:commons-compress:1.28.0")
    }
}

plugins {
    java
    application
    idea
    jacoco
    pmd
    checkstyle
    id("com.github.spotbugs") version "6.5.15"
    id("com.diffplug.spotless") version "8.12.0"
    id("io.github.ben-manes.versions") version "0.67.0"
    // Software bill of materials (CycloneDX) for every release: ./gradlew cyclonedxBom
    id("org.cyclonedx.bom") version "3.6.1"
}

version = "3.13.0"

// SBOM: only what ships (runtime classpath), not test or code-analysis tools. The release
// workflow attaches build/reports/cyclonedx-direct/bom.{json,xml} to every GitHub release.
tasks.cyclonedxDirectBom {
    includeConfigs.set(listOf("runtimeClasspath"))
    projectType.set(org.cyclonedx.model.Component.Type.APPLICATION)
}

// MSI UpgradeCode. Pinned to the value jpackage derived from vendor + name up to 2.4.0, so
// existing installations keep upgrading in place and winget can match the package.
// Never change it.
val WINDOWS_UPGRADE_UUID = "11DB45AD-E06B-3CE5-914E-EDDFE486316E"

group = "org.fxt"

repositories {
    mavenCentral()
    gradlePluginPortal()
}

// JavaFX is included in Liberica Full JDK - no separate configuration needed

application {
    // not FxtGui: an Application main class makes the launcher start the toolkit before main (see FxtLauncher)
    mainClass.set("org.fxt.freexmltoolkit.FxtLauncher")
}

// Patched third-party sources (own license, see src/flowless/PATCHES.md); kept out of src/main/java so the
// project's guard tests do not scan them
sourceSets {
    main {
        java.srcDir("src/flowless/java")
    }
}

// Saxon HE 13 for the external-processor tests (RealXsltProcessorsTest): on no class path, handed to the
// tests as a path list (fxt.test.saxon13.classpath), run with java in a process of its own.
val saxon13: Configuration = configurations.create("saxon13") {
    isTransitive = false
    isCanBeConsumed = false
}

// The jars SaxonInstaller downloads (ARTIFACTS, versions + SHA-256 pinned there) are the jars the tests
// run: their coordinates are read from its Maven paths, so the two cannot drift apart and Dependabot
// (which would bump only this side) never sees them.
val saxonInstallerArtifacts: List<String> = Regex(""""([\w./-]+)/([\w.-]+)/([\w.-]+)/[\w.-]+\.jar"""")
    .findAll(file("src/main/java/org/fxt/freexmltoolkit/service/xsltproc/SaxonInstaller.java").readText())
    .map { m -> "${m.groupValues[1].replace('/', '.')}:${m.groupValues[2]}:${m.groupValues[3]}" }
    .toList()
    .also { require(it.size >= 2) { "SaxonInstaller.ARTIFACTS not found: $it" } }

dependencies {
    saxonInstallerArtifacts.forEach { saxon13(it) }

    // Pinned to 12.10: XML Calabash 3 (also 3.1.0) is compiled against Saxon 12.10 internals
    // (Saxon 13 support: codeberg.org/xmlcalabash/xmlcalabash3/issues/717). Move to 13.x once Calabash
    // supports it. Until then Saxon HE 13 runs as an external XSLT processor in its own process
    // (service/xsltproc/SaxonInstaller downloads it; the tests get it from the saxon13 configuration).
    implementation("net.sf.saxon:Saxon-HE:12.10")

    // XProc 3.0/3.1 pipeline engine (MIT)
    implementation("com.xmlcalabash:xmlcalabash:3.1.4") {
        // project routes SLF4J -> Log4j2 (log4j-slf4j2-impl); Calabash's log4j-to-slf4j would recurse
        exclude(group = "org.apache.logging.log4j", module = "log4j-to-slf4j")
        // CLI-only dead weight (interactive debugger terminal)
        exclude(group = "org.jline")
    }
    // XML Calabash's resolver (same version): XProcSecurity restricts its network access
    implementation("org.xmlresolver:xmlresolver:6.2.1")
    // RELAX NG validation (Jing) and DTD / RELAX NG to XSD conversion for IntelliSense (Trang), BSD-3-Clause.
    // Jing's old Saxon 9.6 (used only by its Schematron bridge) is excluded: Saxon 12 is on the path.
    implementation("org.relaxng:jing:20241231") {
        exclude(group = "net.sf.saxon", module = "Saxon-HE")
    }
    implementation("org.relaxng:trang:20241231")

    // XSD 1.1 support with assertions - use special Xerces build from exist-db
    // This version includes XSD 1.1 support with assertions
    implementation("org.exist-db.thirdparty.xerces:xercesImpl:2.12.2") {
        artifact {
            classifier = "xml-schema-1.1"
        }
    }
    // XPath 2.0 processor required for XSD 1.1 assertions
    runtimeOnly("org.exist-db.thirdparty.org.eclipse.wst.xml:xpath2:1.2.0")
    // Java CUP runtime required for XPath 2.0 processor
    runtimeOnly("edu.princeton.cup:java-cup:10k")

    implementation("jakarta.xml.bind:jakarta.xml.bind-api:4.0.6")
    implementation("com.google.code.gson:gson:2.15.0")
    // YAML 1.2 reader for the XML/JSON/YAML conversion (DataFormatConverter); already pulled in by jackson-dataformat-yaml
    implementation("org.snakeyaml:snakeyaml-engine:3.2")
    // XML-aware comparison (XmlStructuralDiff): structural diff with element matching
    implementation("org.xmlunit:xmlunit-core:2.14.1")
    // ${xmlunit.ignore} / isNumber / matchesRegex / isDateTime in the expected document (Compare, scenario checks)
    implementation("org.xmlunit:xmlunit-placeholders:2.14.1")
    // XSpec test framework (stylesheets for XSLT, XQuery and Schematron tests; MIT) - XSpecRunner
    implementation("io.xspec:xspec:4.1.2") {
        isTransitive = false
    }

    // JSON Editor support
    implementation("de.marhali:json5-java:3.0.0")                  // JSON5 support (comments, trailing commas)
    implementation("com.networknt:json-schema-validator:3.0.9")    // JSON Schema validation
    implementation("com.jayway.jsonpath:json-path:3.0.0")          // JSONPath queries
    // Icons are rendered by the in-house IconifyIcon control (controls/icons) using bundled
    // Iconify SVG data under resources/icons/iconify/. Ikonli was removed in favour of it.

    implementation("org.fxmisc.richtext:richtextfx:0.11.7") {
        // Flowless 0.7.4 is compiled from src/flowless/java with a patch: folded (hidden) lines get no cell
        // (folding <Funds> in a FundsXML file built 24,000 cells and froze the app). See src/flowless/PATCHES.md.
        exclude(group = "org.fxmisc.flowless", module = "flowless")
    }

    // Side-by-side diff/merge for XML & XSD text editors
    implementation("io.github.java-diff-utils:java-diff-utils:4.18")

    implementation("org.apache.logging.log4j:log4j-api:2.26.1")
    implementation("org.apache.logging.log4j:log4j-core:2.26.1")
    implementation("org.apache.logging.log4j:log4j-slf4j2-impl:2.26.1")

    implementation("org.apache.santuario:xmlsec:4.0.4")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.87")

    implementation("org.controlsfx:controlsfx:11.2.7")
    // Native macOS application/window menu (only touched on macOS, see app/MacMenuIntegration).
    // Also brings JNA (via jfa), which app/MacGlassOpenUrls uses for the macOS open-file events.
    implementation("de.jangassen:nsmenufx:3.1.0") {
        // JavaFX comes from the Liberica Full JDK; keep the library's OpenJFX 11 jars off the classpath
        exclude(group = "org.openjfx")
    }

    implementation("org.apache.xmlgraphics:fop:2.12")
    implementation("org.apache.pdfbox:pdfbox:3.0.8")
    // HTML → PDF/A-3 (PK rule report as an archivable PDF, service/pdf/PdfA3Renderer); LGPL-2.1+, on the same PDFBox 3.0.8
    implementation("io.github.openhtmltopdf:openhtmltopdf-pdfbox:1.4.1")
    implementation("org.apache.xmlgraphics:batik-svggen:1.20")
    implementation("org.apache.xmlgraphics:batik-all:1.20")
    implementation("org.apache.xmlgraphics:batik-transcoder:1.20")

    implementation("org.apache.poi:poi:6.0.1")
    implementation("org.apache.poi:poi-ooxml:6.0.1")

    implementation("org.apache.commons:commons-lang3:3.22.0")
    implementation("commons-io:commons-io:2.22.0")
    implementation("org.apache.commons:commons-text:1.15.0")
    implementation("commons-validator:commons-validator:1.11.0")

    implementation("fr.brouillard.oss:cssfx:11.5.1")
    implementation("org.thymeleaf:thymeleaf:3.1.8.RELEASE")
    implementation("com.vladsch.flexmark:flexmark-all:0.64.8")
    implementation("org.jsoup:jsoup:1.24.1") // HTML documents: element at the caret, checks (also via flexmark)
    implementation("jakarta.activation:jakarta.activation-api:2.1.4")

    // Security: transitive versions with known vulnerabilities lifted (OSV scan, November 2026).
    // ognl comes with Thymeleaf (since 3.1.7 it declares 3.4.x itself, which fixes CVE-2026-113730).
    implementation(platform("com.fasterxml.jackson:jackson-bom:2.23.1")) // via XML Calabash
    constraints {
        implementation("tools.jackson.core:jackson-core:3.3.1") { because("CVE fix; via json-schema-validator") }
        implementation("tools.jackson.core:jackson-databind:3.3.1") { because("CVE fix; via json-schema-validator") }
        implementation("org.jsoup:jsoup:1.24.1") { because("CVE fix; via flexmark") }
        testImplementation("org.assertj:assertj-core:3.27.7") { because("CVE fix; via TestFX") }
        implementation("io.opentelemetry:opentelemetry-api:1.69.1") { because("CVE-2026-118259") }
        implementation("io.projectreactor:reactor-core:3.9.1") { because("MCP SDK 2.2.0 declares the release candidate 3.9.0-RC1") }
        implementation("com.fasterxml.woodstox:woodstox-core:7.3.0") { because("jackson-bom 2.23 no longer lifts it; xmlsec alone pulls 7.1.0") }
    }

    implementation("org.apache.httpcomponents.core5:httpcore5-h2:5.5.1")
    implementation("org.apache.httpcomponents.client5:httpclient5:5.7")

    implementation("com.github.mifmif:generex:1.0.2")
    implementation("com.github.curious-odd-man:rgxgen:3.1")

    // Command-line interface (fxt-cli, org.fxt.freexmltoolkit.cli)
    implementation("info.picocli:picocli:4.7.7")

    // MCP server (fxt-cli mcp, org.fxt.freexmltoolkit.service.ai.mcp only - AiLayeringGuardTest); decision D4 in
    // docs/superpowers/reports/2026-11-10-mcp-implementation-decision.md. Adds reactor-core + reactive-streams;
    // slf4j, Jackson 3 and json-schema-validator resolve to the versions already pinned here.
    implementation("io.modelcontextprotocol.sdk:mcp-core:2.2.1")
    implementation("io.modelcontextprotocol.sdk:mcp-json-jackson3:2.2.1")

    // Anthropic provider of the AI assistant (decision D13): the official SDK, used only in
    // org.fxt.freexmltoolkit.service.ai.provider.anthropic (AiLayeringGuardTest), on a transport over
    // ConnectionService (no OkHttp: anthropic-java-core, not anthropic-java).
    implementation("com.anthropic:anthropic-java-core:3.27.0")

    // Note: Guice 7.0.0 doesn't support Java 25 (class file version 69)
    // Using manual DI pattern instead - see org.fxt.freexmltoolkit.di package

    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.junit.platform:junit-platform-launcher") // also compiled against: WebKitExitGuardListener
    testImplementation("org.mockito:mockito-core:5.25.0")
    testImplementation("org.mockito:mockito-junit-jupiter:5.25.0")
    // PDF/A validation (veraPDF, the reference validator) for the PDF/A-3 output of service/pdf
    testImplementation("org.verapdf:validation-model-jakarta:1.30.4")
    testImplementation("org.testfx:testfx-core:4.0.18")
    testImplementation("org.testfx:testfx-junit5:4.0.18")
    testImplementation("org.testfx:openjfx-monocle:21.0.2")
    testImplementation("org.hamcrest:hamcrest:3.0")

    implementation(platform("com.helger.schematron:ph-schematron-parent-pom:10.3.6"))
    implementation("com.helger.schematron:ph-schematron-api:10.3.6")
    runtimeOnly("org.glassfish.jaxb:jaxb-runtime:4.0.10") // JAXB impl for ph-schematron's SVRL marshalling
    implementation("com.helger.schematron:ph-schematron-xslt:10.3.6")
    implementation("com.helger.schematron:ph-schematron-pure:10.3.6")
    implementation("com.helger.schematron:ph-schematron-schxslt2:10.3.6")
}

// Java Toolchain Configuration - Use JDK with JavaFX included
// REQUIREMENTS for cross-platform builds:
// - JDK must include JavaFX modules (Liberica Full JDK, Azul Zulu FX, etc.)
// - For GitHub Actions: Configure JDK setup action with appropriate distribution
// - For local development: Set JAVA_HOME to JDK with JavaFX or use toolchain auto-provisioning
java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25) // Use Java 25 with JavaFX
        vendor = JvmVendorSpec.BELLSOFT  // Use Liberica Full JDK with JavaFX
    }
}


// Exclude old SLF4J bindings to avoid conflicts with SLF4J 2.x
configurations.all {
    exclude(group = "org.slf4j", module = "slf4j-simple")
    exclude(group = "org.slf4j", module = "slf4j-log4j12")
    exclude(group = "org.slf4j", module = "slf4j-jdk14")
    exclude(group = "ch.qos.logback", module = "logback-classic")
    // flexmark-all (direct and via XML Calabash) brings its unused PDF converter with openhtmltopdf 1.0.10 for PDFBox 2:
    // the same packages as the openhtmltopdf 1.4.1 fork the PK PDF/A report uses
    exclude(group = "com.vladsch.flexmark", module = "flexmark-pdf-converter")
    exclude(group = "com.openhtmltopdf")
}

tasks {
    withType<JavaCompile> {
        options.compilerArgs.add("-Xlint:deprecation,unchecked,rawtypes,cast")
        options.compilerArgs.add("--enable-preview")
        // MacOpenFilesHandler hooks Glass's open-files event (macOS "Open With").
        options.compilerArgs.addAll(listOf("--add-exports", "javafx.graphics/com.sun.glass.ui=ALL-UNNAMED"))
    }

    withType<Test> {
        jvmArgs("--enable-preview", "--enable-native-access=ALL-UNNAMED", "--enable-native-access=javafx.graphics", "--enable-native-access=javafx.web")
        // the packages run with compact object headers (guiJavaOptions): test with them too
        jvmArgs("-XX:+UseCompactObjectHeaders")

        // Isolate the app's properties file: PropertiesServiceImpl resolves
        // FreeXmlToolkit.properties relative to the working directory (= the repo root
        // under Gradle), so without this override test runs rewrite the developer's
        // REAL configuration (observed: flipped toolbar.show.labels, test identities,
        // JUnit temp paths in the recent-files list). Each test task starts from a
        // fresh file under build/ instead.
        val isolatedProps = layout.buildDirectory.file("test-work/FreeXmlToolkit.properties")
        systemProperty("fxt.properties.file", isolatedProps.get().asFile.absolutePath)
        // Likewise, redirect user.home: everything the app persists under
        // ~/.freeXmlToolkit (favorites.json, usage statistics, saved queries,
        // templates, snippets, FundsXML metadata, caches) must land in build/,
        // never in the developer's real home directory.
        val isolatedHome = layout.buildDirectory.dir("test-home")
        systemProperty("user.home", isolatedHome.get().asFile.absolutePath)
        // No network access from schema parsing in tests: the namespace-URL import
        // fallback (XsdNodeFactory) would otherwise try to download schemas for every
        // unresolvable http-namespace import (e.g. xmldsig in FundsXML fixtures).
        // Tests that cover the fallback re-enable it with an injected downloader.
        systemProperty("fxt.schema.namespaceFallback", "false")
        // Tests never write downloaded schemas next to their fixtures (LocalSchemaCopies);
        // the tests of that feature switch it on themselves.
        systemProperty("fxt.schema.localCopies", "false")
        // A request on the FX thread fails the test (ConnectionServiceImpl); users only get a log entry
        systemProperty("fxt.network.failOnFxThread", "true")
        // Tests see the English texts whatever the machine's language
        systemProperty("fxt.locale", "en")
        // Telemetry kill switch: tests must never record or send anonymous usage/error
        // telemetry (TelemetryServiceImpl.isKillSwitchActive). Applies to every Test task
        // (test, docScreenshots, perfBenchmark, sampleXmlAudit).
        systemProperty("fxt.telemetry.disabled", "true")
        // Saxon HE 13 jars for RealXsltProcessorsTest (never on the test class path: one Saxon per JVM)
        val saxon13Files = saxon13
        inputs.files(saxon13Files)
        jvmArgumentProviders.add(CommandLineArgumentProvider {
            listOf("-Dfxt.test.saxon13.classpath=" + saxon13Files.asPath)
        })
        doFirst {
            val propsFile = isolatedProps.get().asFile
            propsFile.parentFile.mkdirs()
            propsFile.delete() // defaults, not stale state from a previous run
            val homeDir = isolatedHome.get().asFile
            homeDir.deleteRecursively()
            homeDir.mkdirs()
        }
    }

    withType<JavaExec> {
        jvmArgs(
            "--enable-preview",
            // as the packages (guiJavaOptions)
            "-XX:+UseCompactObjectHeaders",
            "--enable-native-access=ALL-UNNAMED",
            "--enable-native-access=javafx.graphics",
            "--enable-native-access=javafx.web",
            // Lets RenderingStatus read the active Prism pipeline (Settings > Rendering status).
            "--add-exports", "javafx.graphics/com.sun.prism=ALL-UNNAMED",
            // MacOpenFilesHandler (macOS "Open With").
            "--add-exports", "javafx.graphics/com.sun.glass.ui=ALL-UNNAMED",
            // No -Dprism.order here: FxtGui auto-detects HW vs. SW rendering at startup
            // (Settings > Rendering: Auto/Hardware/Software). To force a pipeline while
            // developing, pass e.g. -Dprism.order=sw explicitly on the command line.
            "-Dprism.verbose=false",       // Reduce graphics logging
            // Keep stack traces of exceptions the JIT would otherwise throw pre-allocated
            // (a hot NullPointerException is logged without any trace otherwise).
            "-XX:-OmitStackTraceInFastThrow",
            // Repeated strings of large documents (the editor's lines "</order>", values such as
            // "EUR") share one character array; G1 does it in the background
            "-XX:+UseStringDeduplication"
        )
        // Max heap per run, e.g. `./gradlew run -Pheap=12g`; without it the JVM default
        // (a quarter of the physical memory) applies.
        (findProperty("heap") as String?)?.let { maxHeapSize = it }
        // Dev runs log into the project's logs/ folder (log4j2.xml defaults to ~/.freeXmlToolkit/logs)
        systemProperty("fxt.log.dir", layout.projectDirectory.dir("logs").asFile.absolutePath)
        // Dev runs report meta.channel=dev even when they carry a real version number
        // (TelemetryServiceImpl.channel), so they never count as release usage.
        systemProperty("fxt.telemetry.channel", "dev")
        // Dev runs (gradlew run / demos) never send telemetry; opt in explicitly with
        // `./gradlew run -Dfxt.telemetry.force=true` to test against the real endpoint.
        if (System.getProperty("fxt.telemetry.force") == "true") {
            systemProperty("fxt.telemetry.force", "true")
            System.getProperty("fxt.telemetry.endpoint")?.let { systemProperty("fxt.telemetry.endpoint", it) }
        } else {
            systemProperty("fxt.telemetry.disabled", "true")
        }
    }
}

// Generate build-info.properties so the app can show version+build time at runtime
// (also works in IDE/gradle run, not just packaged JARs).
val buildInfoMap = mapOf(
    "version" to project.version.toString(),
    "buildTimestamp" to OffsetDateTime
        .now(ZoneOffset.UTC)
        .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
    "vendor" to "Karl Kauc"
)

val generateBuildInfo = tasks.register("generateBuildInfo") {
    val outDir = layout.buildDirectory.dir("generated/resources/build-info")
    outputs.dir(outDir)
    inputs.properties(buildInfoMap)
    doLast {
        val target = outDir.get().asFile
        target.mkdirs()
        target.resolve("build-info.properties").writeText(
            buildInfoMap.entries.joinToString(System.lineSeparator()) { "${it.key}=${it.value}" } +
                    System.lineSeparator()
        )
    }
}

// Exclude node_modules from resources processing and include generated build-info
tasks.processResources {
    exclude("**/node_modules/**")
    from(generateBuildInfo)
}

tasks.jar {
    // The patched Flowless sources are compiled into this jar: ship their BSD-2 license and the patch notes
    from("src/flowless") {
        include("LICENSE", "PATCHES.md")
        into("META-INF/flowless")
    }
    archiveBaseName.set("FreeXmlToolkit")
    archiveClassifier.set("")
    archiveVersion.set("")
    manifest {
        // Class-Path dynamisch aus runtimeClasspath erzeugen, referenziert lib/<jar>
        val cp = configurations.runtimeClasspath.get()
            .files
            .filter { it.name.endsWith(".jar") }
            .sortedBy { it.name }
            .joinToString(" ") { "lib/${it.name}" }

        attributes(
            "Main-Class" to application.mainClass,
            "Implementation-Title" to "FreeXmlToolkit",
            "Implementation-Version" to project.version,
            "Implementation-Vendor" to "Karl Kauc",
            "Class-Path" to cp
        )
    }

    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    exclude("META-INF/*.RSA", "META-INF/*.DSA", "META-INF/*.SF")
    exclude("**/node_modules/**")
}

tasks.test {
    useJUnitPlatform()
    // Each test class runs in a fresh JVM. JavaFX/Monocle toolkit initialization is a
    // one-shot per-JVM operation: once it fails (or is left in a bad state) by one test,
    // every subsequent UI test in the same JVM cascade-fails with
    // "Could not initialize class javafx.scene.control.*". Forking per class isolates the
    // toolkit and keeps the suite green. Because each JVM now runs a single class instead
    // of all ~513, a modest heap is sufficient (the old 16G was only needed to survive the
    // whole suite accumulating in one JVM).
    forkEvery = 1
    // Run forks sequentially: the headless TestFX/Monocle UI tests are sensitive to async-timing
    // races, and two forks competing for the toolkit/CPU is the main trigger. A single fork lane
    // keeps the suite deterministic. (The Gradle test-retry plugin is intentionally NOT used: its
    // bundled ASM cannot parse Java 25 class files and corrupts failure handling.)
    maxParallelForks = 1
    maxHeapSize = "3g"

    testLogging {
        events("passed", "skipped", "failed")
    }
    // JVM arguments required for Mockito/Objenesis with Java 21+ and JavaFX
    jvmArgs(
        "--add-opens", "java.base/java.lang=ALL-UNNAMED",
        "--add-opens", "java.base/java.lang.reflect=ALL-UNNAMED",
        "--add-opens", "java.base/java.util=ALL-UNNAMED",
        "--add-opens", "java.base/java.io=ALL-UNNAMED",
        "--add-opens", "java.base/java.nio=ALL-UNNAMED",
        "--add-opens", "java.base/java.lang.invoke=ALL-UNNAMED",
        // Required for Mockito/Objenesis on Java 25+
        "--add-opens", "java.base/sun.reflect.generics.reflectiveObjects=ALL-UNNAMED",
        "--add-opens", "java.base/jdk.internal.misc=ALL-UNNAMED",
        "--add-opens", "java.base/sun.nio.ch=ALL-UNNAMED",
        "--add-opens", "java.base/java.util.concurrent.atomic=ALL-UNNAMED",
        "--add-opens", "java.base/jdk.internal.vm.annotation=ALL-UNNAMED",
        "--add-opens", "java.base/sun.security.ssl=ALL-UNNAMED",
        // JavaFX module opens for testing (TestFX + Monocle headless)
        "--add-opens", "javafx.graphics/com.sun.javafx.application=ALL-UNNAMED",
        "--add-opens", "javafx.graphics/com.sun.glass.ui=ALL-UNNAMED",
        "--add-opens", "javafx.graphics/com.sun.javafx.tk=ALL-UNNAMED",
        "--add-opens", "javafx.graphics/com.sun.prism=ALL-UNNAMED",
        "--add-opens", "javafx.graphics/com.sun.glass.utils=ALL-UNNAMED",
        "--add-opens", "javafx.graphics/javafx.stage=ALL-UNNAMED",
        "--add-opens", "javafx.graphics/javafx.scene=ALL-UNNAMED",
        "--add-opens", "javafx.graphics/com.sun.javafx.util=ALL-UNNAMED",
        "--add-opens", "javafx.graphics/com.sun.javafx.sg.prism=ALL-UNNAMED",
        "--add-opens", "javafx.graphics/com.sun.prism.impl=ALL-UNNAMED",
        "--add-opens", "javafx.graphics/com.sun.javafx.geom=ALL-UNNAMED",
        "--add-opens", "javafx.graphics/com.sun.javafx.scene=ALL-UNNAMED",
        "--add-opens", "javafx.base/com.sun.javafx.runtime=ALL-UNNAMED",
        "--add-opens", "javafx.base/com.sun.javafx.logging=ALL-UNNAMED",
        "--add-opens", "javafx.base/com.sun.javafx.reflect=ALL-UNNAMED",
        "--add-opens", "javafx.controls/javafx.scene.control=ALL-UNNAMED",
        "--add-opens", "javafx.controls/com.sun.javafx.scene.control=ALL-UNNAMED",
        "--add-opens", "javafx.controls/com.sun.javafx.scene.control.behavior=ALL-UNNAMED",
        // Additional exports for native access (Monocle headless platform)
        "--add-exports", "javafx.graphics/com.sun.glass.ui=ALL-UNNAMED",
        "--add-exports", "javafx.graphics/com.sun.javafx.application=ALL-UNNAMED",
        "--add-exports", "javafx.graphics/com.sun.javafx.util=ALL-UNNAMED",
        "--add-exports", "javafx.graphics/com.sun.glass.ui.monocle=ALL-UNNAMED",
        // MonocleClipboardDelegate implements com.sun.glass.ui.delegate.ClipboardDelegate;
        // without this export, Clipboard.getSystemClipboard() throws IllegalAccessError in
        // headless tests (superinterface check).
        "--add-exports", "javafx.graphics/com.sun.glass.ui.delegate=ALL-UNNAMED",
        "--add-exports", "javafx.graphics/com.sun.javafx.tk=ALL-UNNAMED",
        "--add-exports", "javafx.graphics/com.sun.prism=ALL-UNNAMED",
        "--add-exports", "javafx.graphics/com.sun.javafx.sg.prism=ALL-UNNAMED",
        "--add-exports", "javafx.graphics/com.sun.javafx.geom=ALL-UNNAMED",
        "--add-exports", "javafx.graphics/com.sun.javafx.scene=ALL-UNNAMED",
        "--add-exports", "javafx.base/com.sun.javafx.logging=ALL-UNNAMED",
        // Headless mode for JavaFX tests
        "-Djava.awt.headless=true",
        "-Dtestfx.robot=glass",
        "-Dtestfx.headless=true",
        "-Dprism.order=sw",
        "-Dprism.text=t2k",
        "-Dglass.platform=Monocle",
        "-Dmonocle.platform=Headless"
    )

    // Forward the opt-in flag for FundsXmlDownloadIntegrationTest (real GitHub).
    System.getProperty("fundsxml.integration")?.let { systemProperty("fundsxml.integration", it) }

    // Forward the opt-in flag for NamespaceUrlImportIntegrationTest (real W3C download).
    System.getProperty("namespace.integration")?.let { systemProperty("namespace.integration", it) }

    // Suppress the modal action-failure dialogs (DialogHelper.notifyActionFailure) during tests:
    // several TestFX tests deliberately exercise error paths, and a blocking showAndWait() on the
    // FX thread would freeze the headless suite.
    systemProperty("fxt.suppressErrorDialogs", "true")
    systemProperty("fxt.suppressExportDialogs", "true")
    systemProperty("fxt.telemetry.disabled", "true") // also set for all Test tasks in withType<Test>

    // The documentation screenshot generator must NOT run as part of the normal test suite:
    // it requires a real (non-Monocle) display and writes binary assets into docs/img.
    // PerfBenchmark is a non-gating ~30s benchmark (no assertions) — run it via the
    // dedicated `perfBenchmark` task instead. Both excludes must apply.
    filter {
        excludeTestsMatching("*DocScreenshotGenerator*")
        excludeTestsMatching("*DocVideo")
        excludeTestsMatching("*PerfBenchmark*")
        // Feasibility "spike" tests assert hard wall-clock budgets (e.g. expand ≤ 100ms) that are
        // inherently flaky under headless CI / shared-machine load. Their conclusions are already
        // recorded in the design docs, so they are non-gating like the perf benchmark above.
        excludeTestsMatching("*SpikeTest*")
        // Long-running, non-gating corpus audit of the sample XML generator — run it via the
        // dedicated `sampleXmlAudit` task instead.
        excludeTestsMatching("*RealWorldAuditTest*")
    }

    // Sharding for CI (.github/workflows/tests.yml): -PtestShards=N -PtestShard=I runs only the test
    // classes whose top-level class name hashes to I, so N jobs together run the whole suite once.
    // Nested and inner classes stay with their top-level class.
    val testShards = (findProperty("testShards") as String?)?.toInt() ?: 1
    val testShard = (findProperty("testShard") as String?)?.toInt() ?: 0
    if (testShards > 1) {
        require(testShard in 0 until testShards) { "testShard must be in 0..${testShards - 1}" }
        exclude { element ->
            val path = element.relativePath.pathString
            !element.isDirectory && path.endsWith(".class") &&
                Math.floorMod(path.removeSuffix(".class").substringBefore('$').hashCode(), testShards) != testShard
        }
    }
}

// Documentation screenshot generator.
// Launches the REAL application on a real X display (run under `xvfb-run`) with software
// rendering, drives navigation programmatically, and captures full-window PNGs into docs/img.
// Unlike `test`, it deliberately omits the Monocle/headless system properties so that JavaFX
// popups render as real windows and java.awt.Robot can capture them.
//   xvfb-run -a -s "-screen 0 1680x1050x24" ./gradlew docScreenshots
// AI evaluation set against a real model (not part of `test`):
//   ./gradlew aiEval -Pai.baseUrl=http://localhost:11434/v1 -Pai.model=qwen2.5-coder:7b
//   FXT_AI_KEY=… ./gradlew aiEval -Pai.kind=anthropic -Pai.baseUrl=https://api.anthropic.com -Pai.model=…
// Writes build/ai-eval.md. -Pai.cases=q01,t02 runs a subset, -Pai.levels=SCHEMA,STRUCTURE,EXCERPTS other data levels.
tasks.register<JavaExec>("aiEval") {
    group = "verification"
    description = "Runs the AI evaluation set against the model given by -Pai.baseUrl / -Pai.model"
    dependsOn("testClasses")
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("org.fxt.freexmltoolkit.service.ai.eval.AiEvalRunner")
    jvmArgs("--enable-preview", "-Djava.awt.headless=true", "-Dfxt.schema.localCopies=false")
    listOf("ai.baseUrl", "ai.model", "ai.kind", "ai.cases", "ai.levels", "ai.answers").forEach { name ->
        project.findProperty(name)?.let { systemProperty(name, it.toString()) }
    }
}

tasks.register<Test>("docScreenshots") {
    group = "documentation"
    description = "Generate missing documentation screenshots into docs/img (run under xvfb-run)."
    useJUnitPlatform()
    maxHeapSize = "8G"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    testLogging { events("passed", "skipped", "failed") }
    filter { includeTestsMatching("*DocScreenshotGenerator*") }
    // Paths in the screenshots (status bar, recent files, Settings) must not name the developer's
    // home folder: the generators open copies under one neutral root (screenshots/DocFiles), and
    // the application's own folder (~/.freeXmlToolkit) lives there too.
    val docsRoot = File(System.getProperty("java.io.tmpdir"), "FreeXmlToolkit-docs")
    systemProperty("fxt.docs.root", docsRoot.absolutePath)
    systemProperty("user.home", File(docsRoot, "home").absolutePath)
    doFirst {
        docsRoot.deleteRecursively()
        File(docsRoot, "home").mkdirs()
    }
    // Same module opens/exports as `test`, but with a real display + software rendering.
    jvmArgs(
        "--add-opens", "java.base/java.lang=ALL-UNNAMED",
        "--add-opens", "java.base/java.lang.reflect=ALL-UNNAMED",
        "--add-opens", "java.base/java.util=ALL-UNNAMED",
        "--add-opens", "java.base/java.io=ALL-UNNAMED",
        "--add-opens", "java.base/java.nio=ALL-UNNAMED",
        "--add-opens", "javafx.graphics/com.sun.javafx.application=ALL-UNNAMED",
        "--add-opens", "javafx.graphics/com.sun.glass.ui=ALL-UNNAMED",
        "--add-opens", "javafx.graphics/com.sun.javafx.tk=ALL-UNNAMED",
        "--add-opens", "javafx.graphics/com.sun.prism=ALL-UNNAMED",
        "--add-opens", "javafx.graphics/javafx.stage=ALL-UNNAMED",
        "--add-opens", "javafx.graphics/javafx.scene=ALL-UNNAMED",
        "--add-exports", "javafx.graphics/com.sun.glass.ui=ALL-UNNAMED",
        "--add-exports", "javafx.graphics/com.sun.javafx.application=ALL-UNNAMED",
        "-Djava.awt.headless=false",
        "-Dtestfx.robot=awt",
        "-Dprism.order=sw",
        "-Dprism.text=t2k",
        "-Dglass.gtk.uiScale=1.0"
    )
}

// Tutorial videos: `python3 scripts/make-video.py <storyboard> --lang de` speaks the storyboard
// (videos/<id>.json), runs this task under Xvfb (1920x1080) to record the scenario class, and cuts
// the film. The scenarios are the `*DocVideo` classes next to the screenshot generators.
tasks.register<Test>("docVideos") {
    group = "documentation"
    description = "Record the screen part of a tutorial video (started by scripts/make-video.py)."
    useJUnitPlatform()
    maxHeapSize = "8G"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    testLogging { events("passed", "skipped", "failed") }
    filter { includeTestsMatching("*DocVideo") }
    outputs.upToDateWhen { false }
    // no coverage agent: it only slows the recording down
    extensions.configure<JacocoTaskExtension> { isEnabled = false }
    // -Pvideo.dir: the folder with timing.json, where screen.mkv and events.json go; -Pvideo.lang: UI language
    systemProperty("fxt.video.dir", (findProperty("video.dir") as String?) ?: "build/videos/scratch")
    // in doFirst: the settings shared by all Test tasks pin fxt.locale=en
    doFirst { systemProperty("fxt.locale", (findProperty("video.lang") as String?) ?: "en") }
    systemProperty("fxt.suppressExportDialogs", "true")
    // Paths in the screenshots (status bar, recent files, Settings) must not name the developer's
    // home folder: the generators open copies under one neutral root (screenshots/DocFiles), and
    // the application's own folder (~/.freeXmlToolkit) lives there too.
    val docsRoot = File(System.getProperty("java.io.tmpdir"), "FreeXmlToolkit-video")
    systemProperty("fxt.docs.root", docsRoot.absolutePath)
    systemProperty("user.home", File(docsRoot, "home").absolutePath)
    doFirst {
        docsRoot.deleteRecursively()
        File(docsRoot, "home").mkdirs()
    }
    // Same module opens/exports as `test`, but with a real display + software rendering.
    jvmArgs(
        "--add-opens", "java.base/java.lang=ALL-UNNAMED",
        "--add-opens", "java.base/java.lang.reflect=ALL-UNNAMED",
        "--add-opens", "java.base/java.util=ALL-UNNAMED",
        "--add-opens", "java.base/java.io=ALL-UNNAMED",
        "--add-opens", "java.base/java.nio=ALL-UNNAMED",
        "--add-opens", "javafx.graphics/com.sun.javafx.application=ALL-UNNAMED",
        "--add-opens", "javafx.graphics/com.sun.glass.ui=ALL-UNNAMED",
        "--add-opens", "javafx.graphics/com.sun.javafx.tk=ALL-UNNAMED",
        "--add-opens", "javafx.graphics/com.sun.prism=ALL-UNNAMED",
        "--add-opens", "javafx.graphics/javafx.stage=ALL-UNNAMED",
        "--add-opens", "javafx.graphics/javafx.scene=ALL-UNNAMED",
        "--add-exports", "javafx.graphics/com.sun.glass.ui=ALL-UNNAMED",
        "--add-exports", "javafx.graphics/com.sun.javafx.application=ALL-UNNAMED",
        "-Djava.awt.headless=false",
        "-Dtestfx.robot=awt",
        "-Dprism.order=sw",
        "-Dprism.text=t2k",
        "-Dglass.gtk.uiScale=1.0"
    )
}

// Non-gating performance benchmark.
// PerfBenchmark prints median timings (no assertions) and takes ~30s, so it is excluded
// from the normal `test` task and run on demand for before/after measurement:
//   ./gradlew perfBenchmark
tasks.register<Test>("perfBenchmark") {
    group = "verification"
    description = "Run the non-gating PerfBenchmark (prints PERF median timings; ~30s)."
    useJUnitPlatform()
    maxHeapSize = "8G"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    testLogging {
        events("passed", "skipped", "failed")
        showStandardStreams = true
    }
    filter { includeTestsMatching("*PerfBenchmark*") }
    jvmArgs("--enable-preview", "--enable-native-access=ALL-UNNAMED")
}

// Non-gating audit of the sample XML generator against the real-world XSD corpus in
// src/test/resources/xsd/real-world (skipped when the corpus is absent). Each schema runs in its
// own worker JVM; results land in build/sample-xml-audit (results.json, summary.csv, samples).
//   ./gradlew sampleXmlAudit [-Dsample.audit.only=folder1,folder2] [-Dsample.audit.parallel=2]
tasks.register<Test>("sampleXmlAudit") {
    group = "verification"
    description = "Audit the sample XML generator against the real-world XSD corpus (writes build/sample-xml-audit)."
    useJUnitPlatform()
    maxHeapSize = "2G"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    testLogging {
        events("passed", "skipped", "failed")
        showStandardStreams = true
    }
    filter { includeTestsMatching("org.fxt.freexmltoolkit.service.sampleaudit.SampleXmlGeneratorRealWorldAuditTest") }
    systemProperty("sample.audit", "true")
    systemProperty("fxt.suppressErrorDialogs", "true")
    systemProperty("fxt.suppressExportDialogs", "true")
    systemProperty("fxt.telemetry.disabled", "true") // also set for all Test tasks in withType<Test>
    listOf(
        "sample.audit.only", "sample.audit.parallel", "sample.audit.workerHeap",
        "sample.audit.schemaTimeoutMinutes", "sample.audit.processTimeoutMinutes",
        "sample.audit.sampleTimeoutSeconds", "sample.audit.validationTimeoutSeconds", "sample.audit.maxRootsPerSchema",
        "sample.audit.seed"
    ).forEach { key -> System.getProperty(key)?.let { systemProperty(key, it) } }
    outputs.upToDateWhen { false }
    doFirst { systemProperty("sample.audit.classpath", classpath.asPath) }
}

// Dependency update report: only offer stable versions (no alpha/beta/RC/milestone), unless the
// dependency is already on a pre-release.
fun isNonStable(version: String): Boolean {
    val stableKeyword = listOf("RELEASE", "FINAL", "GA").any { version.uppercase().contains(it) }
    val stablePattern = "^[0-9,.v-]+(-r)?$".toRegex()
    return !stableKeyword && !stablePattern.matches(version)
}

tasks.named<com.github.benmanes.gradle.versions.updates.DependencyUpdatesTask>("dependencyUpdates") {
    rejectVersionIf {
        isNonStable(candidate.version) && !isNonStable(currentVersion)
    }
    gradleReleaseChannel = "current"
}

// JaCoCo Code Coverage Configuration
jacoco {
    toolVersion = "0.8.15"
}

tasks.jacocoTestReport {
    dependsOn(tasks.test)

    reports {
        xml.required.set(true)
        html.required.set(true)
        csv.required.set(false)
        html.outputLocation.set(layout.buildDirectory.dir("reports/jacoco/html"))
    }

    classDirectories.setFrom(
        files(tasks.compileJava.get().destinationDirectory).asFileTree.matching {
            exclude(
                "**/demo/**"
            )
        }
    )

    sourceDirectories.setFrom(files("src/main/java"))
}

tasks.test {
    finalizedBy(tasks.jacocoTestReport)
}

// Coverage over several test runs, e.g. the CI shards: every *.exec file below build/jacoco-shards/.
// Report in build/reports/jacoco/merged/ (XML) and build/reports/jacoco/merged-html/.
tasks.register<JacocoReport>("jacocoMergedReport") {
    group = "verification"
    description = "Coverage report over all *.exec files in build/jacoco-shards"
    dependsOn(tasks.classes)
    executionData(fileTree(layout.buildDirectory.dir("jacoco-shards")).include("**/*.exec"))
    classDirectories.setFrom(tasks.jacocoTestReport.get().classDirectories)
    sourceDirectories.setFrom(files("src/main/java"))
    reports {
        xml.required.set(true)
        xml.outputLocation.set(layout.buildDirectory.file("reports/jacoco/merged/jacoco.xml"))
        html.required.set(true)
        html.outputLocation.set(layout.buildDirectory.dir("reports/jacoco/merged-html"))
        csv.required.set(false)
    }
}

idea {
    module {
        isDownloadJavadoc = true
        isDownloadSources = true
    }
}

// Native packaging tasks using jpackage
val jpackageTask = tasks.register("jpackage") {
    group = "distribution"
    description = "Base task for creating native packages"
    dependsOn("jar")
}

// ----------------------------------------------------------------------
// macOS code signing and notarization
// ----------------------------------------------------------------------
// Signing is active on a macOS host when MACOS_SIGNING_IDENTITY is set to the
// "Name (TEAMID)" part of the Developer ID certificates; jpackage then signs the
// bundle (and the .pkg) itself. Notarization additionally needs an App Store Connect
// API key (APPLE_API_KEY_PATH / APPLE_API_KEY_ID / APPLE_API_ISSUER_ID). Without
// these variables the packages are built unsigned, exactly as before.
// See scripts/README.md.
val isMacHost = System.getProperty("os.name").lowercase().contains("mac")
val macSigningIdentity = System.getenv("MACOS_SIGNING_IDENTITY").orEmpty().trim()
val macSigningKeychain = System.getenv("MACOS_SIGNING_KEYCHAIN").orEmpty().trim()
val macSigningEnabled = isMacHost && macSigningIdentity.isNotEmpty()
val macNotarizationEnabled = macSigningEnabled && !System.getenv("APPLE_API_KEY_ID").isNullOrBlank()

interface InjectedExecOperations {
    @get:Inject
    val execOperations: ExecOperations
}

val scriptExec = objects.newInstance<InjectedExecOperations>().execOperations

// Name of the task that notarizes the macOS artifact of the given package type
fun macNotarizeTaskName(packageType: String, arch: String): String {
    val typeName = when (packageType) {
        "app-image" -> "AppImage"
        else -> packageType.replaceFirstChar { it.uppercaseChar() }
    }
    return "notarizeMacOS$typeName${if (arch == "x64") "X64" else "Arm64"}"
}

/**
 * Adds the exact modification time (UTC) of every entry to a ZIP that holds only the DOS time.
 *
 * A ZIP's DOS time is a local time without a zone: the build writes it in the runner's zone, and unzip, 7-Zip,
 * tar.exe and Explorer read it back in the user's zone, so outside UTC every JAR came out hours away from the
 * time the startup cache was trained with (`AOT_JAR_MTIME_MS`) and the first start of a portable ZIP ran
 * without the cache (telemetry: Windows/Linux portable `aot_cache=off` at the first start). The extended
 * timestamp (0x5455, unzip/bsdtar/7-Zip) and the NTFS times (0x000a, Windows tools) are UTC. Entries are
 * copied raw: data and Unix modes stay as they are.
 */
fun addExactZipTimes(zip: File) {
    val tmp = File(zip.parentFile, zip.name + ".tmp")
    org.apache.commons.compress.archivers.zip.ZipFile.builder().setFile(zip).get().use { zf ->
        org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream(tmp).use { out ->
            for (entry in zf.entries.toList()) {
                val copy = org.apache.commons.compress.archivers.zip.ZipArchiveEntry(entry)
                // read back in the zone it was written in (this JVM): the exact instant
                val time = JavaUtilDate(entry.time)
                val ext = org.apache.commons.compress.archivers.zip.X5455_ExtendedTimestamp()
                ext.setModifyJavaTime(time)
                copy.addExtraField(ext)
                val ntfs = org.apache.commons.compress.archivers.zip.X000A_NTFS()
                ntfs.setModifyJavaTime(time)
                ntfs.setAccessJavaTime(time)
                ntfs.setCreateJavaTime(time)
                copy.addExtraField(ntfs)
                zf.getRawInputStream(entry).use { raw -> out.addRawArchiveEntry(copy, raw) }
            }
        }
    }
    if (!zip.delete() || !tmp.renameTo(zip)) {
        throw GradleException("Could not replace ${zip.name} with the copy holding exact times")
    }
}

// Helper function to create ZIP task for app-image
fun createZipTask(jpackageTaskName: String, platform: String, arch: String): String {
    val currentOs = when {
        System.getProperty("os.name").lowercase().contains("windows") -> "windows"
        System.getProperty("os.name").lowercase().contains("mac") -> "macos"
        else -> "linux"
    }
    
    val currentArch = when {
        System.getProperty("os.arch").contains("aarch64") || System.getProperty("os.arch").contains("arm") -> "arm64"
        else -> "x64"
    }
    
    val zipTaskName = "${jpackageTaskName}Zip"
    
    // Only create ZIP for host platform/architecture
    if (platform != currentOs || arch != currentArch) {
        tasks.register(zipTaskName) {
            group = "distribution"
            description = "Skip ZIP for $platform-$arch (can only create native packages on $currentOs-$currentArch)"
            doFirst {
                println("⚠️ Skipping $platform-$arch ZIP creation (cross-platform packaging not supported)")
                println("💡 Current platform: $currentOs-$currentArch")
            }
        }
        return zipTaskName
    }
    
    // macOS: archive with ditto instead of Gradle's Zip, which would replace symlinks by
    // copies and thereby break the code signature of FreeXmlToolkit.app.
    if (platform == "macos") {
        tasks.register<Exec>(zipTaskName) {
            group = "distribution"
            description = "Create ZIP archive for $platform-$arch app-image"
            dependsOn(jpackageTaskName)
            // The notarization ticket is stapled to the bundle, so it has to happen first
            if (macNotarizationEnabled) {
                dependsOn(macNotarizeTaskName("app-image", arch))
            }

            val sourceDir = file("build/dist/$platform-$arch-app-image")
            val zipFile = file("build/dist/FreeXmlToolkit-$platform-$arch-app-image-${project.version}.zip")

            doFirst {
                if (!sourceDir.exists()) {
                    throw GradleException("Source directory $sourceDir does not exist")
                }
                delete(zipFile)
                println("Creating ZIP: ${zipFile.name} from $sourceDir")
            }

            commandLine("ditto", "-c", "-k", "--sequesterRsrc", sourceDir.absolutePath, zipFile.absolutePath)

            doLast {
                println("ZIP created successfully: ${zipFile.absolutePath} (${zipFile.length()} bytes)")
                // Clean up the directory after successful zipping
                delete(sourceDir)
            }
        }
        return zipTaskName
    }

    tasks.register<Zip>(zipTaskName) {
        group = "distribution"
        description = "Create ZIP archive for $platform-$arch app-image"
        dependsOn(jpackageTaskName)

        val sourceDir = "build/dist/$platform-$arch-app-image"
        val zipFileName = "FreeXmlToolkit-$platform-$arch-app-image-${project.version}.zip"

        from(sourceDir) {
            // Gradle 9 archives normalize file permissions to 644 (reproducible builds), which
            // drops the executable bit of the launcher and the JDK helpers on Linux/Unix.
            filesMatching(listOf("*/bin/*", "*/lib/runtime/lib/jspawnhelper", "*/lib/runtime/lib/jexec")) {
                permissions { unix("rwxr-xr-x") }
            }
        }

        archiveFileName.set(zipFileName)
        destinationDirectory.set(file("build/dist"))

        // Preserve file timestamps (build time) in ZIP archive
        isPreserveFileTimestamps = true

        doFirst {
            if (!file(sourceDir).exists()) {
                throw GradleException("Source directory $sourceDir does not exist")
            }
            println("Creating ZIP: $zipFileName from $sourceDir")
            println("Including updater script for $platform")
        }

        doLast {
            val zipFile = archiveFile.get().asFile
            if (zipFile.exists()) {
                addExactZipTimes(zipFile)
                println("ZIP created successfully: ${zipFile.absolutePath} (${zipFile.length()} bytes)")
                // Clean up the directory after successful zipping
                delete(sourceDir)
            } else {
                throw GradleException("ZIP creation failed for $zipFileName")
            }
        }
    }
    
    return zipTaskName
}

// ----------------------------------------------------------------------
// Startup cache: JDK 25 AOT cache (JEP 483/514/515), see app/AotTraining and app/AotCacheStamps
// ----------------------------------------------------------------------
// Every package task trains the cache on an app image of its own build: the image is started once with
// -XX:AOTCacheOutput and plays a first session (AotTraining), the JVM writes fxt.aot at its exit, and the
// package gets the file next to its main JAR plus -XX:AOTCache=$APPDIR/fxt.aot (window after 1.7 s
// instead of 3.6 s on Linux). The JVM uses the cache only with the same module options and with every
// class-path JAR at the size and modification time of the training; jpackage gives copied files the
// current time, so the training sets all JARs to AOT_JAR_MTIME_MS and the installations set them back
// (app image here, fxt-cli warm-up in the MSI, postinst / %post in deb / rpm, the updater, else the app).
// A failed training never fails the build: the package is then built without the cache.
// -PaotCache=false skips the training (quick local packaging).

/** Time of every class-path JAR during the training: 2000-01-01T00:00:00Z (= AotCacheStamps.JAR_TIME). */
val AOT_JAR_MTIME_MS = 946_684_800_000L

/** Whether the package tasks train the startup cache (-PaotCache=false turns it off). */
val aotCacheEnabled = (findProperty("aotCache")?.toString() ?: "true").toBoolean()

/**
 * The GUI launcher's JVM options, shared by the packages and the training image: the cache is only used
 * with the module options (--enable-preview, --add-exports, --enable-native-access) it was trained with.
 */
val guiJavaOptions = listOf(
    "--enable-preview",
    "--enable-native-access=ALL-UNNAMED,javafx.graphics,javafx.web",
    "--add-exports=javafx.graphics/com.sun.prism=ALL-UNNAMED",
    "--add-exports=javafx.graphics/com.sun.glass.ui=ALL-UNNAMED",
    "-Xms512m",
    "-XX:MaxRAMPercentage=50",
    // 8- instead of 12-byte object headers (JEP 519): about 10 % less live heap with large XML/XSD
    // models, start time unchanged. The startup cache must be trained with it (else "Unable to map shared
    // spaces"), which it is, being one of these options.
    "-XX:+UseCompactObjectHeaders",
    // From 32 GB of heap the JVM drops compressed oops, and with them the startup cache: the automatic
    // heap (50 % of the RAM) stays below on machines with 64 GB and more. A heap set in Settings > Memory wins.
    "-XX:+UseCompressedOops",
    "-XX:ErgoHeapSizeLimit=31g",
    "-XX:+UseG1GC",
    "-XX:+UseStringDeduplication",
    // After five minutes without a collection G1 runs a concurrent one and returns the unused heap to the system:
    // an idle window does not keep the memory of documents closed long ago.
    "-XX:G1PeriodicGCInterval=300000",
    "-Dprism.forceGPU=false",
    "-Djava.library.path=\$ROOTDIR/runtime/bin",
    // a startup cache that does not fit (other JAR times) is skipped without a message on stdout
    "-Xlog:aot*=off"
)

/** The image the Java launcher shows at once, before a single JAR is opened (release/splash.png, copied to $APPDIR). */
val NATIVE_SPLASH_FILE = "splash.png"

/**
 * guiJavaOptions plus the native splash on Windows and Linux: on a machine whose virus scanner checks the
 * 230 JARs at every start nothing was visible for up to 20 s (issue #68). macOS gets none: AppKit's splash
 * window competes with Glass for the main thread there.
 */
fun guiJavaOptionsFor(platform: String): List<String> =
    if (platform == "macos") guiJavaOptions else guiJavaOptions + "-splash:\$APPDIR/$NATIVE_SPLASH_FILE"

/** The launcher, the folder with the main JAR and the runtime's java of a jpackage app image. */
data class AppImageLayout(val launcher: File, val appDir: File, val java: File, val rootDir: File)

fun appImageLayout(image: File, platform: String): AppImageLayout = when (platform) {
    "windows" -> AppImageLayout(File(image, "FreeXmlToolkit.exe"), File(image, "app"),
        File(image, "runtime/bin/java.exe"), image)
    "macos" -> AppImageLayout(File(image, "Contents/MacOS/FreeXmlToolkit"), File(image, "Contents/app"),
        File(image, "Contents/runtime/Contents/Home/bin/java"), File(image, "Contents"))
    else -> AppImageLayout(File(image, "bin/FreeXmlToolkit"), File(image, "lib/app"),
        File(image, "lib/runtime/bin/java"), image)
}

/**
 * Deletes a folder like File.deleteRecursively, also its read-only files: on Windows jpackage makes the
 * launcher .exe read-only, which File.delete cannot remove there (a leftover image made the next
 * training's jpackage fail with "already exists", and the package went without the cache).
 *
 * @return whether the folder is gone
 */
fun deleteTree(dir: File): Boolean {
    dir.walkBottomUp().forEach { file ->
        if (!file.delete()) {
            file.setWritable(true)
            file.delete()
        }
    }
    return !dir.exists()
}

/** Sets the class-path JARs of an app folder (its JARs and those in lib) to AOT_JAR_MTIME_MS. */
fun stampAotJars(appDir: File): Int {
    val jars = listOf(appDir, File(appDir, "lib"))
        .flatMap { dir -> dir.listFiles { f -> f.isFile && f.name.endsWith(".jar") }?.toList() ?: emptyList() }
    jars.forEach { jar ->
        if (!jar.setLastModified(AOT_JAR_MTIME_MS)) {
            throw GradleException("Cannot set the modification time of $jar")
        }
    }
    return jars.size
}

/**
 * Trains the startup cache on the app image {@code image} (built with guiJavaOptions, without
 * -XX:AOTCache: the JVM refuses AOTCache together with AOTCacheOutput) and checks that a JVM with the
 * launcher's options accepts it.
 *
 * @return the cache inside the image, or null when no usable cache came out (reason printed)
 */
fun trainAotCache(image: File, platform: String, workDir: File): File? {
    val layout = appImageLayout(image, platform)
    if (!layout.launcher.isFile) {
        println("⚠️ Startup cache: no launcher at ${layout.launcher}")
        return null
    }
    val cache = File(layout.appDir, "fxt.aot")
    cache.delete()
    File(layout.appDir, "fxt.aot.config").delete()
    println("🧩 Startup cache: ${stampAotJars(layout.appDir)} JARs set to the training time")
    val home = File(workDir, "home").apply { deleteTree(this); mkdirs() }
    val toolOptions = listOf("-XX:AOTCacheOutput=${cache.absolutePath}", "-Dfxt.aot.training=true",
        "-Duser.home=${home.absolutePath}")
    if (toolOptions.any { it.contains(' ') }) {
        println("⚠️ Startup cache: the build path contains a space (JAVA_TOOL_OPTIONS cannot carry it), no training")
        return null
    }
    val command = mutableListOf<String>()
    if (platform == "linux" && System.getenv("DISPLAY").isNullOrEmpty()) {
        if (!File("/usr/bin/xvfb-run").exists()) {
            println("⚠️ Startup cache: no display and no xvfb-run, no training (apt-get install xvfb)")
            return null
        }
        command += listOf("/usr/bin/xvfb-run", "-a", "-s", "-screen 0 1600x1000x24")
    }
    command += layout.launcher.absolutePath
    val log = File(workDir, "training.log")
    println("🧩 Startup cache: training run (${command.joinToString(" ")}), log $log")
    val started = System.nanoTime()
    val process = ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log)
        .apply { environment()["JAVA_TOOL_OPTIONS"] = toolOptions.joinToString(" ") }
        .start()
    if (!process.waitFor(300, TimeUnit.SECONDS)) {
        process.descendants().forEach { it.destroyForcibly() }
        process.destroyForcibly()
        println("⚠️ Startup cache: the training run did not end within 300 s")
        return null
    }
    File(layout.appDir, "fxt.aot.config").delete()
    val seconds = (System.nanoTime() - started) / 1_000_000_000
    if (!cache.isFile || cache.length() == 0L) {
        println("⚠️ Startup cache: the training run (exit ${process.exitValue()}, $seconds s) wrote no cache; " +
            "end of its log:\n" + log.readLines().takeLast(30).joinToString("\n"))
        return null
    }
    if (!validateAotCache(layout, cache, File(workDir, "check.log"))) {
        cache.delete()
        return null
    }
    println("✅ Startup cache: ${cache.length() / (1024 * 1024)} MB trained in $seconds s")
    return cache
}

/**
 * Starts the image's java with the launcher's options and class path (from its .cfg) and
 * -XX:AOTMode=on, which fails when the cache cannot be used.
 */
fun validateAotCache(layout: AppImageLayout, cache: File, log: File): Boolean {
    val cfg = File(layout.appDir, "FreeXmlToolkit.cfg")
    if (!cfg.isFile || !layout.java.isFile) {
        println("⚠️ Startup cache: cannot check it (no $cfg or ${layout.java})")
        return false
    }
    fun expand(value: String) = value.replace("\$APPDIR", layout.appDir.absolutePath)
        .replace("\$ROOTDIR", layout.rootDir.absolutePath)
        .replace("\$BINDIR", layout.launcher.parentFile.absolutePath)
    val lines = cfg.readLines()
    // the splash is a launcher option that does not touch the cache: no window for the check
    val options = lines.filter { it.startsWith("java-options=") }.map { expand(it.removePrefix("java-options=")) }
        .filterNot { it.startsWith("-splash:") }
        .filterNot { it.startsWith("-Xlog:aot") }
    val classpath = lines.filter { it.startsWith("app.classpath=") }
        .map { expand(it.removePrefix("app.classpath=")) }
        .joinToString(File.pathSeparator)
    val command = listOf(layout.java.absolutePath) + options +
        listOf("-XX:AOTCache=${cache.absolutePath}", "-XX:AOTMode=on", "-cp", classpath, "-version")
    val process = ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log).start()
    val ok = process.waitFor(120, TimeUnit.SECONDS) && process.exitValue() == 0
    if (!ok) {
        println("⚠️ Startup cache: a JVM with the launcher's options does not accept it:\n" + log.readText())
    }
    return ok
}

/**
 * The line deb's postinst and rpm's %post run: the installed JARs get the training time back. The
 * folder is jpackage's default for the package name (/opt/freexmltoolkit; the deb postinst gets no
 * APPLICATION_DIRECTORY substitution).
 */
val AOT_STAMP_SHELL_LINE = "find \"/opt/freexmltoolkit/lib/app\" -name '*.jar' -exec touch -c -d @" +
    (AOT_JAR_MTIME_MS / 1000) + " {} + 2>/dev/null || true"

/** jpackage's deb postinst with the JAR time line in its {@code configure} branch. */
fun withAotStampPostinst(template: String): String {
    val anchor = "DESKTOP_COMMANDS_INSTALL\n"
    val configure = template.indexOf("configure)")
    val at = template.indexOf(anchor, configure)
    if (configure < 0 || at < 0) {
        throw GradleException("jpackage's template.postinst has no configure branch with DESKTOP_COMMANDS_INSTALL")
    }
    val end = at + anchor.length
    return template.substring(0, end) + "        " + AOT_STAMP_SHELL_LINE + "\n" + template.substring(end)
}

/** jpackage's rpm spec with the JAR time line at the end of its {@code %post} section. */
fun withAotStampSpec(template: String): String {
    val lines = template.lines().toMutableList()
    val post = lines.indexOf("%post")
    val anchor = (post + 1 until lines.size).firstOrNull { lines[it] == "LAUNCHER_AS_SERVICE_COMMANDS_INSTALL" }
    if (post < 0 || anchor == null || (post + 1..anchor).any { lines[it].startsWith("%") }) {
        throw GradleException("jpackage's template.spec has no %post section ending in LAUNCHER_AS_SERVICE_COMMANDS_INSTALL")
    }
    lines.add(anchor + 1, AOT_STAMP_SHELL_LINE)
    return lines.joinToString("\n")
}

/**
 * Resources for the Linux packages: release/linux plus jpackage's own postinst and rpm spec (read
 * from the toolchain JDK) with the JAR time line.
 */
fun prepareLinuxPackageResources(javaHome: String, projectDir: File, outDir: File): File {
    outDir.deleteRecursively()
    outDir.mkdirs()
    File(projectDir, "release/linux").copyRecursively(outDir, overwrite = true)
    val resources = "/modules/jdk.jpackage/jdk/jpackage/internal/resources/"
    val (postinst, spec) = try {
        FileSystems.newFileSystem(URI.create("jrt:/"), mapOf("java.home" to javaHome)).use { jrt ->
            NioFiles.readString(jrt.getPath(resources + "template.postinst")) to
                NioFiles.readString(jrt.getPath(resources + "template.spec"))
        }
    } catch (e: Exception) {
        throw GradleException("Cannot read jpackage's Linux templates from $javaHome: ${e.message}", e)
    }
    File(outDir, "postinst").writeText(withAotStampPostinst(postinst))
    File(outDir, "freexmltoolkit.spec").writeText(withAotStampSpec(spec))
    return outDir
}

/**
 * Builds an app image from {@code inputDir} with the launcher's options (no installer, no signing),
 * trains the startup cache on it and puts {@code fxt.aot} into {@code inputDir}, so the package built
 * next has it next to its main JAR. Never throws: without a cache the package is built as before.
 *
 * @return whether {@code inputDir/fxt.aot} is ready
 */
fun buildAotCache(jpackageCmd: String, platform: String, arch: String, packageType: String,
                  inputDir: File, runtimeDir: File, workDir: File, version: String): Boolean {
    try {
        if (!deleteTree(workDir)) {
            println("⚠️ Startup cache: cannot delete $workDir (a file in use?), no training")
            return false
        }
        workDir.mkdirs()
        val dest = File(workDir, "image")
        val args = listOf("--type", "app-image", "--input", inputDir.absolutePath, "--dest", dest.absolutePath,
            "--name", "FreeXmlToolkit", "--main-jar", "FreeXmlToolkit.jar",
            "--main-class", "org.fxt.freexmltoolkit.FxtLauncher", "--app-version", version,
            "--runtime-image", runtimeDir.absolutePath) + guiJavaOptionsFor(platform).flatMap { listOf("--java-options", it) }
        val argsFile = File(workDir, "jpackage-args.txt").apply { writeText(args.joinToString("\n")) }
        val jpackageLog = File(workDir, "jpackage.log")
        println("🧩 Startup cache: training image for $platform-$arch $packageType in $dest")
        val jpackage = ProcessBuilder(jpackageCmd, "@${argsFile.absolutePath}").redirectErrorStream(true)
            .redirectOutput(jpackageLog).start()
        if (!jpackage.waitFor(600, TimeUnit.SECONDS) || jpackage.exitValue() != 0) {
            jpackage.destroyForcibly()
            println("⚠️ Startup cache: jpackage could not build the training image:\n" + jpackageLog.readText())
            return false
        }
        val image = File(dest, if (platform == "macos") "FreeXmlToolkit.app" else "FreeXmlToolkit")
        val cache = trainAotCache(image, platform, workDir) ?: return false
        cache.copyTo(File(inputDir, "fxt.aot"), overwrite = true)
        deleteTree(dest) // a few hundred MB; the logs stay in workDir
        return true
    } catch (e: Exception) {
        println("⚠️ Startup cache: training failed, building without it: $e")
        return false
    }
}

// Helper function to create platform-specific jpackage tasks
/**
 * Resources for the Windows installers (EXE, MSI): jpackage's WiX UI shows WixUIBannerBmp on top of
 * its dialogs and WixUIDialogBmp behind the welcome and finish pages. Both must be BMP files and are
 * set as WixVariables inside the product element of main.wxs in --resource-dir (overrides.wxi is
 * included directly under <Wix>, where WiX allows no WixVariable). The PNGs in release/ stay the
 * source: they are converted to 24-bit BMPs here, and jpackage's own main.wxs (read from the
 * toolchain JDK, so everything else stays as jpackage ships it) gets the two variables added.
 *
 * @return the resource folder for --resource-dir
 */
fun prepareWindowsInstallerResources(javaHome: String, projectDir: File, outDir: File): File {
    outDir.mkdirs()
    fun toBmp(png: String, bmp: String): File {
        val source = javax.imageio.ImageIO.read(File(projectDir, png))
            ?: throw GradleException("Cannot read $png for the Windows installer")
        val rgb = BufferedImage(source.width, source.height, BufferedImage.TYPE_INT_RGB)
        val g = rgb.createGraphics()
        g.color = AwtColor.WHITE
        g.fillRect(0, 0, source.width, source.height)
        g.drawImage(source, 0, 0, null)
        g.dispose()
        val target = File(outDir, bmp)
        if (!javax.imageio.ImageIO.write(rgb, "bmp", target)) {
            throw GradleException("No BMP writer for the Windows installer images")
        }
        return target
    }
    val banner = toBmp("release/win-banner.png", "banner.bmp")
    val dialog = toBmp("release/win-dialog.png", "dialog.bmp")

    val resources = "/modules/jdk.jpackage/jdk/jpackage/internal/resources/"
    val original = try {
        FileSystems.newFileSystem(URI.create("jrt:/"), mapOf("java.home" to javaHome)).use { jrt ->
            val path = jrt.getPath(resources + "main.wxs")
            if (NioFiles.exists(path)) NioFiles.readString(path) else null
        }
    } catch (e: Exception) {
        throw GradleException("Cannot read jpackage's resources from $javaHome: ${e.message}", e)
    }
    if (original == null) {
        throw GradleException(
            "jpackage's main.wxs was not found in $javaHome (jdk.jpackage). It exists in Windows JDKs only; " +
                "the installer images are added to it, so the Windows installers must be built with a Windows JDK.")
    }
    // an overrides.wxi from an earlier build carried the variables in the wrong place
    File(outDir, "overrides.wxi").delete()
    File(outDir, "overrides.original.wxi").delete()
    // kept next to the result, to see what jpackage ships when something goes wrong
    File(outDir, "main.original.wxs").writeText(original)

    File(outDir, "main.wxs").writeText(withWarmUpAction(withInstallerImages(original,
        listOf("WixUIBannerBmp" to banner.absolutePath, "WixUIDialogBmp" to dialog.absolutePath))))
    return outDir
}

/**
 * jpackage's main.wxs with WixVariables added to its product element ({@code Product} in WiX 3
 * sources, which jpackage converts for WiX 4+, or {@code Package}), before its {@code UIRef}.
 * Parsed as XML, not searched as text; the preprocessor instructions stay as they are.
 */
fun parseMainWxs(mainWxs: String): org.w3c.dom.Document {
    val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance()
    factory.isNamespaceAware = true
    factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    return try {
        factory.newDocumentBuilder().parse(org.xml.sax.InputSource(StringReader(mainWxs)))
    } catch (e: Exception) {
        throw GradleException("jpackage's main.wxs is not well-formed XML: ${e.message}", e)
    }
}

/** The product element of a parsed main.wxs: {@code Product} (WiX 3) or {@code Package} (WiX 4+). */
fun productOf(document: org.w3c.dom.Document): org.w3c.dom.Element {
    val children = document.documentElement.childNodes
    return (0 until children.length).map { children.item(it) }
        .filterIsInstance<org.w3c.dom.Element>()
        .firstOrNull { it.localName == "Product" || it.localName == "Package" }
        ?: throw GradleException("jpackage's main.wxs has no Product/Package element under <Wix>")
}

fun serializeMainWxs(document: org.w3c.dom.Document): String {
    val transformer = javax.xml.transform.TransformerFactory.newInstance().newTransformer()
    transformer.setOutputProperty(javax.xml.transform.OutputKeys.ENCODING, "utf-8")
    val out = StringWriter()
    transformer.transform(javax.xml.transform.dom.DOMSource(document), javax.xml.transform.stream.StreamResult(out))
    return out.toString()
}

fun withInstallerImages(mainWxs: String, variables: List<Pair<String, String>>): String {
    val document = parseMainWxs(mainWxs)
    val product = productOf(document)
    val elements = product.childNodes
    val uiRef = (0 until elements.length).map { elements.item(it) }
        .firstOrNull { it is org.w3c.dom.Element && it.localName == "UIRef" }
    val qualified = { local: String -> if (product.prefix != null) "${product.prefix}:$local" else local }
    fun insert(node: org.w3c.dom.Node) {
        if (uiRef != null) product.insertBefore(node, uiRef) else product.appendChild(node)
    }
    insert(document.createComment(
        " FreeXmlToolkit: installer images (build.gradle.kts, prepareWindowsInstallerResources) "))
    for ((id, value) in variables) {
        val variable = document.createElementNS(product.namespaceURI, qualified("WixVariable"))
        variable.setAttribute("Id", id)
        variable.setAttribute("Value", value)
        insert(variable)
    }
    return serializeMainWxs(document)
}

/**
 * jpackage's main.wxs with a last installation step that runs {@code fxt-cli warm-up} on the
 * installation folder: it opens every installed file once, so that a virus scanner checks the files
 * during the installation and not at the first start (13 s and more on Windows just to open the
 * JARs, telemetry phase_cp_open_ms). A deferred action without impersonation (per-machine: runs as
 * LocalSystem in session 0, so the console launcher shows no window), before InstallFinalize, on
 * install and upgrade but not on removal; its exit code is ignored, so it can never fail an
 * installation. {@code [INSTALLDIR]} ends with a backslash, which would escape the closing quote:
 * hence {@code [INSTALLDIR].}.
 */
fun withWarmUpAction(mainWxs: String): String {
    val document = parseMainWxs(mainWxs)
    val product = productOf(document)
    val ns = product.namespaceURI
    val qualified = { local: String -> if (product.prefix != null) "${product.prefix}:$local" else local }
    product.appendChild(document.createComment(
        " FreeXmlToolkit: open every installed file once (build.gradle.kts, withWarmUpAction) "))
    val action = document.createElementNS(ns, qualified("CustomAction"))
    action.setAttribute("Id", "FxtWarmUp")
    action.setAttribute("Directory", "INSTALLDIR")
    action.setAttribute("ExeCommand", "\"[INSTALLDIR]fxt-cli.exe\" warm-up \"[INSTALLDIR].\" --timeout 120")
    action.setAttribute("Execute", "deferred")
    action.setAttribute("Impersonate", "no")
    action.setAttribute("Return", "ignore")
    product.appendChild(action)
    val sequences = product.getElementsByTagNameNS(ns, "InstallExecuteSequence")
    val sequence = if (sequences.length > 0) sequences.item(0) as org.w3c.dom.Element
        else document.createElementNS(ns, qualified("InstallExecuteSequence")).also { product.appendChild(it) }
    val custom = document.createElementNS(ns, qualified("Custom"))
    custom.setAttribute("Action", "FxtWarmUp")
    custom.setAttribute("Before", "InstallFinalize")
    custom.appendChild(document.createTextNode("NOT REMOVE~=\"ALL\""))
    sequence.appendChild(custom)
    return serializeMainWxs(document)
}

tasks.register("checkInstallerOverrides") {
    group = "verification"
    description = "Checks withInstallerImages and withWarmUpAction on the forms jpackage's main.wxs can take, and the " +
        "startup cache lines for the Linux packages (no Windows JDK needed)"
    doLast {
        val v3 = "http://schemas.microsoft.com/wix/2006/wi"
        val v4 = "http://wixtoolset.org/schemas/v4/wxs"
        val images = listOf("WixUIBannerBmp" to "C:\\b.bmp", "WixUIDialogBmp" to "C:\\d.bmp")
        val forms = listOf(
            v3 to """<?xml version="1.0" encoding="utf-8"?><Wix xmlns="$v3"><?define JpProductLanguage=1033 ?>""" +
                """<?include $(var.JpConfigDir)/overrides.wxi ?><Product Id="x"><Media Id="1"/><UIRef Id="JpUI"/>""" +
                """<InstallExecuteSequence/></Product></Wix>""",
            v4 to """<Wix xmlns="$v4"><Package Name="x"><Media Id="1"/></Package></Wix>""",
            v3 to """<w:Wix xmlns:w="$v3"><w:Product Id="x"/></w:Wix>""")
        for ((ns, main) in forms) {
            val result = withInstallerImages(main, images)
            println(result)
            val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
                .newDocumentBuilder().parse(org.xml.sax.InputSource(StringReader(result)))
            val found = doc.getElementsByTagNameNS(ns, "WixVariable")
            if (found.length != 2) {
                throw GradleException("expected 2 WixVariables in the WiX namespace, got ${found.length}:\n$result")
            }
            val parent = found.item(0).parentNode.localName
            if (parent != "Product" && parent != "Package") {
                throw GradleException("WixVariable under <$parent>, not the product:\n$result")
            }
            if (main.contains("UIRef") && result.indexOf("WixUIDialogBmp") > result.indexOf("<UIRef")) {
                throw GradleException("WixVariables not before UIRef:\n$result")
            }
            if (main.contains("include") && !result.contains("<?include \$(var.JpConfigDir)/overrides.wxi ?>")) {
                throw GradleException("preprocessor instructions were lost:\n$result")
            }
        }
        println("withInstallerImages: OK")
        for ((ns, main) in forms) {
            val result = withWarmUpAction(withInstallerImages(main, images))
            println(result)
            val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
                .newDocumentBuilder().parse(org.xml.sax.InputSource(StringReader(result)))
            val actions = doc.getElementsByTagNameNS(ns, "CustomAction")
            val action = (0 until actions.length).map { actions.item(it) as org.w3c.dom.Element }
                .singleOrNull { it.getAttribute("Id") == "FxtWarmUp" }
                ?: throw GradleException("no FxtWarmUp CustomAction:\n$result")
            if (action.parentNode.localName != "Product" && action.parentNode.localName != "Package") {
                throw GradleException("FxtWarmUp not under the product:\n$result")
            }
            if (action.getAttribute("ExeCommand") != "\"[INSTALLDIR]fxt-cli.exe\" warm-up \"[INSTALLDIR].\" --timeout 120"
                || action.getAttribute("Return") != "ignore" || action.getAttribute("Execute") != "deferred") {
                throw GradleException("FxtWarmUp has the wrong attributes:\n$result")
            }
            val sequences = doc.getElementsByTagNameNS(ns, "InstallExecuteSequence")
            if (sequences.length != 1) {
                throw GradleException("expected one InstallExecuteSequence, got ${sequences.length}:\n$result")
            }
            val customs = (sequences.item(0) as org.w3c.dom.Element).getElementsByTagNameNS(ns, "Custom")
            val custom = (0 until customs.length).map { customs.item(it) as org.w3c.dom.Element }
                .singleOrNull { it.getAttribute("Action") == "FxtWarmUp" }
                ?: throw GradleException("FxtWarmUp is not scheduled:\n$result")
            if (custom.getAttribute("Before") != "InstallFinalize" || custom.textContent != "NOT REMOVE~=\"ALL\"") {
                throw GradleException("FxtWarmUp is scheduled wrongly:\n$result")
            }
        }
        println("withWarmUpAction: OK")

        val postinst = withAotStampPostinst("#!/bin/sh\ncase \"\$1\" in\n    configure)\nDESKTOP_COMMANDS_INSTALL\n" +
            "LAUNCHER_AS_SERVICE_COMMANDS_INSTALL\n    ;;\nesac\nexit 0\n")
        if (!postinst.contains("DESKTOP_COMMANDS_INSTALL\n        $AOT_STAMP_SHELL_LINE\nLAUNCHER_AS_SERVICE")) {
            throw GradleException("withAotStampPostinst put the line elsewhere:\n$postinst")
        }
        val spec = withAotStampSpec("%build\n%install\ncp -r x y\n%post\npackage_type=rpm\nDESKTOP_COMMANDS_INSTALL\n" +
            "LAUNCHER_AS_SERVICE_COMMANDS_INSTALL\n\n%pre\npackage_type=rpm\n")
        if (!spec.contains("%post\npackage_type=rpm\nDESKTOP_COMMANDS_INSTALL\nLAUNCHER_AS_SERVICE_COMMANDS_INSTALL\n" +
                AOT_STAMP_SHELL_LINE + "\n\n%pre")) {
            throw GradleException("withAotStampSpec put the line elsewhere:\n$spec")
        }
        println("withAotStampPostinst / withAotStampSpec: OK")
    }
}

tasks.register("prepareWindowsInstallerResources") {
    group = "distribution"
    description = "Converts the Windows installer images to BMP and writes main.wxs (needs a Windows JDK)"
    doLast {
        val javaHome = javaToolchains.launcherFor {
            languageVersion = java.toolchain.languageVersion
            vendor = java.toolchain.vendor
        }.get().metadata.installationPath.asFile.absolutePath
        val dir = prepareWindowsInstallerResources(javaHome, project.projectDir,
            project.layout.buildDirectory.dir("jpackage-resources/windows").get().asFile)
        println("Windows installer resources in $dir")
    }
}

fun createJPackageTask(taskName: String, platform: String, arch: String, packageType: String) {
    val currentOs = when {
        System.getProperty("os.name").lowercase().contains("windows") -> "windows"
        System.getProperty("os.name").lowercase().contains("mac") -> "macos"
        else -> "linux"
    }
    
    val currentArch = when {
        System.getProperty("os.arch").contains("aarch64") || System.getProperty("os.arch").contains("arm") -> "arm64"
        else -> "x64"
    }
    
    // Only create packages for host platform/architecture
    if (platform != currentOs || arch != currentArch) {
        tasks.register(taskName) {
            group = "distribution"
            description = "Skip $platform-$arch $packageType (can only create native packages on $currentOs-$currentArch)"
            doFirst {
                println("⚠️ Skipping $platform-$arch $packageType creation (cross-platform packaging not supported)")
                println("💡 Current platform: $currentOs-$currentArch")
            }
        }
        return
    }
    
    val platformName = when(platform) {
        "macos" -> "MacOS"
        "windows" -> "Windows" 
        "linux" -> "Linux"
        else -> platform.replaceFirstChar { it.uppercaseChar() }
    }
    val archName = when(arch) {
        "x64" -> "X64"
        "arm64" -> "Arm64"
        "aarch64" -> "Arm64"
        else -> arch.replaceFirstChar { it.uppercaseChar() }
    }
    val runtimeTaskName = "create${platformName}Runtime${archName}"
    
    tasks.register(taskName, Exec::class) {
        group = "distribution"
        description = "Create $packageType package for $platform-$arch with custom runtime"
        dependsOn("jar", runtimeTaskName)

        // Windows packages also need the Rust update helper
        if (platform == "windows") {
            dependsOn("buildWindowsUpdateHelper")
        }

        doFirst {
            val outputDir = project.layout.buildDirectory.dir("dist/$platform-$arch-$packageType").get().asFile
            delete(outputDir)
            mkdir(outputDir)
        }
        
        // Resolve jpackage from Gradle toolchain JDK (ensures same JDK as compilation)
        // Falls back to JAVA_HOME / java.home only if toolchain resolution fails
        val toolchainJavaHome = try {
            val launcher = javaToolchains.launcherFor {
                languageVersion = java.toolchain.languageVersion
                vendor = java.toolchain.vendor
            }.get()
            launcher.metadata.installationPath.asFile.absolutePath
        } catch (e: Exception) {
            System.getenv("JAVA_HOME") ?: System.getProperty("java.home")
        }

        val jpackageCmd = if (System.getProperty("os.name").lowercase().contains("windows"))
            "$toolchainJavaHome/bin/jpackage.exe" else "$toolchainJavaHome/bin/jpackage"
        
        // Determine app name based on package type and platform
        val appName = when {
            packageType == "app-image" -> "FreeXmlToolkit"
            platform == "linux" -> "freexmltoolkit"
            else -> "FreeXmlToolkit"
        }
        
        // Arguments file will be created in doFirst block
        val iconPath = when (platform) {
            "windows" -> "release/logo.ico"
            "macos" -> "release/logo.icns"
            else -> "src/main/resources/img/logo.png"  // Linux requires PNG format
        }
        
        // Build platform-specific arguments
        val platformArgs = when {
            platform == "windows" && packageType == "app-image" -> ""
            platform == "windows" && packageType != "app-image" -> """
--icon """ + project.projectDir.resolve("release/logo.ico") + """
--win-dir-chooser
--win-menu
--win-shortcut
--about-url
https://www.freexmltoolkit.org
--win-upgrade-uuid
$WINDOWS_UPGRADE_UUID
--resource-dir
""" + project.layout.buildDirectory.dir("jpackage-resources/windows").get().asFile
            // The bundle identifier is set for the app-image too: MacAssociationStrategy
            // addresses the app by it, and it is part of the code signature.
            // Info.plist from release/macos (document types claiming public.xml / public.json, see the file)
            platform == "macos" -> """
--mac-package-identifier
org.fxt.freexmltoolkit
--mac-package-name
FreeXmlToolkit
--resource-dir
""" + project.layout.buildDirectory.dir("jpackage-resources/macos").get().asFile + if (macSigningEnabled) """
--mac-sign
--mac-signing-key-user-name
"$macSigningIdentity"
--mac-entitlements
""" + project.projectDir.resolve("release/macos/entitlements.plist") +
                    (if (macSigningKeychain.isNotEmpty()) "\n--mac-signing-keychain\n$macSigningKeychain" else "")
            else ""
            platform == "linux" && packageType != "app-image" -> """
--icon """ + project.projectDir.resolve("src/main/resources/img/logo.png") + """
--linux-package-name
freexmltoolkit
--linux-app-category
Development
--linux-deb-maintainer
office@freexmltoolkit.org
--about-url
https://www.freexmltoolkit.org
--linux-shortcut
--resource-dir
""" + project.layout.buildDirectory.dir("jpackage-resources/linux").get().asFile
            else -> ""
        }
        
        // Copy all runtime dependencies to libs directory and create argument file
        doFirst {
            if (platform == "windows" && packageType != "app-image") {
                prepareWindowsInstallerResources(toolchainJavaHome, project.projectDir,
                    project.layout.buildDirectory.dir("jpackage-resources/windows").get().asFile)
            }
            if (platform == "linux" && packageType != "app-image") {
                // postinst / %post give the installed JARs the startup cache's training time back
                prepareLinuxPackageResources(toolchainJavaHome, project.projectDir,
                    project.layout.buildDirectory.dir("jpackage-resources/linux").get().asFile)
            }
            if (platform == "macos") {
                val macResources = project.layout.buildDirectory.dir("jpackage-resources/macos").get().asFile
                macResources.mkdirs()
                project.projectDir.resolve("release/macos/Info.plist")
                    .copyTo(macResources.resolve("Info.plist"), overwrite = true)
            }
            // a fresh folder: JARs of earlier dependency versions stayed behind and jpackage put every JAR
            // in it on the class path (302 instead of 230 files to open at each start)
            project.delete("build/libs/lib")
            copy {
                from(configurations.runtimeClasspath.get())
                into("build/libs/lib")
            }
            // splash.png plus its HiDPI variants (splash@150pct.png, splash@2x.png …), found by the launcher
            project.delete(fileTree("build/libs") { include("splash*.png") })
            if (platform != "macos") {
                copy {
                    from("release") { include("splash*.png") }
                    into("build/libs")
                }
            }

            // Native libraries inside jars (JNA's libjnidispatch) are not reached by
            // jpackage's signing, but unsigned ones make the notarization fail.
            if (platform == "macos" && macSigningEnabled) {
                scriptExec.exec {
                    commandLine("bash", file("scripts/sign-macos-jar-natives.sh").absolutePath, file("build/libs").absolutePath)
                }
            }

            // Startup cache: train it on an app image of this build and ship it next to the main JAR
            val aotInputDir = project.layout.buildDirectory.dir("libs").get().asFile
            File(aotInputDir, "fxt.aot").delete()
            val aotCacheShipped = aotCacheEnabled && buildAotCache(jpackageCmd, platform, arch, packageType,
                aotInputDir, project.layout.buildDirectory.dir("runtime/$platform-$arch").get().asFile,
                project.layout.buildDirectory.dir("aot/$platform-$arch-$packageType").get().asFile,
                project.version.toString())
            val aotJavaOption = if (aotCacheShipped) "--java-options\n-XX:AOTCache=${'$'}APPDIR/fxt.aot\n" else ""

            // Create arguments file to avoid command line length issues on Windows  
            val argsFile = File(project.layout.buildDirectory.asFile.get(), "jpackage-args-$platform-$arch-$packageType.txt")
            
            // Check if icon exists before adding it to arguments
            // For app-image, icon is embedded in the executable - use project relative path
            val projectIconPath = File(project.rootDir, iconPath).absolutePath
            val iconArg = if (File(project.rootDir, iconPath).exists()) "--icon\n$projectIconPath" else ""
            // Bundle native Rust update helper on Windows via --app-content
            val rustHelperArg = if (platform == "windows") {
                val helperExe = file("update-helper/target/release/fxt-update-helper.exe")
                if (!helperExe.exists()) {
                    throw GradleException("Rust update helper not found: ${helperExe.absolutePath}\nRun :buildWindowsUpdateHelper first.")
                }
                "--app-content\n${helperExe.absolutePath}"
            } else {
                ""
            }


            // Use custom runtime - REQUIRED for all packages
            val runtimePath = project.layout.buildDirectory.dir("runtime/$platform-$arch").get().asFile
            val runtimeFile = runtimePath
            if (!runtimeFile.exists() || !runtimeFile.isDirectory()) {
                throw GradleException("""
                    ❌ Runtime not found at: ${runtimeFile.absolutePath}

                    The jlink runtime is required for creating packages with embedded JVM.
                    Please run the corresponding runtime task first:
                    ./gradlew create${platformName}Runtime${archName}

                    Or ensure the runtime task dependency is correctly set up.
                """.trimIndent())
            }
            println("✅ Using custom runtime: ${runtimeFile.absolutePath}")
            println("📁 Runtime contents:")
            runtimeFile.listFiles()?.take(10)?.forEach { println("   - ${it.name}") }
            val runtimeArg = "--runtime-image\n${runtimeFile.absolutePath}"
            
            // Use absolute paths for better compatibility
            val inputDir = project.layout.buildDirectory.dir("libs").get().asFile.absolutePath
            val destDir = project.layout.buildDirectory.dir("dist/$platform-$arch-$packageType").get().asFile.absolutePath

            // File associations: registers the app as "Open with" candidate at install
            // time (Windows MSI registry, Linux mime/.desktop). Windows/Linux app-images get no
            // association artifacts from jpackage, so the flags are only useful for installers.
            // macOS declares its document types in release/macos/Info.plist instead: jpackage's
            // flags export own UTIs for .xml/.json that macOS ignores (those are public.xml/json).
            val faDir = project.projectDir.resolve("release/file-associations")
            val faExtensions = listOf("xml", "xsd", "xsl", "xslt", "sch", "schematron", "json")
            val faArgs = if (packageType != "app-image" && platform != "macos") {
                faExtensions.joinToString("\n") { "--file-associations\n${faDir.resolve("fa-$it.properties").absolutePath}" }
            } else {
                ""
            }

            // Second launcher: the command line (fxt-cli). Its java-options replace the GUI's, so
            // it starts headless without the JavaFX options; Windows gives it a console, and no
            // installer creates a menu entry or shortcut for it.
            val cliLauncherFile = File(project.layout.buildDirectory.asFile.get(), "jpackage-fxt-cli-$platform.properties")
            val cliPlatformProps = when (platform) {
                "windows" -> "win-console=true\nwin-shortcut=false\nwin-menu=false\n"
                "linux" -> "linux-shortcut=false\n"
                else -> ""
            }
            cliLauncherFile.writeText(
                "main-class=org.fxt.freexmltoolkit.cli.FxtCli\n" +
                "description=FreeXmlToolkit command line\n" +
                "java-options=--enable-preview --enable-native-access=ALL-UNNAMED,javafx.graphics " +
                "-Djava.awt.headless=true -XX:+UseG1GC -XX:+UseCompactObjectHeaders -XX:MaxRAMPercentage=50 " +
                "-Djava.library.path=${'$'}ROOTDIR/runtime/bin\n" +
                cliPlatformProps)
            val cliLauncherArg = "--add-launcher\nfxt-cli=${cliLauncherFile.absolutePath}"
            // a main class that is no javafx.application.Application, so FxtGui.main runs before the toolkit starts:
            // prism.order (rendering setting) and macOS's open-document hand-over take effect (see FxtLauncher)
            val guiMainClass = "org.fxt.freexmltoolkit.FxtLauncher"

            argsFile.writeText("""--type
$packageType
--input
$inputDir
--dest
$destDir
--name
$appName
--main-jar
FreeXmlToolkit.jar
--main-class
$guiMainClass
--app-version
${project.version}
--vendor
"Karl Kauc"
--copyright
"Copyright (c) Karl Kauc 2024"
--description
"FreeXMLToolkit - Universal Toolkit for XML"
$iconArg
$cliLauncherArg
$rustHelperArg
$runtimeArg
$faArgs
${guiJavaOptionsFor(platform).joinToString("\n") { "--java-options\n$it" }}
$aotJavaOption--verbose
$platformArgs""".trimIndent())
            
            // Add debug output after creating the file
            println("📍 jpackage from: $toolchainJavaHome")
            println("🔧 jpackage command: $jpackageCmd")
            println("📋 Arguments file: ${argsFile.absolutePath}")
            println("📄 Arguments file contents:")
            println(argsFile.readText())
            
            if (platform == "linux" && packageType == "app-image") {
                println("🐧 Running Linux app-image creation with runtime...")
            }
        }
        
        val argsFilePath = File(project.layout.buildDirectory.asFile.get(), "jpackage-args-$platform-$arch-$packageType.txt").absolutePath
        commandLine(jpackageCmd, "@$argsFilePath")
        isIgnoreExitValue = true
        
        // Post-processing for naming and packaging
        doLast {
            val sourceDir = "build/dist/$platform-$arch-$packageType"
            val version = project.version.toString()
            // the trained startup cache belongs to this package only (each package task trains its own)
            project.layout.buildDirectory.file("libs/fxt.aot").get().asFile.delete()

            // A failed jpackage run (e.g. signing error) must not surface only as a
            // missing artifact at upload time.
            val jpackageExitValue = executionResult.get().exitValue
            if (platform == "macos" && jpackageExitValue != 0) {
                throw GradleException("jpackage failed for $platform-$arch $packageType (exit code $jpackageExitValue)")
            }
            if (platform == "windows" && jpackageExitValue != 0) {
                val wixHint = if (packageType == "exe" || packageType == "msi") "\n\n" + """
                    jpackage builds .exe/.msi installers with the WiX Toolset. Common causes:
                      - WiX 4 or newer reports "error WIX0144: The extension 'WixToolset.Util.wixext' could not be found":
                        the extensions are not bundled and must match the WiX version (see `wix --version`), e.g.
                          wix extension add -g WixToolset.Util.wixext/7.0.1
                          wix extension add -g WixToolset.UI.wixext/7.0.1
                        (-g installs them into %USERPROFILE%\.wix\extensions, no admin rights needed;
                        they are downloaded from nuget.org, so a proxy may need HTTPS_PROXY).
                      - Newer WiX versions ask to accept the Open Source Maintenance Fee EULA once, e.g.
                          wix eula accept wix7
                      - WiX not found at all: install it (e.g. scoop install wixtoolset) and open a new terminal.
                    A runnable app without an installer (no WiX needed): gradlew zipWindowsAppImageX64
                """.trimIndent() else ""
                throw GradleException("jpackage failed for $platform-$arch $packageType (exit code $jpackageExitValue)$wixHint")
            }

            // Verify Rust helper made it into the package (Windows only)
            if (platform == "windows" && packageType == "app-image") {
                val expected = File("$sourceDir/FreeXmlToolkit/fxt-update-helper.exe")
                if (!expected.exists()) {
                    throw GradleException("Build inconsistent: missing $expected")
                }
                println("✅ Rust helper verified in app-image: ${expected.length()} bytes")
            }

            when {
                packageType == "app-image" -> {
                    // Ensure source directory exists before processing
                    if (file(sourceDir).exists()) {
                        // Copy additional files from release directory to app root.
                        // On Windows/Linux jpackage names the app-image directory
                        // after --name ("FreeXmlToolkit"); fall back to the
                        // lowercase variant defensively instead of assuming it.
                        // On macOS jpackage produces a signed FreeXmlToolkit.app
                        // bundle that must not be modified after codesign — ship
                        // the extras in a plain folder next to it instead.
                        val appRootDir = if (platform == "macos") {
                            File(sourceDir, "FreeXmlToolkit").apply { mkdirs() }
                        } else {
                            listOf("FreeXmlToolkit", "freexmltoolkit")
                                .map { File(sourceDir, it) }
                                .firstOrNull { it.isDirectory }
                                ?: throw GradleException("jpackage app root not found under $sourceDir")
                        }
                        
                        // Copy examples directory
                        val examplesSource = File("release/examples")
                        val examplesTarget = File(appRootDir, "examples")
                        if (examplesSource.exists()) {
                            copy {
                                from(examplesSource)
                                into(examplesTarget)
                            }
                            println("Copied examples directory to app root")
                        }
                        
                        // Copy log4j2.xml
                        val log4jSource = File("release/log4j2.xml")
                        File(appRootDir, "log4j2.xml")
                        if (log4jSource.exists()) {
                            copy {
                                from(log4jSource)
                                into(appRootDir)
                            }
                            println("Copied log4j2.xml to app root")
                        }

                        // Linux: freedesktop metadata (desktop entry, AppStream, icons) for
                        // Flatpak and other repackagers, see packaging/README.md
                        if (platform == "linux") {
                            copy {
                                from("packaging/linux/share")
                                into(File(appRootDir, "share"))
                            }
                            println("Copied freedesktop metadata to app root")
                        }
                        println("App-image created successfully in: $sourceDir")
                        println("Note: Use corresponding ZIP task to create archive")
                    } else {
                        println("Source directory $sourceDir does not exist")
                    }
                }
                packageType == "exe" -> {
                    // Rename exe files to match required naming convention
                    val expectedName = "FreeXmlToolkit-$arch-$version.exe"
                    fileTree(sourceDir).filter { it.name.endsWith(".exe") }.forEach { file ->
                        file.renameTo(File(file.parent, expectedName))
                    }
                }
                packageType == "msi" -> {
                    // Rename msi files to match required naming convention
                    val expectedName = "FreeXmlToolkit-$arch-$version.msi"
                    fileTree(sourceDir).filter { it.name.endsWith(".msi") }.forEach { file ->
                        file.renameTo(File(file.parent, expectedName))
                    }
                }
                packageType == "dmg" -> {
                    // Rename dmg files to match required naming convention
                    val expectedName = "FreeXmlToolkit-$arch-$version.dmg"
                    fileTree(sourceDir).filter { it.name.endsWith(".dmg") }.forEach { file ->
                        file.renameTo(File(file.parent, expectedName))
                    }
                }
                packageType == "pkg" -> {
                    // Rename pkg files to match required naming convention
                    val expectedName = "FreeXmlToolkit-$arch-$version.pkg"
                    fileTree(sourceDir).filter { it.name.endsWith(".pkg") }.forEach { file ->
                        file.renameTo(File(file.parent, expectedName))
                    }
                }
                packageType == "deb" -> {
                    // Rename deb files to match required naming convention
                    val debArch = if (arch == "arm64") "arm64" else "amd64"
                    val expectedName = "freexmltoolkit-${arch}_${version}_$debArch.deb"
                    fileTree(sourceDir).filter { it.name.endsWith(".deb") }.forEach { file ->
                        file.renameTo(File(file.parent, expectedName))
                    }
                }
                packageType == "rpm" -> {
                    // Rename rpm files to match required naming convention
                    val rpmArch = if (arch == "arm64") "aarch64" else "x86_64"
                    val expectedName = "freexmltoolkit-$arch-$version-1.$rpmArch.rpm"
                    fileTree(sourceDir).filter { it.name.endsWith(".rpm") }.forEach { file ->
                        file.renameTo(File(file.parent, expectedName))
                    }
                }
            }

            // Set timestamps on all output files to build time
            // This fixes the 1980-01-01 timestamp issue from GitHub Actions checkout
            val buildTime = System.currentTimeMillis()
            val outputDir = file(sourceDir)
            if (outputDir.exists()) {
                outputDir.walkTopDown().forEach { f ->
                    f.setLastModified(buildTime)
                }
                println("Updated timestamps in $sourceDir to build time")
                // ... except the JARs: the startup cache needs them at the training time (AotCacheStamps)
                if (packageType == "app-image") {
                    val image = if (platform == "macos") File(outputDir, "FreeXmlToolkit.app")
                        else listOf("FreeXmlToolkit", "freexmltoolkit").map { File(outputDir, it) }.first { it.isDirectory }
                    val appDir = appImageLayout(image, platform).appDir
                    if (File(appDir, "fxt.aot").isFile) {
                        println("Startup cache: ${stampAotJars(appDir)} JARs set to the training time")
                    }
                }
            }
        }
    }

    if (platform == "macos") {
        val notarizeTaskName = macNotarizeTaskName(packageType, arch)
        val distDir = "build/dist/$platform-$arch-$packageType"
        val artifact = when (packageType) {
            "app-image" -> "$distDir/FreeXmlToolkit.app"
            else -> "$distDir/FreeXmlToolkit-$arch-${project.version}.$packageType"
        }

        tasks.register<Exec>(notarizeTaskName) {
            group = "distribution"
            description = "Notarize and staple the signed $platform-$arch $packageType (see scripts/README.md)"
            dependsOn(taskName)
            // As a finalizer it would otherwise also run after a failed jpackage task
            val jpackageTask = tasks.named(taskName)
            onlyIf { jpackageTask.get().state.failure == null }
            commandLine("bash", "scripts/notarize-macos.sh", artifact)
        }

        // dmg/pkg are finished artifacts, so notarization simply follows the build; the
        // app-image is notarized by its ZIP task (before archiving).
        if (macNotarizationEnabled && packageType != "app-image") {
            tasks.named(taskName) { finalizedBy(notarizeTaskName) }
        }
    }
}

// Create all package types for all platform/architecture combinations with new naming convention

// ----------------------------------------------------------------------
// Native Rust Update Helper (Windows-only)
// ----------------------------------------------------------------------

val buildWindowsUpdateHelper = tasks.register<Exec>("buildWindowsUpdateHelper") {
    group = "distribution"
    description = "Compile native Rust UpdateHelper for Windows"

    workingDir = file("update-helper")
    commandLine("cargo", "build", "--release")

    onlyIf {
        System.getProperty("os.name").lowercase().contains("windows")
    }

    inputs.dir("update-helper/src")
    inputs.file("update-helper/build.rs")
    inputs.file("update-helper/manifest.xml")
    inputs.file("update-helper/Cargo.toml")
    inputs.file("update-helper/Cargo.lock")
    outputs.file("update-helper/target/release/fxt-update-helper.exe")

    // cargo does not read Gradle's/Java's proxy settings: a non-zero exit is reported below
    // with a proxy hint instead of the bare cargo failure.
    isIgnoreExitValue = true

    doFirst {
        println("📦 Compiling Rust update helper...")
        // Hand the proxy from gradle.properties (systemProp.https.proxy* / http.proxy*) to cargo,
        // unless the user already configured CARGO_HTTP_PROXY themselves.
        if (System.getenv("CARGO_HTTP_PROXY").isNullOrBlank()) {
            val scheme = if (!System.getProperty("https.proxyHost").isNullOrBlank()) "https" else "http"
            val host = System.getProperty("$scheme.proxyHost")
            if (!host.isNullOrBlank()) {
                val port = System.getProperty("$scheme.proxyPort")?.takeIf { it.isNotBlank() } ?: "8080"
                val user = System.getProperty("$scheme.proxyUser")
                val password = System.getProperty("$scheme.proxyPassword")
                fun enc(value: String) = URLEncoder.encode(value, Charsets.UTF_8).replace("+", "%20")
                val credentials = if (!user.isNullOrBlank()) {
                    enc(user) + (if (!password.isNullOrEmpty()) ":" + enc(password) else "") + "@"
                } else ""
                environment("CARGO_HTTP_PROXY", "http://$credentials$host:$port")
                val who = if (!user.isNullOrBlank()) " (user $user)" else ""
                println("🌐 Using proxy $host:$port$who for cargo")
            }
        }
    }
    doLast {
        val exitValue = executionResult.get().exitValue
        if (exitValue != 0) {
            throw GradleException("""
                cargo build failed (exit code $exitValue).

                If cargo reported "CONNECT tunnel failed, response 407", your HTTP proxy needs credentials.
                cargo does not use Gradle's proxy settings by itself; this task passes them on when they are set:
                  %USERPROFILE%\.gradle\gradle.properties:
                    systemProp.https.proxyHost=proxy.example.com
                    systemProp.https.proxyPort=8080
                    systemProp.https.proxyUser=DOMAIN\\user
                    systemProp.https.proxyPassword=secret
                Alternatively set CARGO_HTTP_PROXY, or in %USERPROFILE%\.cargo\config.toml:
                    [http]
                    proxy = "http://user:password@proxy.example.com:8080"
                If the proxy only accepts NTLM/Kerberos (Windows domain login), cargo cannot authenticate.
                Run a local relay proxy such as px (https://github.com/genotrance/px) and point cargo at it:
                    set CARGO_HTTP_PROXY=http://127.0.0.1:3128

                If cargo reported "linking with `link.exe` failed" and "link: extra operand", rustc found
                the GNU coreutils 'link' (Git for Windows / cmder usr\bin) instead of the MSVC linker,
                usually because the Visual Studio Build Tools are missing. Either:
                  - install the Build Tools for Visual Studio, workload "Desktop development with C++"
                    (MSVC x64 build tools + Windows SDK), or
                  - without admin rights, use the GNU toolchain (windres from MinGW embeds icon + manifest):
                    scoop install mingw
                    rustup toolchain install stable-x86_64-pc-windows-gnu
                    rustup default stable-x86_64-pc-windows-gnu
                    cd update-helper && cargo clean
                  Then make sure the build log shows no "Failed to embed icon/manifest" warning.
            """.trimIndent())
        }
        val output = file("update-helper/target/release/fxt-update-helper.exe")
        if (output.exists()) {
            println("✅ Helper built: ${output.absolutePath} (${output.length()} bytes)")
        } else {
            throw GradleException("Helper binary not produced at: ${output.absolutePath}")
        }
    }
}

val rustUpdateHelperBinary: Provider<File> = buildWindowsUpdateHelper.map {
    file("update-helper/target/release/fxt-update-helper.exe")
}

// Windows packages
createJPackageTask("createWindowsExecutableX64", "windows", "x64", "exe")
createJPackageTask("createWindowsMsiX64", "windows", "x64", "msi")
createJPackageTask("createWindowsAppImageX64", "windows", "x64", "app-image")
val zipWindowsAppImageX64 = createZipTask("createWindowsAppImageX64", "windows", "x64")
createJPackageTask("createWindowsExecutableArm64", "windows", "arm64", "exe")
createJPackageTask("createWindowsMsiArm64", "windows", "arm64", "msi")
createJPackageTask("createWindowsAppImageArm64", "windows", "arm64", "app-image")
val zipWindowsAppImageArm64 = createZipTask("createWindowsAppImageArm64", "windows", "arm64")

// macOS packages  
createJPackageTask("createMacOSExecutableX64", "macos", "x64", "dmg")
createJPackageTask("createMacOSPkgX64", "macos", "x64", "pkg")
createJPackageTask("createMacOSAppImageX64", "macos", "x64", "app-image")
val zipMacOSAppImageX64 = createZipTask("createMacOSAppImageX64", "macos", "x64")
createJPackageTask("createMacOSExecutableArm64", "macos", "arm64", "dmg")
createJPackageTask("createMacOSPkgArm64", "macos", "arm64", "pkg")
createJPackageTask("createMacOSAppImageArm64", "macos", "arm64", "app-image")
val zipMacOSAppImageArm64 = createZipTask("createMacOSAppImageArm64", "macos", "arm64")

// Linux packages
createJPackageTask("createLinuxDebX64", "linux", "x64", "deb")
createJPackageTask("createLinuxRpmX64", "linux", "x64", "rpm")
createJPackageTask("createLinuxAppImageX64", "linux", "x64", "app-image")
val zipLinuxAppImageX64 = createZipTask("createLinuxAppImageX64", "linux", "x64")
createJPackageTask("createLinuxDebArm64", "linux", "arm64", "deb")
createJPackageTask("createLinuxRpmArm64", "linux", "arm64", "rpm")
createJPackageTask("createLinuxAppImageArm64", "linux", "arm64", "app-image")
val zipLinuxAppImageArm64 = createZipTask("createLinuxAppImageArm64", "linux", "arm64")

// Convenience tasks for creating all packages per platform
tasks.register("createWindowsPackages") {
    group = "distribution"
    description = "Create all Windows packages"
    dependsOn(
        "createWindowsExecutableX64", "createWindowsMsiX64", zipWindowsAppImageX64,
        "createWindowsExecutableArm64", "createWindowsMsiArm64", zipWindowsAppImageArm64
    )
}

tasks.register("createMacOSPackages") {
    group = "distribution"
    description = "Create all macOS packages"
    dependsOn(
        "createMacOSExecutableX64", "createMacOSPkgX64", zipMacOSAppImageX64,
        "createMacOSExecutableArm64", "createMacOSPkgArm64", zipMacOSAppImageArm64
    )
}

tasks.register("createLinuxPackages") {
    group = "distribution"
    description = "Create all Linux packages"
    dependsOn(
        "createLinuxDebX64", "createLinuxRpmX64", zipLinuxAppImageX64,
        "createLinuxDebArm64", "createLinuxRpmArm64", zipLinuxAppImageArm64
    )
}

tasks.register("createAllExecutables") {
    group = "distribution"
    description = "Create native packages for all platforms and architectures"
    dependsOn("createWindowsPackages", "createMacOSPackages", "createLinuxPackages")
}

// Task to create a distribution with all packages
tasks.register<Zip>("packageDistribution") {
    group = "distribution"
    description = "Package all executables into a distribution archive"
    dependsOn("createAllExecutables")
    
    from("build/dist")
    archiveFileName.set("FreeXmlToolkit-${project.version}-all-platforms.zip")
    destinationDirectory.set(file("build/distribution"))
    
    doFirst {
        file("build/distribution").mkdirs()
    }
    
    doLast {
        val zipFile = archiveFile.get().asFile
        println("Distribution ZIP created: ${zipFile.absolutePath} (${zipFile.length()} bytes)")
    }
}

// ===============================
// jlink Runtime Creation using configured JDK with JavaFX
// ===============================

// Helper function to create jlink runtime images using configured JDK
// IMPORTANT: jlink can only create runtimes for the host platform
fun createJlinkRuntimeTask(taskName: String, platform: String, arch: String) {
    val currentOs = when {
        System.getProperty("os.name").lowercase().contains("windows") -> "windows"
        System.getProperty("os.name").lowercase().contains("mac") -> "macos"
        else -> "linux"
    }
    
    val currentArch = when {
        System.getProperty("os.arch").contains("aarch64") || System.getProperty("os.arch").contains("arm") -> "arm64"
        else -> "x64"
    }
    
    // Only create runtime for host platform/architecture
    if (platform != currentOs || arch != currentArch) {
        tasks.register(taskName) {
            group = "runtime"
            description = "Skip $platform-$arch runtime (can only create native runtime on $currentOs-$currentArch)"
            doFirst {
                println("⚠️ Skipping $platform-$arch runtime creation (cross-platform runtimes not supported)")
                println("💡 Current platform: $currentOs-$currentArch")
            }
        }
        return
    }
    
    tasks.register(taskName, Exec::class) {
        group = "runtime"
        description = "Create native jlink runtime image for $platform-$arch using configured JDK"
        dependsOn("jar")

        val runtimeDir = project.layout.buildDirectory.dir("runtime/$platform-$arch").get().asFile

        // Resolve JDK from Gradle toolchain (ensures we get the Liberica Full JDK with JavaFX)
        // Falls back to JAVA_HOME / java.home only if toolchain resolution fails
        val toolchainJavaHome = try {
            val launcher = javaToolchains.launcherFor {
                languageVersion = java.toolchain.languageVersion
                vendor = java.toolchain.vendor
            }.get()
            launcher.metadata.installationPath.asFile.absolutePath
        } catch (e: Exception) {
            System.getenv("JAVA_HOME") ?: System.getProperty("java.home")
        }

        doFirst {
            delete(runtimeDir)
            println("🔨 Creating native runtime for $platform-$arch")
            println("📍 Using JDK: $toolchainJavaHome")

            // Verify JavaFX modules are available in the JDK
            val jmodsDir = File(toolchainJavaHome, "jmods")
            val javafxGraphicsMod = File(jmodsDir, "javafx.graphics.jmod")
            if (!javafxGraphicsMod.exists()) {
                throw GradleException("""
                    ❌ JavaFX modules not found in JDK at: $toolchainJavaHome

                    The jlink runtime requires a JDK with JavaFX (e.g., Liberica Full JDK).
                    Found jmods at: ${jmodsDir.absolutePath}
                    Missing: javafx.graphics.jmod

                    Please install Liberica Full JDK 25 or set JAVA_HOME to a JDK that includes JavaFX.
                """.trimIndent())
            }
            println("✅ JavaFX modules found in JDK")
        }

        val jlinkCmd = if (currentOs == "windows")
            "$toolchainJavaHome/bin/jlink.exe" else "$toolchainJavaHome/bin/jlink"
        val modulePath = "$toolchainJavaHome/jmods"

        // Required modules including JavaFX (works with any JDK that includes JavaFX)
        val requiredModules = setOf(
            "java.base",
            "java.desktop",
            "java.xml",
            "java.xml.crypto",
            "java.logging",
            "java.prefs",
            "java.sql",
            "java.naming",
            "jdk.crypto.ec",
            // Kerberos (Negotiate) sign-in at corporate proxies: without it the JDK offers only NTLM,
            // which many proxies refuse ("Authentication failure"); jdk.security.auth for JAAS Kerberos
            "java.security.jgss",
            "jdk.security.jgss",
            "jdk.security.auth",
            "jdk.httpserver",
            "jdk.jsobject",
            // XML Calabash 3 transitive needs: kotlinx-coroutines (Unsafe),
            // commons-compress (zip filesystem), xmlresolver/httpclient (HTTP)
            "jdk.unsupported",
            "jdk.zipfs",
            "java.net.http",
            // Log4j's Interpolator JMX lookup (avoids a startup stack trace)
            "java.management",
            // com.sun.management.OperatingSystemMXBean: the installed memory (MemoryLimit.physicalMemoryMb) for the
            // Maximum memory slider and the large-file question - without it the slider offered up to 64 GB
            "jdk.management",
            // Java Access Bridge: AWT loads the assistive technologies registered in
            // .accessibility.properties and fails with an AWTError when the class is missing
            "jdk.accessibility",
            "javafx.base",
            "javafx.controls",
            "javafx.fxml",
            "javafx.graphics",
            "javafx.web",
            "javafx.swing"
        ) + if (currentOs == "windows") {
            // Windows certificate store (Windows-ROOT): company roots of HTTPS-inspecting proxies (SystemTrust)
            setOf("jdk.crypto.mscapi")
        } else emptySet()

        commandLine(
            jlinkCmd,
            "--module-path", modulePath,
            "--add-modules", requiredModules.joinToString(","),
            "--output", runtimeDir.absolutePath,
            "--compress=zip-9",
            "--no-header-files",
            "--no-man-pages",
            "--strip-debug"
        )

        doLast {
            println("✅ Native runtime image created for $platform-$arch in ${runtimeDir.absolutePath}")

            // Keep only the java launcher of the JDK's programs: external Java tools (Saxon HE 13 as an
            // external XSLT processor, JavaRuntime.executable()) run with it. Libraries (Windows keeps its
            // DLLs in bin/) stay; programs are *.exe on Windows and files without an extension elsewhere.
            File(runtimeDir, "bin").listFiles()?.forEach { f ->
                val name = f.name
                val program = if (currentOs == "windows") name.endsWith(".exe") else (f.isFile && !name.contains('.'))
                if (program && name != "java" && name != "java.exe") {
                    f.delete()
                }
            }

            // Verify the runtime contains JavaFX native libraries
            val runtimeBinDir = File(runtimeDir, "bin")
            val expectedNativeLib = if (currentOs == "windows") "glass.dll" else if (currentOs == "macos") "libglass.dylib" else "libglass.so"
            val nativeLib = File(runtimeBinDir, expectedNativeLib)
            if (!nativeLib.exists()) {
                println("⚠️ WARNING: JavaFX native library '$expectedNativeLib' not found in runtime/bin!")
                println("   This will cause EXCEPTION_ACCESS_VIOLATION on Windows if another JDK is on PATH.")
                println("   Ensure the JDK used for jlink includes JavaFX (Liberica Full JDK).")
            } else {
                println("✅ JavaFX native library verified: ${nativeLib.absolutePath}")
            }
        }
    }
}

// Create jlink runtime tasks for all platforms
createJlinkRuntimeTask("createWindowsRuntimeX64", "windows", "x64")
createJlinkRuntimeTask("createWindowsRuntimeArm64", "windows", "arm64")
createJlinkRuntimeTask("createLinuxRuntimeX64", "linux", "x64")
createJlinkRuntimeTask("createLinuxRuntimeArm64", "linux", "arm64")
createJlinkRuntimeTask("createMacOSRuntimeX64", "macos", "x64")
createJlinkRuntimeTask("createMacOSRuntimeArm64", "macos", "arm64")

// Convenience task to create all runtime images
tasks.register("createAllRuntimes") {
    group = "runtime"
    description = "Create jlink runtime images for all platforms"
    dependsOn(
        "createWindowsRuntimeX64", "createWindowsRuntimeArm64",
        "createLinuxRuntimeX64", "createLinuxRuntimeArm64",
        "createMacOSRuntimeX64", "createMacOSRuntimeArm64"
    )
}

// Task to run XmlCodeEditorV2 Demo
// The command line from the build: ./gradlew runCli --args="validate src/test/resources"
tasks.register<JavaExec>("runCli") {
    group = "application"
    description = "Runs fxt-cli (org.fxt.freexmltoolkit.cli.FxtCli); pass its arguments with --args"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("org.fxt.freexmltoolkit.cli.FxtCli")
    jvmArgs("--enable-preview", "--enable-native-access=ALL-UNNAMED,javafx.graphics", "-Djava.awt.headless=true")
    workingDir = project.rootDir
    standardInput = System.`in`
}

tasks.register<JavaExec>("runEditorV2Demo") {
    group = "application"
    description = "Run XmlCodeEditorV2 Demo Application"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("org.fxt.freexmltoolkit.demo.XmlCodeEditorV2Demo")
}

tasks.register<JavaExec>("runXmlViewsDemo") {
    group = "application"
    description = "Run XML Editor Views Demo (Tree/Grid/Text Views)"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("org.fxt.freexmltoolkit.demo.XmlEditorViewsDemo")
}

tasks.register<JavaExec>("runSimpleGridDemo") {
    group = "application"
    description = "Run Simple Grid Demo (Tests XmlGridView directly)"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("org.fxt.freexmltoolkit.demo.SimpleXmlGridDemo")
}

tasks.register<JavaExec>("runCanvasViewDemo") {
    group = "application"
    description = "Run XML Canvas View Demo (Canvas-based with embedded tables)"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("org.fxt.freexmltoolkit.demo.XmlCanvasViewDemo")
}

// Task to collect LOC data from git history
tasks.register<Exec>("collectLocData") {
    group = "reporting"
    description = "Collect LOC data from last 100 commits"

    doFirst {
        file("build/reports/loc").mkdirs()
        println("📊 Starting LOC data collection...")
    }

    commandLine("bash", "scripts/loc-analysis.sh")
}

// Task to assemble the LOC report from collected data
tasks.register<Exec>("assembleLocReport") {
    group = "reporting"
    description = "Assemble LOC report from collected data"

    dependsOn("collectLocData")

    commandLine("bash", "scripts/assemble-loc-report.sh")

    doLast {
        val reportFile = file("build/reports/loc/index.html")
        if (reportFile.exists()) {
            println("")
            println("✅ LOC report generated successfully!")
            println("📊 Report location: ${reportFile.absolutePath}")
            println("🌐 Open in browser: file://${reportFile.absolutePath}")
        } else {
            throw GradleException("Failed to generate LOC report")
        }
    }
}

// Main task to generate complete LOC report
tasks.register("generateLocReport") {
    group = "reporting"
    description = "Generate complete LOC analysis report for last 100 commits (Java only)"
    dependsOn("assembleLocReport")
}

// ===============================
// Static Analysis Configuration
// ===============================

pmd {
    toolVersion = "7.28.0"
    // Build-failing gate: the ruleset is tuned to a no-false-positive set and the codebase is clean.
    isIgnoreFailures = false
    ruleSetFiles = files("config/pmd/ruleset.xml")
    ruleSets = listOf()
}

checkstyle {
    toolVersion = "10.26.1"
    isIgnoreFailures = false
    configFile = file("config/checkstyle/checkstyle.xml")
    configProperties = mapOf("suppressionFile" to file("config/checkstyle/suppressions.xml").absolutePath)
}

spotbugs {
    ignoreFailures = false
    excludeFilter = file("config/spotbugs/exclude.xml")
    effort = com.github.spotbugs.snom.Effort.DEFAULT
    reportLevel = com.github.spotbugs.snom.Confidence.DEFAULT
}

tasks.withType<com.github.spotbugs.snom.SpotBugsTask>().configureEach {
    reports {
        create("xml") { required = true }
        create("html") { required = true }
    }
}

// Gate production code (src/main) strictly, but keep static analysis of the test sources
// report-only: test code is held to a lower bar and the rulesets are tuned for main code.
tasks.withType<Checkstyle>().configureEach { maxHeapSize.set("2g") } // large files (GridPainter) exceed the 512 MB default
tasks.named<Checkstyle>("checkstyleTest") { isIgnoreFailures = true }
tasks.named<Pmd>("pmdTest") { ignoreFailures = true }
tasks.named<com.github.spotbugs.snom.SpotBugsTask>("spotbugsTest") { ignoreFailures = true }

// The patched third-party Flowless sources (src/flowless, see PATCHES.md) stay as close to the original as
// possible: no reformatting, no style or bug-pattern gates (their findings are upstream's).
tasks.named<Checkstyle>("checkstyleMain") { exclude("org/fxmisc/flowless/**") }
tasks.named<Pmd>("pmdMain") { exclude("org/fxmisc/flowless/**") }

spotless {
    java {
        targetExclude("src/flowless/**")
        importOrder("java", "javax", "jakarta", "javafx", "org", "com", "")
        removeUnusedImports()
    }
}
