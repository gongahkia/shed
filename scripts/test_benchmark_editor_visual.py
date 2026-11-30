"""Readiness detector checks only; no editor, display or native process is launched."""
import importlib.util
from pathlib import Path
import unittest
import sys
sys.dont_write_bytecode = True
from PIL import Image, ImageDraw, ImageOps

spec = importlib.util.spec_from_file_location('editor_visual', Path(__file__).with_name('benchmark-editor-visual.py'))
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class VisualReadinessTest(unittest.TestCase):
    def word(self, text, foreground, background):
        image = Image.new('RGB', (220, 24), background)
        ImageDraw.Draw(image).text((4, 2), text, fill=foreground)
        return image

    def test_blank_window_and_wrong_text_cannot_count_as_source_ready(self):
        template = ImageOps.autocontrast(self.word('VISUALBENCHMARKREADY', '#000000', '#ffffff').convert('L'))
        self.assertFalse(module.source_pixels_ready(Image.new('RGB', template.size, '#ffffff'), template))
        self.assertFalse(module.source_pixels_ready(self.word('NOT THE LOADED DOCUMENT', '#000000', '#ffffff'), template))

    def test_coloring_changes_do_not_wait_for_background_syntax(self):
        template = ImageOps.autocontrast(self.word('VISUALBENCHMARKREADY', '#000000', '#ffffff').convert('L'))
        self.assertTrue(module.source_pixels_ready(self.word('VISUALBENCHMARKREADY', '#c04030', '#ffffff'), template))


if __name__ == '__main__':
    unittest.main()
