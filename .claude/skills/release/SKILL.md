---
name: release
description: Release checklist for FreeXmlToolkit — version bump location, VersionUtil resolution chain, GitHub-release build trigger, and the tag-pinning gotcha when a release needs a fix commit.
---

# Release Checklist

The version is defined in a **single location**:

1. **build.gradle.kts** (line ~35): `version = "X.Y.Z"`

The Gradle build generates `build-info.properties` from this value during
`processResources`. At runtime, `org.fxt.freexmltoolkit.util.VersionUtil`
resolves the version (JAR manifest → `build-info.properties` → fallback),
so the About dialog, update check, etc. always show the current version —
including in IDE / `./gradlew run` mode.

**Release notes in the docs:** `docs/reference/whats-new.md` holds only `## Unreleased`. On a
release, move that section to the top of `docs/reference/whats-new-3.md` (all 3.x versions, newest
first) as `## X.Y.Z (YYYY-MM-DD)`, leave an empty `## Unreleased` behind, and update "current release
X.Y.Z" in the intro and the "Released versions" list of `whats-new.md`. A new major version gets its own
`whats-new-N.md` (nav entry in `mkdocs.yml`, links from `whats-new.md`).

**Release builds** are triggered by creating a GitHub release (`release: created`)
and are pinned to the tag's commit — a `gh run rerun` rebuilds the OLD commit.
If the release needs a fix commit: delete the release and tag
(`gh release delete <tag> --yes` + `git push origin :refs/tags/<tag>`), push the
fix, and recreate the release (lossless while no assets are attached).

**macOS signing:** the macOS jobs sign with Developer ID and notarize with Apple, driven
by repository secrets (`MACOS_*`, `APPLE_API_*`; setup and troubleshooting in
`scripts/README.md`). A rejected notarization fails the job and prints Apple's log.
To test signing without a release, start the workflow manually (`workflow_dispatch`) —
it uploads workflow artifacts instead of release assets. The Developer ID certificates
expire after five years; without the secrets the packages are built unsigned.

**Package managers:** after the build, the workflow writes `SHA256SUMS.txt` and updates the
Scoop bucket, the Homebrew tap and winget (jobs gated by repository variables); Flathub's
bot opens its own update PR. Every version needs a `<release>` entry in
`packaging/linux/share/metainfo/io.github.karlkauc.FreeXmlToolkit.metainfo.xml`
(`release.sh` adds it; `PackagingMetadataTest` checks it). Details: `packaging/README.md`.
