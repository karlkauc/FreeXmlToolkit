---
paths:
  - "website/**"
  - "website-src/**"
  - "scripts/*website*"
  - "scripts/hosting/**"
  - "scripts/upload-*"
  - "mkdocs.yml"
  - "docs/.htaccess"
  - "docs/overrides/**"
---

# Website (www.freexmltoolkit.org)

The main address is `https://www.freexmltoolkit.org` (links, canonical, sitemap); the name without www
redirects there (`website/.htaccess`, `scripts/hosting/apache-freexmltoolkit.org.conf`). XML namespace URIs
`http://freexmltoolkit.org/…` are identifiers and stay as they are.

`website/` is generated: `python3 scripts/build-website.py` builds it from `website-src/<en|de>/<path>/index.html`
(title/description/nav header + `<main>`; `{{root}}` = site root, `{{home}}` = language root), with header, footer,
`<head>`, hreflang and `sitemap.xml` from the script; German pages go to `website/de/`. Screenshots come from
`docs/img` through the script's `IMAGES` map (WebP). Never edit `website/**/*.html`; `--check` fails when it is stale,
`scripts/check-website.py` checks links, both languages and the chrome. The documentation is published at
`freexmltoolkit.org/docs/` (`mkdocs.yml` `site_url`; `docs/.htaccess` relaxes the site's CSP for the MkDocs theme;
the GitHub Pages copy redirects there from `docs/overrides/main.html`). Upload: `scripts/upload-website.py --dir /www
--docs` (documentation), then without `--docs` (website); FTPS, password from `~/.netrc`; the site runs on an own Apache server since 2026-11-25: `--rsync fxtweb-upload:` (ssh alias of an rsync-only account behind `rrsync`, own key; VHost and setup in `scripts/hosting/apache-freexmltoolkit.org.conf`).
Videos page `/videos/`: `scripts/website-videos.py` copies the single films of the tutorial series (`videos/series.json`
only; the FundsXML films are not published) from `build/videos/`: MP4s into `build/website-videos-mp4/` → assets of the GitHub
pre-release `media-videos` (the web space is too small; never "latest"; the package workflow skips `media-*` tags),
WebVTT subtitles + chapters and WebP posters into `build/website-videos/` → the server's `videos/` folder via
`upload-website.py --videos`; it also writes `website-src/{en,de}/videos/index.html` (never edit those by hand). Player:
`website/assets/js/videos.js`. Steps in the script's docstring; `check-website.py` checks the side files against `build/website-videos/`.
Films in the documentation: a line `<!-- video: ID -->` in a page becomes the player (`scripts/mkdocs_videos.py`, a MkDocs
hook; `docs/overrides/javascripts/videos.js`, `.fxt-video` in `extra.css`). It reads `videos/<id>.json` and the generated,
committed `videos/films.json` (lengths, chapters; written by `website-videos.py`). Posters and subtitles are `/videos/…` of
the website, so they are missing in `mkdocs serve`. `docs/.htaccess` allows GitHub as `media-src`. Every film of
`series.json` must be on its `docs` page (`DocsVideosTest`).
