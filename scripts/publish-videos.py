#!/usr/bin/env python3
"""Prepare the films of a video set for the web: a folder for a GitHub Pages repository.

    python3 scripts/publish-videos.py --set fundsxml --lang en --out ../fundsxml-videos

Takes the finished films from build/videos (made by make-video.py) and writes, for every series of the
set (series*.json) in watching order:

    <lang>/<NN>-<id>.mp4            the film, remuxed with +faststart (plays while it loads)
    <lang>/<NN>-<id>.vtt            subtitles (WebVTT, from the .srt)
    <lang>/<NN>-<id>-chapters.vtt   chapters (from the chapter list of the .txt)
    posters/<NN>-<id>.jpg           a frame of the title card
    videos.json                     the manifest: series, films, titles, descriptions, durations, chapters
    index.html                      a standalone player page (videos/web/player.html)
    wp-widget.html                  the same player as one block for a WordPress page (absolute URLs)
    sitemap.xml                     a video sitemap of the page (for Google Search Console)
    favicon.*, apple-touch-icon.png, og-image.png   the icons and the social preview (videos/web/make-icons.py)

index.html carries what search engines and link previews read: description, canonical URL, Open Graph and
Twitter card, a schema.org VideoObject per film (JSON-LD) and a plain list of all films with their
descriptions. A film's publication date (uploadDate) stays the date it first went online: kept from the
published videos.json, else the date git first saw its MP4 in the Pages repository, else today.

    python3 scripts/publish-videos.py --set fundsxml --out ../fundsxml-videos --pages-only

rebuilds only the pages, the sitemap and the icons from the published videos.json (no films needed).

The full series films (fundsxml-business-en.mp4, ...) are too large for a Pages repository; they are
listed in videos.json as assets of a GitHub release (--release, default v1) and copied to <out>/release/
for the upload (gh release upload). Needs ffmpeg and ffprobe.
"""
import argparse
import datetime
import html
import importlib.util
import json
import re
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
BUILD = ROOT / "build" / "videos"
WEB = ROOT / "videos" / "web"
TEMPLATE = WEB / "player.html"
ASSETS = ["favicon.ico", "favicon.svg", "apple-touch-icon.png", "og-image.png"]
SITE_TITLE = "FundsXML Insights – Video Series"


def make_video():
    """make-video.py as a module (its series helpers)."""
    spec = importlib.util.spec_from_file_location("make_video", ROOT / "scripts" / "make-video.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def duration(path):
    out = subprocess.check_output(["ffprobe", "-v", "error", "-show_entries", "format=duration",
                                   "-of", "default=nw=1:nk=1", str(path)], text=True)
    return float(out.strip())


def vtt_time(t):
    h, rest = divmod(t, 3600)
    m, s = divmod(rest, 60)
    return f"{int(h):02d}:{int(m):02d}:{s:06.3f}"


def srt_to_vtt(srt, vtt):
    text = srt.read_text(encoding="utf-8").replace("\r\n", "\n")
    text = re.sub(r"(\d\d:\d\d:\d\d),(\d\d\d)", r"\1.\2", text)
    vtt.write_text("WEBVTT\n\n" + text.strip() + "\n", encoding="utf-8")


def chapters_of(txt):
    """[(seconds, title)] from the chapter lines of the upload text (0:00 Intro, 1:02:03 ...)."""
    out = []
    for line in txt.read_text(encoding="utf-8").splitlines():
        m = re.fullmatch(r"(?:(\d+):)?(\d+):(\d\d) (.+)", line.strip())
        if m:
            h, mi, s, title = m.groups()
            out.append((int(h or 0) * 3600 + int(mi) * 60 + int(s), title))
    return out


def chapters_vtt(chapters, total, path):
    lines = ["WEBVTT", ""]
    for i, (start, title) in enumerate(chapters):
        end = chapters[i + 1][0] if i + 1 < len(chapters) else total
        lines += [str(i + 1), f"{vtt_time(start)} --> {vtt_time(end)}", title, ""]
    path.write_text("\n".join(lines), encoding="utf-8")


def faststart(source, target):
    """Remux for the web: picture and sound only, keeping the metadata (title, the AI note in comment)."""
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", str(source), "-map", "0:v", "-map", "0:a", "-map_metadata", "0",
                    "-c", "copy", "-movflags", "+faststart", str(target)], check=True)


