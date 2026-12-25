---
paths:
  - "build.gradle.kts"
  - "src/**/app/AotTraining*"
  - "src/**/app/AotCacheStamps*"
  - "src/**/cli/WarmUpCommand*"
  - "src/**/AutoUpdateServiceImpl*"
  - "src/**/FxtGui.java"
  - ".github/workflows/build-packages-on-new-release.yml"
---

# Startup cache (JDK 25 AOT cache)

Every package ships `fxt.aot` next to its main JAR, launched with `-XX:AOTCache=$APPDIR/fxt.aot`: classes
come pre-loaded and pre-linked (JEP 483/514/515). Linux measurement (window shown): 3.6 s → 1.9 s. Windows 11
(warm, `phase_ready_ms` + main): 3.4 s → 2.6 s, window 3.7 s → 2.8 s; "Create VM" grows 0.1 → 0.8 s (the JVM
loads and links every cached class up front), which the later phases more than win back.

Every start logs one line to `fxt.log` (logger `org.fxt.freexmltoolkit.Startup`, INFO in `log4j2.xml`):
`Started: main … ms, launcher …, clinit …, cp_open …, splash …, fxml …, ready … ms (startup cache used|not used)`
(`StartupPhases.summary()`); `AotCacheStamps` logs its repair result there too.

**How it is built** (`build.gradle.kts`, block "Startup cache"): each package task first builds a training app
image (`buildAotCache`, same `guiJavaOptions`, no `-XX:AOTCache`: the JVM refuses it together with
`-XX:AOTCacheOutput`), sets its JARs to `AOT_JAR_MTIME_MS`, starts its launcher with
`JAVA_TOOL_OPTIONS=-XX:AOTCacheOutput=… -Dfxt.aot.training=true -Duser.home=build/aot/…/home` (Linux under
`xvfb-run`), checks the result with `-XX:AOTMode=on -version`, and copies it to `build/libs/fxt.aot` for the real
jpackage run. Logs: `build/aot/<platform>-<arch>-<type>/{training,check,jpackage}.log`. A failed training never
fails the build (package without cache, no `-XX:AOTCache`). `-PaotCache=false` skips it.

**The training run** (`app/AotTraining`): after the window is shown it opens the bundled example
(`ExampleFiles`) in every view mode, validates it, types into it, shows a confirmation dialog, then an XSD (diagram, overview), an XSLT, then `Platform.exit()`; 90 s deadline.
Off in training: telemetry, single-instance hand-over (`prepareProcess`), update check and plugin startup tasks
(`ShellBootstrap`). Classes loaded there are in the cache; everything in the cache is mapped at every start, so
adding steps makes the start a little slower and the first use of those features faster.

**Gotchas**
- The JVM uses the cache only when every class-path JAR has the trained **size and modification time**, and the
  module options (`--enable-preview`, `--add-exports`, `--enable-native-access`) match exactly. Change JVM options
  only in `guiJavaOptions`. The runtime image's time is not checked.
- jpackage gives every copied file the current time (also `--app-image`), so all JARs are trained at 2000-01-01
  (`AotCacheStamps.JAR_TIME` = `AOT_JAR_MTIME_MS`, pinned by `AotCacheStampsTest`) and set back after install:
  app image (doLast), Windows MSI/EXE (`fxt-cli warm-up`, LocalSystem), deb/rpm (postinst / `%post` built from
  jpackage's templates, `prepareLinuxPackageResources`), updates (`AutoUpdateServiceImpl` after extraction; on Windows also the Rust helper after the copy,
  `update-helper/src/aot.rs`: it runs from the new payload, so updates started by a version before 3.12.0 and
  JARs skipped as identical get the time too), else
  the app itself at a start without the cache (`AotCacheStamps.repairForNextStart`, only where writable).
- Portable ZIPs (Windows/Linux, Gradle `Zip`): a ZIP's DOS time is a local time without a zone, read back in the
  user's zone, so outside UTC the JARs came out hours off and the first start ran without the cache.
  `addExactZipTimes` (zip task `doLast`, commons-compress on the buildscript class path) adds the UTC times
  (extended timestamp 0x5455 + NTFS 0x000a); the macOS ZIP (`ditto`) keeps exact times anyway. Checked with
  unzip/bsdtar in another zone; whether Windows Explorer reads 0x000a is unverified. Without it (ZIPs up to
  3.11.0) `repairForNextStart` stamps the JARs (`stamped`) and the cache is used from the second start
  (checked on Windows 11).
- Not covered: macOS `.pkg` (root-owned, no postinstall yet), Flatpak (ostree sets times to 0, read-only).
- Windows: jpackage makes the launcher `.exe` read-only, which `File.deleteRecursively` cannot remove there:
  delete build folders with `deleteTree` (build.gradle.kts), else the next training's jpackage fails with
  "already exists" and the package silently goes without the cache.
- A virus scanner checks freshly written JARs at the first open: `cp_open` 7–8 s at the first start after copying
  an image, 0.17 s after (hence `fxt-cli warm-up` in the installer).
- From 32 GB heap the JVM drops compressed oops and the cache: `-XX:+UseCompressedOops -XX:ErgoHeapSizeLimit=31g`.
- `-XX:+UseCompactObjectHeaders` (JEP 519) is in `guiJavaOptions`, the CLI launcher, `run` and the tests: a
  cache trained without it is refused ("Unable to map shared spaces"). Measured 2026-12-22: live heap −10 %
  (10 MB XML, 20 MB XSD), start time and CLI unchanged, cache 106 → 111 MB.
- `-Xlog:aot*=off`: a cache that does not fit would otherwise print errors on stdout.
- Classes from the cache have a `CodeSource` **without location**: never `getProtectionDomain().getCodeSource()
  .getLocation()`, use `util/CodeLocation.of(Class)` (falls back to the class file's `jar:` URL). It broke the
  external log4j2.xml lookup and the updater's installation folder (`ApplicationLauncherLocator`). ControlsFX's
  `Translations` would fail the same way (unused by the app).
- Signed JARs (Saxon, BouncyCastle) are never cached ("Skipping … Signed JAR" in the training log).
- KDoc in `build.gradle.kts`: `lib/*.jar` opens a nested comment in Kotlin and silently comments out the rest of
  the script (all later tasks "not found").
- Telemetry: `app_start` `meta.aot_cache` = `on` when `java.vm.info` contains `sharing` (the bundled runtime has
  no default CDS archive, so `sharing` means the cache was mapped).

## Native splash (issue #68)

Windows/Linux launchers get `-splash:$APPDIR/splash.png` (`guiJavaOptionsFor(platform)`, not macOS): the Java
launcher shows the image before a JAR is opened. Images `release/splash{,@125pct,@150pct,@175pct,@2x}.png` are
rendered from the JavaFX splash by `NativeSplashImageGenerator` (test sources; `-Dprism.fontSizeLimit=1`, see its
comment) and checked by `NativeSplashTest`. `SplashScreen.show` takes over at the same place without entrance
animation and closes the image (`app/NativeSplash`) 150 ms later; `dismiss` closes it too (error path). Changing
the splash's look → render the images again.
