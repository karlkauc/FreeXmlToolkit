---
paths:
  - "videos/**"
  - "scripts/make-video.py"
  - "scripts/make-video-brand.py"
  - "scripts/website-videos.py"
  - "src/test/**/screenshots/*DocVideo*"
  - "src/test/**/DocVideoRecorder*"
---

# Tutorial videos

Generated end to end, see `videos/README.md`: `python3 scripts/make-video.py <id> --lang de|en` speaks the storyboard
`videos/<id>.json` with Piper (local, cache `~/.cache/fxt-video`), records the scenario class
`screenshots/*DocVideo` in the real application (`docVideos` task under Xvfb 1920x1080, UI language via
`fxt.locale` + `I18n.initialize`; `DocVideoRecorder` = ffmpeg x11grab, real pointer moves and clicks, keys fired in
the scene, `events.json` with scenes / clicks / keys / zoom regions) and cuts `build/videos/<id>-<lang>.mp4` with
subtitles and the upload text. The speech comes first; scenes wait for its length (`video.spoken`).

Opening, closing and music of the FreeXmlToolkit films are prepared files in `videos/brand/`, drawn and composed by
`scripts/make-video-brand.py`; `compose` puts them around films without a `theme.json` (`--no-brand` = without) and
shifts subtitles and chapters. The finale starts on a bar of the loop (120 BPM), so keep `outro_len` a multiple of 2 s.