def poster(source, target, at=1.5):
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-ss", str(at), "-i", str(source), "-frames:v", "1",
                    "-vf", "scale=640:-2", "-q:v", "4", str(target)], check=True)


def upload_text(txt):
    """The description: the paragraph after the title in the .txt."""
    parts = [p.strip() for p in txt.read_text(encoding="utf-8").split("\n\n")]
    return parts[1] if len(parts) > 1 else ""


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--set", required=True)
    ap.add_argument("--lang", default="en")
    ap.add_argument("--out", type=Path, required=True)
    ap.add_argument("--base-url", default="https://fundsxml.github.io/videos/",
                    help="where the Pages site is served (for the WordPress block)")
    ap.add_argument("--repo", default="fundsxml/videos")
    ap.add_argument("--release", default="v1")
    ap.add_argument("--partial", action="store_true", help="skip films that are not made yet (and empty series)")
    ap.add_argument("--films", nargs="+", help="publish only these films (with --partial: an early release)")
    ap.add_argument("--update", action="store_true",
                    help="with --films: replace only these films and keep every other film and the full series "
                         "films of the published videos.json (their audience and title are taken from the storyboards)")
    ap.add_argument("--pages-only", action="store_true",
                    help="rebuild index.html, wp-widget.html, sitemap.xml and the icons from the published videos.json")
    args = ap.parse_args()
    if args.update and not args.films:
        ap.error("--update needs --films")
    base = args.base_url if args.base_url.endswith("/") else args.base_url + "/"
    if args.pages_only:
        manifest = json.loads((args.out / "videos.json").read_text(encoding="utf-8"))
        set_published(manifest, {}, args.out)
        write_pages(manifest, args.out, base)
        return 0
    published_before = {}
    if (args.out / "videos.json").exists():
        published_before = {f["id"]: f["published"]
                            for s in json.loads((args.out / "videos.json").read_text(encoding="utf-8"))["series"]
                            for f in s["films"] if f.get("published")}
    previous = {}
    if args.update:
        published = json.loads((args.out / "videos.json").read_text(encoding="utf-8"))
        previous = {f["id"]: f for s in published["series"] for f in s["films"]}
        previous.update({"_full:" + s["id"]: s["full"] for s in published["series"] if s.get("full")})
        args.release = published["release"].rsplit("/", 1)[-1]

    mv = make_video()
    mv.BOARDS = ROOT / "videos" / args.set
    theme = json.loads((mv.BOARDS / "theme.json").read_text(encoding="utf-8")) if (mv.BOARDS / "theme.json").exists() else {}
    lang = args.lang
    out = args.out
    (out / lang).mkdir(parents=True, exist_ok=True)
    (out / "posters").mkdir(exist_ok=True)
    (out / "release").mkdir(exist_ok=True)

    manifest = {"lang": lang, "series": [], "release": f"https://github.com/{args.repo}/releases/tag/{args.release}",
                "disclaimer": theme.get("text", {}).get(lang, {}).get("disclaimer", ""),
                # who each film is for: label, colour (the film's accent) and a short description
                "audiences": {key: {"label": a["label"][lang], "color": a["colors"]["accent"],
                                    "description": a.get("description", {}).get(lang, "")}
                              for key, a in theme.get("audiences", {}).items()}}
    for spec in mv.series_specs():
        series = {"id": spec["id"], "title": spec["title"][lang], "films": []}
        for film_id in spec["videos"]:
            board = json.loads((mv.BOARDS / f"{film_id}.json").read_text(encoding="utf-8"))
            mp4 = BUILD / f"{film_id}-{lang}.mp4"
            if args.update and film_id not in args.films and film_id in previous:
                kept = dict(previous[film_id])
                kept.update({"title": board["title"][lang], "audience": board.get("audience")})
                series["films"].append(kept)
                continue
            if args.films and film_id not in args.films:
                continue
            if not mp4.exists():
                if args.partial:
                    continue
                sys.exit(f"missing {mp4}: make the film first")
            if args.partial:   # a film that is still being written has no index yet: leave it out this time
                try:
                    duration(mp4)
                except subprocess.CalledProcessError:
                    print("skipped (not finished)", mp4.name)
                    continue
            name = f"{mv.film_number(film_id):02d}-{film_id}"
            faststart(mp4, out / lang / f"{name}.mp4")
            srt_to_vtt(BUILD / f"{film_id}-{lang}.srt", out / lang / f"{name}.vtt")
            total = duration(mp4)
            chapters = chapters_of(BUILD / f"{film_id}-{lang}.txt")
            chapters_vtt(chapters, total, out / lang / f"{name}-chapters.vtt")
            poster(mp4, out / "posters" / f"{name}.jpg")
            series["films"].append({
                "id": film_id, "number": mv.film_number(film_id), "title": board["title"][lang],
                "audience": board.get("audience"),
                "description": board.get("description", {}).get(lang) or upload_text(BUILD / f"{film_id}-{lang}.txt"),
                "duration": round(total, 1), "chapters": [{"t": t, "title": c} for t, c in chapters],
                "mp4": f"{lang}/{name}.mp4", "subtitles": f"{lang}/{name}.vtt",
                "chapters_vtt": f"{lang}/{name}-chapters.vtt", "poster": f"posters/{name}.jpg"})
            print("film", name)
        full = BUILD / f"{spec['id']}-{lang}.mp4"
        if args.update and "_full:" + spec["id"] in previous:
            series["full"] = previous["_full:" + spec["id"]]
        elif full.exists() and not args.films:
            faststart(full, out / "release" / full.name)
            shutil.copy2(BUILD / f"{spec['id']}-{lang}.srt", out / "release" / f"{spec['id']}-{lang}.srt")
            series["full"] = {"title": f"{spec['title'][lang]} (all films)", "duration": round(duration(full), 1),
                              "url": f"https://github.com/{args.repo}/releases/download/{args.release}/{full.name}"}
            print("full film", full.name)
        if series["films"]:
            manifest["series"].append(series)

    set_published(manifest, published_before, out)
    write_pages(manifest, out, base)
    return 0


