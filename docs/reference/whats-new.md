---
description: "What the next FreeXmlToolkit release brings, with links to the release notes of every version."
---

# What's New

The highlights of each release. The complete notes and all downloads are on the
[GitHub Releases page](https://github.com/karlkauc/FreeXmlToolkit/releases); the version you are
running is shown under **Help → About FreeXmlToolkit**.

Below: what the next release brings. The released versions are on [What's new in 3.x](whats-new-3.md)
(current release 3.9.1) and [2.x](whats-new-2.md).

## Unreleased

- **Fast rendering on Windows again.** 3.9.1 made the rendering setting take effect on Windows - and with it an old
  rule that chose the slow software rendering for integrated graphics (most office laptops), where Direct3D had
  always worked well: the Graphic view of a large report could stall for seconds. **Auto** now means hardware
  rendering on Windows, as on macOS; a render error still switches to software rendering for a few starts.
  [More](settings.md#rendering-mode)

## Released versions

- [3.x](whats-new-3.md) - 3.0 to 3.9.1, the current release
- [2.x](whats-new-2.md)
