"""python3 -m unittest discover -s scripts -p 'test_*.py'"""
import importlib.util
import tempfile
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

from video_project import Clip, Media, levels, xmeml


class VideoProjectTest(unittest.TestCase):

    def document(self, video=None):
        media = {"video/a & b.mp4": Media(True), "ton/sprache.wav": Media(False, 1), "ton/musik.wav": Media(False, 2)}
        video = video or [Clip("eins", "video/a & b.mp4", 0, 60, 100), Clip("zwei", "video/a & b.mp4", 60, 40, 100, 60)]
        audio = [[Clip("Sprache", "ton/sprache.wav", 15, 30, 30)],
                 [Clip("Musik", "ton/musik.wav", 0, 90, 90, levels=[(0, 1.0), (30, 0.1)])]]
        text = xmeml("Prüfen <1>", 30, (1920, 1080), [video], audio, media, [(60, "Kapitel Ä")])
        return ET.fromstring(text.encode())

    def test_clips_sit_at_their_place_and_share_one_file(self):
        clips = self.document().findall(".//video/track/clipitem")
        self.assertEqual([("0", "60", "0", "60"), ("60", "100", "60", "100")],
                         [tuple(c.findtext(t) for t in ("start", "end", "in", "out")) for c in clips])
        files = [c.find("file") for c in clips]
        self.assertEqual("video/a & b.mp4", files[0].findtext("pathurl"))
        self.assertEqual(files[0].get("id"), files[1].get("id"))
        self.assertEqual(0, len(files[1]), "described once, then only referred to")

    def test_markers_length_and_volume(self):
        doc = self.document()
        self.assertEqual("Prüfen <1>", doc.findtext("sequence/name"))
        self.assertEqual("100", doc.findtext("sequence/duration"))
        self.assertEqual(("60", "Kapitel Ä"), (doc.findtext(".//marker/in"), doc.findtext(".//marker/name")))
        self.assertEqual([("0", "1"), ("30", "0.1")],
                         [(k.findtext("when"), k.findtext("value")) for k in doc.iter("keyframe")])

    def test_overlapping_clips_and_clips_beyond_their_file_are_refused(self):
        for second in (Clip("b", "video/a & b.mp4", 50, 10, 100), Clip("b", "video/a & b.mp4", 60, 50, 100, 60)):
            with self.assertRaises(ValueError):
                self.document([Clip("a", "video/a & b.mp4", 0, 60, 100), second])

    def test_a_fade_to_silence_gets_points_in_between(self):
        self.assertEqual([(0, 0.8), (30, 0.1)], levels([(0, 0.8), (1, 0.1)], 30))
        self.assertEqual([(0, 0.8), (30, 0.6), (60, 0.4), (90, 0.2), (120, 0)], levels([(0, 0.8), (4, 0)], 30))


class SceneTimesTest(unittest.TestCase):
    """The scenes' places are read back from the subtitles make-video.py wrote for the film."""

    BOARD = {"scenes": [{"id": "a", "say": {"de": "Erster Satz. Zweiter, mit {XSD|X S D}!"}},
                        {"id": "b", "say": {"de": "Noch einer."}}]}

    def setUp(self):
        spec = importlib.util.spec_from_file_location("make_video", Path(__file__).with_name("make-video.py"))
        self.films = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(self.films)
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.srt = Path(self.folder.name) / "film.srt"
        spoken = [(at, 4.0, self.films.written(s["say"]["de"])) for at, s in zip((1.5, 63.25), self.BOARD["scenes"])]
        self.films.subtitles(self.srt, spoken)

    def test_every_scene_begins_with_its_first_subtitle(self):
        timing = {"a": {"duration": 4.0}, "b": {"duration": 4.0}}
        self.assertEqual({"a": 1.5, "b": 63.25}, self.films.scene_times(self.BOARD, "de", self.srt, timing))

    def test_a_changed_text_or_speech_is_refused(self):
        changed = {"scenes": [self.BOARD["scenes"][0], {"id": "b", "say": {"de": "Ganz anders."}}]}
        timing = {"a": {"duration": 4.0}, "b": {"duration": 4.0}}
        for board, lengths in ((changed, timing), (self.BOARD, {**timing, "b": {"duration": 5.0}})):
            with self.assertRaises(SystemExit):
                self.films.scene_times(board, "de", self.srt, lengths)


if __name__ == "__main__":
    unittest.main()