def first_commit_date(repo, path):
    """When git first saw path in repo (ISO 8601 with offset), or None."""
    try:
        dates = subprocess.run(["git", "-C", str(repo), "log", "--diff-filter=A", "--format=%cI", "--", path],
                               capture_output=True, text=True, check=True).stdout.split()
    except (subprocess.CalledProcessError, FileNotFoundError):
        return None
    return dates[-1] if dates else None


def set_published(manifest, before, out):
    """Give every film its first publication date (uploadDate): kept, else from git, else now."""
    now = datetime.datetime.now(datetime.timezone.utc).astimezone().isoformat(timespec="seconds")
    for series in manifest["series"]:
        for film in series["films"]:
            if not film.get("published"):
                film["published"] = before.get(film["id"]) or first_commit_date(out, film["mp4"]) or now


def iso_duration(seconds):
    seconds = round(seconds)
    return f"PT{seconds // 60}M{seconds % 60}S"


def clock(seconds):
    seconds = round(seconds)
    return f"{seconds // 60}:{seconds % 60:02d}"


def page_description(manifest):
    films = sum(len(s["films"]) for s in manifest["series"])
    return (f"{films} free films on FundsXML, the open XML standard for fund data exchange: fund master data, "
            "NAVs, portfolios, regulatory templates (EMT, EET, TPT) and running FundsXML in production. "
            "For business, data specialists and engineers.")


def seo_head(manifest, base):
    """Description, canonical URL, Open Graph, Twitter card and a schema.org VideoObject per film."""
    desc = page_description(manifest)
    e = lambda t: html.escape(t, quote=True)
    tags = [
        f'<meta name="description" content="{e(desc)}">',
        f'<link rel="canonical" href="{e(base)}">',
        f'<link rel="sitemap" type="application/xml" href="{e(base)}sitemap.xml">',
        '<meta property="og:type" content="website">',
        '<meta property="og:site_name" content="FundsXML">',
        f'<meta property="og:title" content="{e(SITE_TITLE)}">',
        f'<meta property="og:description" content="{e(desc)}">',
        f'<meta property="og:url" content="{e(base)}">',
        f'<meta property="og:image" content="{e(base)}og-image.png">',
        '<meta property="og:image:width" content="1200">',
        '<meta property="og:image:height" content="630">',
        f'<meta property="og:image:alt" content="{e(SITE_TITLE)}">',
        f'<meta property="og:locale" content="{"en_GB" if manifest["lang"] == "en" else manifest["lang"]}">',
        '<meta name="twitter:card" content="summary_large_image">',
    ]
    publisher = {"@type": "Organization", "name": "FundsXML", "url": "https://www.fundsxml.org/"}
    videos, position = [], 0
    for series in manifest["series"]:
        for film in series["films"]:
            position += 1
            videos.append({"@type": "ListItem", "position": position, "item": {
                "@type": "VideoObject", "@id": base + "#" + film["id"], "url": base + "#" + film["id"],
                "name": film["title"], "description": film["description"],
                "thumbnailUrl": [base + film["poster"]], "uploadDate": film["published"],
                "duration": iso_duration(film["duration"]), "contentUrl": base + film["mp4"],
                "inLanguage": manifest["lang"], "isFamilyFriendly": True,
                "license": "https://creativecommons.org/licenses/by/4.0/", "publisher": publisher,
                "isPartOf": {"@type": "CreativeWorkSeries", "name": series["title"]}}})
    graph = {"@context": "https://schema.org", "@graph": [
        {"@type": "CollectionPage", "@id": base, "url": base, "name": SITE_TITLE, "description": desc,
         "inLanguage": manifest["lang"], "publisher": publisher, "image": base + "og-image.png",
         "mainEntity": {"@id": base + "#films"}},
        {"@type": "ItemList", "@id": base + "#films", "name": SITE_TITLE, "itemListElement": videos}]}
    ld = json.dumps(graph, ensure_ascii=False, indent=1).replace("</", "<\\/")
    tags.append(f'<script type="application/ld+json">\n{ld}\n</script>')
    return "\n".join(tags)


