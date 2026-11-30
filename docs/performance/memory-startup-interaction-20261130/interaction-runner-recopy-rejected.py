#!/usr/bin/env python3
"""Matched X11 key/scroll-to-observed-pixels controls; run on a private Xvfb."""
import argparse
from difflib import SequenceMatcher
import importlib.util
import json
import math
import os
from pathlib import Path
import signal
import subprocess
import sys
import time

sys.dont_write_bytecode = True
from native_fixture import Fixture, digest
from PIL import ImageGrab, ImageOps, ImageChops, ImageStat

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location('visual_control', Path(__file__).with_name('benchmark-editor-visual.py'))
visual = importlib.util.module_from_spec(spec)
spec.loader.exec_module(visual)
MARKER = visual.MARKER
SCROLL_BOX = (120, 200, 480, 450)


def pixels_match(image, expected, tolerance=5):
    normalized = ImageOps.autocontrast(image.convert('L'))
    return max(ImageStat.Stat(ImageChops.difference(normalized, expected)).mean) < tolerance


def marker_box(cells):
    x, y, width, height = [int(value)//2 for value in cells[6:10]]
    # reject OCR boxes joined to an adjacent row by a moving caret
    if not 6 <= height <= 24 or width <= 0:
        return None
    return (x, y+45, x+width, y+45+height)


def retire(process, fixture, helpers):
    if process is None:
        return
    for pid, _ in visual.owned_processes(process.pid, fixture.root, helpers):
        try: os.kill(pid, signal.SIGTERM)
        except ProcessLookupError: pass
    try: os.killpg(process.pid, signal.SIGTERM)
    except ProcessLookupError: pass
    try: process.wait(timeout=3)
    except subprocess.TimeoutExpired:
        os.killpg(process.pid, signal.SIGKILL); process.wait()
    for pid, _ in visual.owned_processes(process.pid, fixture.root, helpers):
        try: os.kill(pid, signal.SIGKILL)
        except ProcessLookupError: pass
    deadline = time.monotonic()+3
    while visual.owned_processes(process.pid, fixture.root, helpers):
        if time.monotonic() > deadline: raise RuntimeError('owned helpers did not retire')
        time.sleep(.02)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ['baseline', 'candidate', 'sublime', 'jdk', 'output']:
        parser.add_argument('--'+name, required=True, type=Path)
    parser.add_argument('--pairs', type=int, default=3)
    parser.add_argument('--samples', type=int, default=12)
    parser.add_argument('--fixture-lines', type=int, default=15000)
    parser.add_argument('--language', choices=['text', 'java'], default='text')
    args = parser.parse_args()
    if not os.environ.get('DISPLAY'): parser.error('requires a private display')
    if not 1 <= args.pairs <= 5 or not 2 <= args.samples <= 50: parser.error('pairs 1..5; samples 2..50')
    if not 1000 <= args.fixture_lines <= 200000: parser.error('fixture-lines 1000..200000')
    output = args.output.absolute(); output.mkdir(parents=True, exist_ok=False)
    clipboard_source=output/'ClipboardControl.java'
    clipboard_source.write_text('import java.awt.Toolkit; import java.awt.datatransfer.DataFlavor; public class ClipboardControl { public static void main(String[] args) throws Exception { System.out.print((String)Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor)); System.exit(0); } }\n')
    compilation=Fixture()
    try:
        compilation.validate()
        subprocess.run([str(args.jdk/'bin/javac'),'-d',str(output),str(clipboard_source)],env=compilation.env,check=True,capture_output=True,timeout=60)
    finally: compilation.close()
    paths = {n: getattr(args, n).resolve(strict=True) for n in ['baseline', 'candidate', 'sublime']}
    line = ('class Widget%06d { String value = "text"; int count = 42; } // comment\n'
            if args.language == 'java' else 'line %06d alpha beta gamma delta epsilon zeta eta theta iota kappa\n')
    source = MARKER+'\n'+''.join(line % i for i in range(args.fixture_lines-1))
    report = dict(exit=1, errors=[], runs=[], method='XTest injection command launch to first observed expected pixels; includes command and capture latency, not physical keyboard/display latency',
                  hashes={n:digest(p) for n,p in paths.items()}, runner_sha256=digest(Path(__file__)),
                  fixture=dict(lines=args.fixture_lines, bytes=len(source.encode()), language=args.language),
                  pairs=args.pairs, samples_per_operation=args.samples, requested_poll_ms=2)

    def run(label, pair):
        fixture = Fixture(); process = None
        helpers = paths['sublime'].parent if label == 'sublime' else None
        try:
            fixture.validate(); env=dict(fixture.env)
            for key in ['DISPLAY','XAUTHORITY']:
                if key in os.environ: env[key]=os.environ[key]
            home=fixture.run_root/'home'; (home/'.shed').mkdir()
            (home/'.shed/config.toml').write_text('schema_version = 1\n"keymap.profile" = "plain"\n"session.restore.on.start" = false\n')
            document=fixture.run_root/('work/interaction.'+('java' if args.language=='java' else 'txt')); document.write_text(source)
            command=([str(paths[label]),'--stay','--multiinstance','--new-window',str(document)] if label=='sublime' else
                [str(args.jdk/'bin/java'),'-Xms64m','-Xmx512m',f'-Duser.home={home}',f'-Djava.io.tmpdir={fixture.run_root/"tmp"}',f'-Djava.util.prefs.userRoot={fixture.run_root/"config/prefs"}','-jar',str(paths[label]),str(document)])
            with (output/f'{pair}-{label}.log').open('w') as log:
                load_before=os.getloadavg()
                process=subprocess.Popen(command,cwd=fixture.run_root/'work',env=env,stdout=log,stderr=subprocess.STDOUT,start_new_session=True)
                deadline=time.monotonic()+30; window=None
                while time.monotonic()<deadline:
                    found=subprocess.run(['xdotool','search','--onlyvisible','--name','Shed|Sublime Text|interaction'],env=env,capture_output=True,text=True)
                    if found.returncode==0 and found.stdout.strip(): window=found.stdout.splitlines()[-1];break
                    time.sleep(.02)
                if window is None: raise RuntimeError('no owned document window')
                while not visual.window_geometry_ready(window,env):
                    if time.monotonic()>deadline: raise RuntimeError('window geometry did not settle')
                    time.sleep(.05)
                def keys(*values):
                    subprocess.run(['xdotool','key','--clearmodifiers',*values],env=env,check=True,capture_output=True,timeout=5)
                subprocess.run(['xdotool','windowfocus','--sync',window,'mousemove','--window',window,'300','120','click','1'],env=env,check=True,capture_output=True,timeout=5)
                def capture(box): return ImageGrab.grab(xdisplay=env['DISPLAY']).crop(box)
                def template(box): return ImageOps.autocontrast(capture(box).convert('L'))
                def wait_pixels(box, expected, started=None, present=True):
                    start=time.monotonic() if started is None else started; previous=start; absent=0.; polls=0; gap=0.
                    while time.monotonic()-start<8:
                        frame=capture(box); now=time.monotonic(); polls+=1;gap=max(gap,(now-previous)*1000);previous=now
                        if pixels_match(frame,expected,.25 if box==SCROLL_BOX else 5)==present:
                            return dict(ms=(now-start)*1000,last_absent_ms=absent,polls=polls,max_capture_gap_ms=gap)
                        absent=(now-start)*1000;time.sleep(.002)
                    frame.save(output/f'{pair}-{label}-failed.png');raise RuntimeError('expected source pixels did not arrive')
                def find_word(word, covered=False):
                    for attempt in range(24):
                        png=output/f'{pair}-{label}-ocr.png'
                        gray=ImageOps.autocontrast(ImageGrab.grab(xdisplay=env['DISPLAY']).crop((0,45,1120,180)).convert('L'))
                        histogram=gray.histogram()
                        if max(range(256),key=lambda i:histogram[i])<128: gray=ImageOps.invert(gray)
                        gray.resize((2240,270)).save(png)
                        result=subprocess.run(['tesseract',str(png),'stdout','--psm','6','tsv'],env=env,check=True,capture_output=True,text=True)
                        for row in result.stdout.splitlines()[1:]:
                            cells=row.split('\t')
                            recognized=cells[-1].strip().upper()
                            if recognized==word or (covered and SequenceMatcher(None,recognized,word).ratio()>=.9):
                                box=marker_box(cells)
                                if box is not None: return box
                        time.sleep(.2)
                    raise RuntimeError('OCR did not verify exact input marker '+word)
                time.sleep(1);keys('ctrl+Home',*(['Down']*8));time.sleep(.3)
                before_box=find_word(MARKER,covered=True)
                # the Home caret may cover the first glyph; validate the unchanged suffix instead
                before_box=(before_box[0]+min(30,(before_box[2]-before_box[0])//4),*before_box[1:])
                before=template(before_box)
                line_box=(before_box[2],before_box[1],min(1100,before_box[2]+50),before_box[3])
                before_line=capture(line_box)
                clipboard_checks=[]
                def copy_expected(expected, full=False):
                    copy_started=time.monotonic();attempts=0;errors=[]
                    while True:
                        subprocess.run(['xdotool','windowfocus','--sync',window,'mousemove','--window',window,'300','120','click','1'],env=env,check=True,capture_output=True,timeout=5)
                        keys('Escape')
                        if full: keys('ctrl+a','ctrl+c')
                        else: keys('ctrl+Home','shift+End','ctrl+c')
                        time.sleep(.1)
                        copied=subprocess.run([str(args.jdk/'bin/java'),'-Xmx128m',f'-Duser.home={home}',f'-Djava.io.tmpdir={fixture.run_root/"tmp"}','-cp',str(output),'ClipboardControl'],env=env,capture_output=True,text=True,timeout=8)
                        attempts+=1
                        if copied.returncode==0 and copied.stdout==expected:break
                        if copied.returncode!=0:errors.append(copied.stderr[-2000:])
                        if time.monotonic()-copy_started>8:
                            (output/f'{pair}-{label}-clipboard-error.txt').write_text('\n'.join(errors))
                            raise RuntimeError('private-display clipboard did not verify controlled source; see clipboard-error artifact')
                        time.sleep(.05)
                    clipboard_checks.append(dict(full_source=full,attempts=attempts,wait_ms=(time.monotonic()-copy_started)*1000,transient_errors=errors))
                    focused=subprocess.check_output(['xdotool','getwindowfocus'],env=env,text=True).strip()
                    clipboard_checks[-1]['focus_matches_top_level']=focused==window
                    # restore component focus after the auxiliary AWT clipboard reader
                    subprocess.run(['xdotool','windowfocus','--sync',window,'mousemove','--window',window,'300','120','click','1'],env=env,check=True,capture_output=True,timeout=5)
                    keys('ctrl+Home',*(['Down']*8))
                keys('ctrl+Home','End')
                subprocess.run(['xdotool','type','--clearmodifiers','--delay','0','Q'],env=env,check=True,capture_output=True);time.sleep(.25)
                keys(*(['Down']*8));time.sleep(.3)
                copy_expected(MARKER+'Q');time.sleep(.3)
                after_line=capture(line_box); changed=ImageChops.difference(before_line,after_line).getbbox()
                if changed is None:raise RuntimeError('verified edit did not change visible glyphs')
                # exclude the right edge where an insertion caret can overlap the glyph box
                if not 4<=changed[2]-changed[0]<=32:raise RuntimeError('changed glyph control is not one appended character')
                input_box=(line_box[0]+changed[0],line_box[1]+changed[1],line_box[0]+changed[2]-1,line_box[1]+changed[3]);after=template(input_box)
                after.save(output/f'{pair}-{label}-input-template.png');keys('Escape','ctrl+Home','End','BackSpace','Escape');wait_pixels(before_box,before)
                wait_pixels(input_box,after,present=False)
                keys('ctrl+Home');wait_pixels(before_box,before);time.sleep(.25)
                scroll_box=SCROLL_BOX;top=template(scroll_box)
                keys('Escape','Next');wait_pixels(scroll_box,top,present=False);time.sleep(.6);scrolled=template(scroll_box)
                if pixels_match(capture(scroll_box),top,.25): raise RuntimeError('PageDown did not change unique source rows')
                scrolled.save(output/f'{pair}-{label}-scroll-template.png');keys('ctrl+Home');wait_pixels(scroll_box,top)
                rows=[]
                for sample in range(args.samples):
                    keys('Escape','ctrl+Home','End');wait_pixels(before_box,before)
                    wait_pixels(input_box,after,present=False)
                    start=time.monotonic();inject=subprocess.Popen(['xdotool','type','--clearmodifiers','--delay','0','Q'],env=env,stdout=subprocess.PIPE,stderr=subprocess.PIPE)
                    try: measured=wait_pixels(input_box,after,start)
                    finally:
                        try: inject.wait(timeout=2)
                        except subprocess.TimeoutExpired: inject.kill();inject.wait()
                    if inject.returncode!=0: raise RuntimeError('key injection failed')
                    rows.append(dict(operation='key-to-observed-glyph',sample=sample,**measured))
                    keys('BackSpace','Escape');wait_pixels(before_box,before)
                    keys('ctrl+Home');wait_pixels(scroll_box,top)
                    if pixels_match(capture(scroll_box),scrolled,.25): raise RuntimeError('scroll baseline already matches target')
                    start=time.monotonic();inject=subprocess.Popen(['xdotool','key','--clearmodifiers','Next'],env=env,stdout=subprocess.PIPE,stderr=subprocess.PIPE)
                    try: measured=wait_pixels(scroll_box,scrolled,start)
                    finally:
                        try: inject.wait(timeout=2)
                        except subprocess.TimeoutExpired: inject.kill();inject.wait()
                    if inject.returncode!=0: raise RuntimeError('scroll injection failed')
                    rows.append(dict(operation='page-down-to-target-viewport',sample=sample,**measured))
                    time.sleep(.1)
                    if not pixels_match(capture(scroll_box),scrolled,.25): raise RuntimeError('target viewport did not remain settled')
                copy_expected(source,full=True);wait_pixels(before_box,before)
                if document.read_text()!=source: raise RuntimeError('input/restore changed source contents')
                ImageGrab.grab(xdisplay=env['DISPLAY']).save(output/f'{pair}-{label}-final.png')
                report['runs'].append(dict(editor=label,pair=pair,samples=rows,load_before=load_before,load_after=os.getloadavg(),clipboard_source_verified=True,clipboard_checks=clipboard_checks,input_box=input_box,scroll_box=scroll_box))
                print(label,pair,'PASS',flush=True)
        except Exception:
            if process is not None and 'DISPLAY' in env:
                ImageGrab.grab(xdisplay=env['DISPLAY']).save(output/f'{pair}-{label}-failure-screen.png')
            raise
        finally:
            try: retire(process,fixture,helpers)
            finally: fixture.close()
            if fixture.root.exists(): raise RuntimeError('fixture cleanup failed')
    try:
        for pair in range(args.pairs):
            for name in list(paths) if pair%2==0 else list(paths)[::-1]: run(name,pair)
        report['metrics']={}
        for name in paths:
            report['metrics'][name]={}
            for operation in ['key-to-observed-glyph','page-down-to-target-viewport']:
                rows=[s for r in report['runs'] if r['editor']==name for s in r['samples'] if s['operation']==operation]
                values=sorted(s['ms'] for s in rows)
                report['metrics'][name][operation]=dict(median_ms=values[math.ceil(len(values)*.5)-1],p95_ms=values[math.ceil(len(values)*.95)-1],samples=len(values),max_capture_gap_ms=max(s['max_capture_gap_ms'] for s in rows))
        report['exit']=0
    except Exception as error:
        report['errors'].append(str(error));raise
    finally: (output/'report.json').write_text(json.dumps(report,indent=2)+'\n')
    return report['exit']


if __name__=='__main__': raise SystemExit(main())
