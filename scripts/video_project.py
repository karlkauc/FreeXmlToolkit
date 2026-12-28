"""The timeline of a film as a Final Cut Pro 7 XML file (xmeml), which FilmCraft and other video editors
import: video clips, narration, music with its volume curve, chapter markers. Used by make-video.py --project.

Media paths are relative to the XML file, so the project folder can be moved. All times are frames."""
from dataclasses import dataclass, field
from xml.sax.saxutils import escape


@dataclass
class Clip:
    """Part of a media file on a track: `length` frames from `offset` in the file, placed at `start`."""
    name: str
    file: str            # path relative to the project file
    start: int
    length: int
    file_length: int
    offset: int = 0
    levels: list = field(default_factory=list)   # [(frame from the clip's start, gain)], 1.0 = as recorded


@dataclass
class Media:
    video: bool
    channels: int = 0


def levels(points, fps):
    """The volume curve [(second, gain)] with straight lines between its points as key frames
    [(frame, gain)]. Editors draw a line in decibels between two key frames; a fade from or to silence
    would fall off a cliff that way and gets points in between."""
    out = []
    for i, (t, gain) in enumerate(points):
        if i:
            t0, before = points[i - 1]
            if (gain == 0) != (before == 0):
                out += [(t0 + (t - t0) * k / 4, before + (gain - before) * k / 4) for k in (1, 2, 3)]
        out.append((t, gain))
    keys = {}
    for t, gain in out:
        keys[round(t * fps)] = round(gain, 5)
    return sorted(keys.items())


def xmeml(name, fps, size, video, audio, media, markers):
    """The document. video, audio: tracks (lists of Clip) from bottom to top; media: file → Media;
    markers: [(frame, name)]."""
    rate = f"<rate><timebase>{fps}</timebase><ntsc>FALSE</ntsc></rate>"
    picture = (f"<samplecharacteristics>{rate}<width>{size[0]}</width><height>{size[1]}</height>"
               "<pixelaspectratio>square</pixelaspectratio></samplecharacteristics>")
    sound = "<samplecharacteristics><depth>16</depth><samplerate>48000</samplerate></samplecharacteristics>"
    known = {}
    count = 0

    def file(clip):
        if clip.file in known:
            return f'<file id="{known[clip.file]}"/>'
        known[clip.file] = f"file-{len(known) + 1}"
        about = media[clip.file]
        streams = (f"<video>{picture}</video>" if about.video else "") + (
            f"<audio>{sound}<channelcount>{about.channels}</channelcount></audio>" if about.channels else "")
        return (f'<file id="{known[clip.file]}"><name>{escape(clip.file.rsplit("/", 1)[-1])}</name>'
                f"<pathurl>{escape(clip.file)}</pathurl>{rate}<duration>{clip.file_length}</duration>"
                f"<media>{streams}</media></file>")

    def volume(clip):
        if not clip.levels:
            return ""
        keys = "" if len(clip.levels) == 1 else "".join(
            f"<keyframe><when>{clip.offset + frame}</when><value>{gain:g}</value></keyframe>"
            for frame, gain in clip.levels)
        return ("<filter><effect><name>Audio Levels</name><effectid>audiolevels</effectid>"
                "<effectcategory>audiolevels</effectcategory><effecttype>audiolevels</effecttype>"
                "<mediatype>audio</mediatype><parameter><parameterid>level</parameterid><name>Level</name>"
                f"<valuemin>0</valuemin><valuemax>3.98109</valuemax><value>{clip.levels[0][1]:g}</value>{keys}"
                "</parameter></effect></filter>")

    def track(clips):
        nonlocal count
        rows = []
        end = 0
        for clip in clips:
            if clip.start < end or clip.length <= 0 or clip.offset + clip.length > clip.file_length:
                raise ValueError(f"clip {clip.name} overlaps the one before or reaches beyond its file: {clip}")
            end = clip.start + clip.length
            count += 1
            rows.append(f'<clipitem id="clip-{count}"><name>{escape(clip.name)}</name>'
                        f"<duration>{clip.file_length}</duration>{rate}<start>{clip.start}</start><end>{end}</end>"
                        f"<in>{clip.offset}</in><out>{clip.offset + clip.length}</out>{file(clip)}{volume(clip)}"
                        "</clipitem>")
        return "<track>" + "\n".join(rows) + "</track>\n"

    total = max(c.start + c.length for t in video + audio for c in t)
    marks = "".join(f"<marker><name>{escape(text)}</name><comment/><in>{at}</in><out>-1</out></marker>\n"
                    for at, text in markers)
    return ('<?xml version="1.0" encoding="UTF-8"?>\n<!DOCTYPE xmeml>\n<xmeml version="5">\n'
            f'<sequence id="sequence-1"><name>{escape(name)}</name><duration>{total}</duration>{rate}\n'
            f"<timecode>{rate}<string>00:00:00:00</string><frame>0</frame><displayformat>NDF</displayformat></timecode>\n"
            f"<media>\n<video><format>{picture}</format>\n{''.join(track(t) for t in video)}</video>\n"
            f"<audio><numOutputChannels>2</numOutputChannels><format>{sound}</format>\n"
            f"{''.join(track(t) for t in audio)}</audio>\n</media>\n{marks}</sequence>\n</xmeml>\n")