def film_index(manifest):
    """All films as plain HTML: readable without JavaScript and for search engines; links play the film."""
    e = html.escape
    parts = ['<details class="fxv-all">', "<summary>All films with descriptions</summary>"]
    for series in manifest["series"]:
        parts.append(f"<h3>{e(series['title'])}</h3>")
        parts.append("<ol>")
        for film in series["films"]:
            parts.append(f'<li><a href="#{e(film["id"])}">{e(film["title"])}</a> '
                         f'<span>({clock(film["duration"])})</span><p>{e(film["description"])}</p></li>')
        parts.append("</ol>")
    parts.append("</details>")
    return "\n".join(parts)


def sitemap(manifest, base):
    """A video sitemap: the one page and every film on it."""
    x = lambda t: html.escape(str(t), quote=False)
    lines = ['<?xml version="1.0" encoding="UTF-8"?>',
             '<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9"',
             '        xmlns:video="http://www.google.com/schemas/sitemap-video/1.1">',
             "  <url>", f"    <loc>{x(base)}</loc>"]
    for series in manifest["series"]:
        for film in series["films"]:
            lines += ["    <video:video>",
                      f"      <video:thumbnail_loc>{x(base + film['poster'])}</video:thumbnail_loc>",
                      f"      <video:title>{x(film['title'])}</video:title>",
                      f"      <video:description>{x(film['description'][:2048])}</video:description>",
                      f"      <video:content_loc>{x(base + film['mp4'])}</video:content_loc>",
                      f"      <video:duration>{round(film['duration'])}</video:duration>",
                      f"      <video:publication_date>{x(film['published'])}</video:publication_date>",
                      "      <video:family_friendly>yes</video:family_friendly>",
                      "    </video:video>"]
    lines += ["  </url>", "</urlset>", ""]
    return "\n".join(lines)


def write_pages(manifest, out, base):
    """videos.json, the player page, the WordPress block, the sitemap and the icons."""
    (out / "videos.json").write_text(json.dumps(manifest, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    template = TEMPLATE.read_text(encoding="utf-8")
    widget = template.split("<!-- widget -->")[1].split("<!-- /widget -->")[0].strip()
    data = json.dumps(manifest, ensure_ascii=False).replace("</", "<\\/")
    page = (template.replace("/*VIDEOS*/null", data).replace("/*BASE*/''", "''")
            .replace("<!--SEO-->", seo_head(manifest, base)).replace("<!--INDEX-->", film_index(manifest)))
    (out / "index.html").write_text(page, encoding="utf-8")
    block = widget.replace("/*VIDEOS*/null", data).replace("/*BASE*/''", json.dumps(base))
    (out / "wp-widget.html").write_text(block + "\n", encoding="utf-8")
    (out / "sitemap.xml").write_text(sitemap(manifest, base), encoding="utf-8")
    for name in ASSETS:
        shutil.copy2(WEB / name, out / name)
    print("wrote", out / "videos.json", out / "index.html", out / "wp-widget.html", out / "sitemap.xml")


if __name__ == "__main__":
    sys.exit(main())
