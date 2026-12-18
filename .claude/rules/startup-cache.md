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
come pre-loaded and pre-linked (JEP 483/514/515). Linux measurement (window shown): 3.6 s → 1.9 s.

**How it is built** (`build.gradle.kts`, block "Startup cache"): each package task first builds a training app
image (`buildAotCache`, same `guiJavaOptions`, no `-XX:AOTCache`: the JVM refuses it together with
`-XX:AOTCacheOutput`), sets its JARs to `AOT_JAR_MTIME_MS`, starts its launcher with
`JAVA_TOOL_OPTIONS=-XX:AOTCacheOutput=… -Dfxt.aot.training=true -Duser.home=build/aot/…/home` (Linux under
`xvfb-run`), checks the result with `-XX:AOTMode=on -version`, and copies it to `build/libs/fxt.aot` for the real
jpackage run. Logs: `build/aot/<platform>-<arch>-<type>/{training,check,jpackage}.log`. A failed training never
fails the build (package without cache, no `-XX:AOTCache`). `-PaotCache=false` skips it.

**The training run** (`app/AotTraining`): after the window is shown it opens the bundled example
(`ExampleFiles`) in every view mode, an XSD (diagram, overview), an XSLT, then `Platform.exit()`; 90 s deadline.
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
  jpackage's templates, `prepareLinuxPackageResources`), updates (`AutoUpdateServiceImpl` after extraction), else
  the app itself at a start without the cache (`AotCacheStamps.repairForNextStart`, only where writable).
- Not covered: macOS `.pkg` (root-owned, no postinstall yet), Flatpak (ostree sets times to 0, read-only).
- From 32 GB heap the JVM drops compressed oops and the cache: `-XX:+UseCompressedOops -XX:ErgoHeapSizeLimit=31g`.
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
