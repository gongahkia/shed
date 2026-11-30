"""Readiness detector checks only; no editor, display or native process is launched."""
import importlib.util
from pathlib import Path
import unittest
from unittest.mock import patch
from types import SimpleNamespace
import sys
sys.dont_write_bytecode = True
from PIL import Image, ImageDraw, ImageOps

spec = importlib.util.spec_from_file_location('editor_visual', Path(__file__).with_name('benchmark-editor-visual.py'))
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class VisualReadinessTest(unittest.TestCase):
    def test_process_disappearing_during_ownership_scan_is_ignored(self):
        with patch.object(module.subprocess, 'check_output', return_value='123 123 50\n'), \
                patch.object(Path, 'read_bytes', side_effect=ProcessLookupError):
            self.assertEqual([], module.owned_processes(123, Path('/tmp/owned-fixture')))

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

    def test_late_window_centering_requires_geometry_correction_before_sampling(self):
        result = SimpleNamespace(stdout='X=108\nY=67\nWIDTH=1224\nHEIGHT=765\n')
        with patch.object(module.subprocess, 'run', return_value=result) as run:
            self.assertFalse(module.window_geometry_ready('fixture-window', {}))
            self.assertEqual(run.call_count, 2)
            self.assertIn('windowmove', run.call_args.args[0])
        result = SimpleNamespace(stdout='X=0\nY=0\nWIDTH=1120\nHEIGHT=760\n')
        with patch.object(module.subprocess, 'run', return_value=result) as run:
            self.assertTrue(module.window_geometry_ready('fixture-window', {}))
            self.assertEqual(run.call_count, 1)


if __name__ == '__main__':
    unittest.main()
