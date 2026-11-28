#!/usr/bin/env python3
from __future__ import annotations

import sys
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(REPO / "pipeline"))
import assets  # noqa: E402

try:
    from fontTools.fontBuilder import FontBuilder
    from fontTools.pens.ttGlyphPen import TTGlyphPen
    from fontTools.ttLib import TTFont
except ImportError:
    FontBuilder = None
    TTGlyphPen = None
    TTFont = None


def write_test_font(path: Path, codepoints: set[int]) -> None:
    names = [".notdef", "space", "A"] + [
        f"uni{codepoint:04X}" for codepoint in sorted(codepoints)
    ]
    builder = FontBuilder(1000, isTTF=True)
    builder.setupGlyphOrder(names)
    cmap = {0x20: "space", 0x41: "A"}
    cmap.update({
        codepoint: f"uni{codepoint:04X}" for codepoint in codepoints
    })
    builder.setupCharacterMap(cmap)
    glyphs = {}
    for name in names:
        pen = TTGlyphPen(None)
        if name not in (".notdef", "space"):
            pen.moveTo((100, 0))
            pen.lineTo((100, 500))
            pen.lineTo((500, 500))
            pen.closePath()
        glyphs[name] = pen.glyph()
    builder.setupGlyf(glyphs)
    builder.setupHorizontalMetrics({name: (600, 0) for name in names})
    builder.setupHorizontalHeader(ascent=800, descent=-200)
    builder.setupNameTable({
        "familyName": "STS Test",
        "styleName": "Regular",
        "uniqueFontIdentifier": "STS Test Regular",
        "fullName": "STS Test Regular",
        "psName": "STS-Test-Regular",
    })
    builder.setupOS2(
        sTypoAscender=800, sTypoDescender=-200,
        usWinAscent=800, usWinDescent=200,
    )
    builder.setupPost()
    builder.setupMaxp()
    builder.save(path)


class FontSubsetTests(unittest.TestCase):
    def make_roots(self, root: Path) -> tuple[Path, Path]:
        src_root = root / "raw"
        dst_root = root / "vita"
        (src_root / "localization" / "jpn").mkdir(parents=True)
        (src_root / "localization" / "jpn2").mkdir(parents=True)
        (dst_root / "font" / "jpn").mkdir(parents=True)
        (src_root / "localization" / "jpn" / "text.json").write_text(
            '{"title":"日本語テスト"}', encoding="utf-8")
        (src_root / "localization" / "jpn2" / "extra.json").write_text(
            '{"more":"追加文字"}', encoding="utf-8")
        return src_root, dst_root

    def test_font_chars_includes_both_japanese_localization_directories(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            src_root, _ = self.make_roots(Path(td))
            chars = assets.font_chars(src_root, "jpn")
            for char in "日本語テスト追加文字":
                self.assertIn(ord(char), chars)
            self.assertIn(ord("A"), chars)

    def test_missing_localization_text_is_rejected_before_subsetting(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            with self.assertRaises(RuntimeError):
                assets.font_chars(Path(td), "jpn")

    @unittest.skipIf(FontBuilder is None, "fontTools is not installed")
    def test_subset_preserves_localized_glyphs_and_drops_unused_glyph(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            src_root, dst_root = self.make_roots(Path(td))
            used = {ord(char) for char in "日本語テスト追加文字"}
            font_path = dst_root / "font" / "jpn" / "test.ttf"
            write_test_font(font_path, used | {ord("中")})
            original_size = font_path.stat().st_size

            before, after = assets.subset_cjk_fonts(
                src_root, dst_root, {"jpn"})

            self.assertEqual(before, original_size)
            self.assertLess(after, before)
            font = TTFont(font_path)
            cmap = font.getBestCmap()
            font.close()
            for codepoint in used:
                self.assertIn(codepoint, cmap)
            self.assertNotIn(ord("中"), cmap)
            self.assertFalse(list(font_path.parent.glob("*.stsvita-tmp")))

    @unittest.skipIf(FontBuilder is None, "fontTools is not installed")
    def test_missing_localization_keeps_original_font_unchanged(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            src_root = root / "raw"
            dst_root = root / "vita"
            font_dir = dst_root / "font" / "jpn"
            font_dir.mkdir(parents=True)
            font_path = font_dir / "test.ttf"
            write_test_font(font_path, {ord("日"), ord("中")})
            original = font_path.read_bytes()

            before, after = assets.subset_cjk_fonts(
                src_root, dst_root, {"jpn"})

            self.assertEqual(before, after)
            self.assertEqual(font_path.read_bytes(), original)


if __name__ == "__main__":
    unittest.main()
