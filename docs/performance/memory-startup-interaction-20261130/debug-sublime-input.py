import os,sys,subprocess,time,json,importlib.util
from pathlib import Path
sys.path.insert(0,str(Path.cwd()/'scripts'));sys.dont_write_bytecode=True
from native_fixture import Fixture
from PIL import ImageGrab
spec=importlib.util.spec_from_file_location('control',Path('scripts/benchmark-editor-interaction.py'));m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m)
f=Fixture();p=None;out=Path.cwd()/'target/memory-startup-interaction/sublime-input-debug';out.mkdir(exist_ok=True);exe=(Path.cwd()/'target/thinkpad-optimization/comparator/sublime_text/sublime_text').resolve();rows=[]
try:
 f.validate();env=dict(f.env);env.update({k:os.environ[k] for k in ['DISPLAY','XAUTHORITY'] if k in os.environ});file=f.run_root/'work/debug.java';file.write_text('VISUALBENCHMARKREADY\n'+''.join(f'class Widget{i:06d} {{ int value = 42; }}\n' for i in range(15000)))
 log=(out/'process.log').open('w');p=subprocess.Popen([str(exe),'--stay','--multiinstance','--new-window',str(file)],env=env,stdout=log,stderr=subprocess.STDOUT,start_new_session=True);time.sleep(5)
 w=subprocess.check_output(['xdotool','search','--onlyvisible','--name','Sublime Text'],env=env,text=True).splitlines()[-1];subprocess.run(['xdotool','windowsize',w,'1120','760','windowmove',w,'0','0','windowfocus','--sync',w,'mousemove','--window',w,'300','120','click','1'],env=env,check=True);time.sleep(.5)
 def keys(*keys):subprocess.run(['xdotool','key','--clearmodifiers',*keys],env=env,check=True)
 def shot(name):time.sleep(.7);ImageGrab.grab(xdisplay=env['DISPLAY']).save(out/(name+'.png'));rows.append({'stage':name,'focus':subprocess.check_output(['xdotool','getwindowfocus'],env=env,text=True).strip(),'window':w})
 keys('ctrl+Home');shot('top');keys('Next');shot('basic-next')
 keys('ctrl+Home','shift+End','ctrl+c');r=subprocess.run(['/usr/lib/jvm/java-21-openjdk/bin/java','-cp',str(Path.cwd()/'target/memory-startup-interaction/interaction-java-pilot4'),'ClipboardControl'],env=env,text=True,capture_output=True);rows.append({'clipboard_exit':r.returncode,'clipboard':r.stdout,'stderr':r.stderr})
 subprocess.run(['xdotool','windowfocus','--sync',w,'mousemove','--window',w,'300','120','click','1'],env=env,check=True);keys('ctrl+Home');shot('copied-top');keys('Next');shot('copied-next')
 subprocess.run(['xdotool','keyup','Control_L','Control_R','Shift_L','Shift_R','Alt_L','Alt_R'],env=env,check=True);keys('ctrl+Home');shot('released-top');keys('Next');shot('released-next')
 (out/'result.json').write_text(json.dumps(rows,indent=2));print(json.dumps(rows,indent=2))
finally:
 try:m.retire(p,f,exe.parent)
 finally:f.close()
