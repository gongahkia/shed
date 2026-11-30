"""Synthetic detector controls; no window, process or external input is launched."""
import importlib.util
from pathlib import Path
import sys
import unittest
from PIL import Image, ImageDraw, ImageFont, ImageOps

sys.dont_write_bytecode = True
spec=importlib.util.spec_from_file_location('interaction_control',Path(__file__).with_name('benchmark-editor-interaction.py'))
module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module)


class InteractionDetectorTest(unittest.TestCase):
    def test_marker_box_rejects_caret_joined_adjacent_rows(self):
        prefix=['5','1','1','1','2','1']
        self.assertIsNone(module.marker_box(prefix+['105','62','425','70']))
        self.assertEqual((77,77,267,89),module.marker_box(prefix+['154','64','380','24']))

    def test_scroll_control_rejects_small_unique_row_changes_even_when_mean_change_is_low(self):
        images=[]
        for x in [0,8]:
            image=Image.new('RGB',(360,250),'white');draw=ImageDraw.Draw(image)
            for y in range(0,240,25):draw.rectangle((x,y,x+2,y+10),fill='black')
            images.append(image)
        expected=ImageOps.autocontrast(images[0].convert('L'))
        self.assertTrue(module.pixels_match(images[1],expected))
        self.assertFalse(module.pixels_match(images[1],expected,.25))
        self.assertTrue(module.pixels_match(images[0],expected,.25))

    def test_key_control_rejects_blank_and_caret_block_without_expected_glyph(self):
        font=ImageFont.truetype(str(module.ROOT/'assets/fonts/JetBrainsMono-Regular.ttf'),26)
        expected=Image.new('RGB',(40,40),'white');ImageDraw.Draw(expected).text((5,1),'Q',font=font,fill='black')
        template=ImageOps.autocontrast(expected.convert('L'))
        blank=Image.new('RGB',(40,40),'white');caret=blank.copy();ImageDraw.Draw(caret).rectangle((5,5,20,28),fill='black')
        self.assertFalse(module.pixels_match(blank,template));self.assertFalse(module.pixels_match(caret,template))
        self.assertTrue(module.pixels_match(expected,template))


if __name__=='__main__': unittest.main()
