"""MkDocs hook: shows a tutorial film on a documentation page.

A line of its own in a page

    <!-- video: xslt-run -->

becomes a player for that film. Title, description and the German version come from
videos/<id>.json, length and chapters from videos/films.json (written by scripts/website-videos.py).
The MP4s are assets of the GitHub release "media-videos" and are only fetched when the reader starts
the film; posters, subtitles and chapters come from /videos/ of the website, so they are missing in
a local "mkdocs serve". An unknown film id fails the build.
"""
import html
import json
import pathlib
import re

from mkdocs.exceptions import PluginError

ROOT = pathlib.Path(__file__).resolve().parent.parent
VIDEOS = ROOT / "videos"
MP4_URL = "https://github.com/karlkauc/FreeXmlToolkit/releases/download/media-videos/"
MARKER = re.compile(r"^<!-- video: ([a-z0-9-]+) -->[ \t]*$", re.MULTILINE)
AI_LABEL = "AI-generated narration voice, music, text and editing · real application footage"


def _json(path):
    return json.loads(path.read_text(encoding="utf-8"))


def _clock(seconds):
    return f"{seconds // 60}:{seconds % 60:02d}"


def _e(text):
    return html.escape(text, quote=True)


def player(video_id, films=None):
    """The player of one film as a single HTML block (no blank lines: Markdown would end the block)."""
    films = films or _json(VIDEOS / "films.json")["films"]
    film = films.get(video_id, {}).get("en")
    if film is None:
        raise PluginError(f"unknown film '{video_id}' (not in videos/films.json)")
    board = _json(VIDEOS / f"{video_id}.json")
    title = _e(board["title"]["en"])
    side = f"/videos/{video_id}-en"
    mp4 = f"{MP4_URL}{video_id}-en.mp4"
    o = [f'<figure class="fxt-video" id="video-{video_id}">',
         f'<video controls preload="none" playsinline poster="{side}.webp" width="1920" height="1080" '
         f'aria-label="Video: {title}">',
         f'<source src="{mp4}" type="video/mp4">']
    if film["subtitles"]:
        o.append(f'<track kind="subtitles" src="{side}.vtt" srclang="en" label="English">')
    if film["chapters"]:
        o.append(f'<track kind="chapters" src="{side}-chapters.vtt" srclang="en">')
    o += [f'<a href="{mp4}">{title}</a>',
          "</video>",
          "<figcaption>",
          f'<p class="fxt-video__title"><strong>Video: {title}</strong> <span>({_clock(film["seconds"])})</span></p>']
    if film["chapters"]:
        items = "".join(f'<li><a href="{mp4}#t={start}" data-t="{start}"><span>{_clock(start)}</span> {_e(name)}</a></li>'
                        for start, name in film["chapters"])
        o.append(f"<details><summary>Chapters</summary><ol>{items}</ol></details>")
    links = [f'<a href="/videos/#{video_id}">All videos</a>']
    if "de" in films[video_id]:
        links.insert(0, f'<a href="/de/videos/#{video_id}" hreflang="de" lang="de">Auf Deutsch ansehen</a>')
    o += [f'<p class="fxt-video__note">{AI_LABEL} · the film is loaded from GitHub when you start it · '
          + " · ".join(links) + "</p>",
          "</figcaption>",
          "</figure>"]
    return "\n".join(o)


def on_page_markdown(markdown, **_):
    return MARKER.sub(lambda m: player(m.group(1)), markdown)
