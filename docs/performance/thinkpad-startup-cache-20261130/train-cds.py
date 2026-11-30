from pathlib import Path
import subprocess,sys,os,time,json,signal
root=Path('/home/gongahkia/coding/projects/shed');sys.path.insert(0,str(root/'scripts'));sys.dont_write_bytecode=True
from native_fixture import Fixture
out=Path(__file__).resolve().parent;archive=out/'application.jsa';report={}
for label in ['training','cached']:
 f=Fixture();p=None
 try:
  f.validate();home=f.run_root/'home';(home/'.shed').mkdir();(home/'.shed/config.toml').write_text('schema_version = 1\n"keymap.profile" = "plain"\n"session.restore.on.start" = false\n')
  file=f.run_root/'work/cache-training.txt';file.write_text('safe cache training source\n');env=dict(f.env)
  for key in ['DISPLAY','XAUTHORITY']:
   if key in os.environ:env[key]=os.environ[key]
  cmd=['/usr/lib/jvm/java-21-openjdk/bin/java','-Xms64m','-Xmx512m','-Xshare:auto','-XX:+AutoCreateSharedArchive',f'-XX:SharedArchiveFile={archive}','-Xlog:cds=info,class+load=info',f'-Duser.home={home}',f'-Djava.io.tmpdir={f.run_root/"tmp"}',f'-Djava.util.prefs.userRoot={f.run_root/"config/prefs"}','-jar',str(root/'target/shed-2.0.0.jar'),str(file)]
  logfile=out/f'cds-{label}.log'
  with logfile.open('w') as log:
   p=subprocess.Popen(cmd,cwd=f.run_root/'work',env=env,stdout=log,stderr=subprocess.STDOUT,start_new_session=True)
   window=None;deadline=time.monotonic()+20
   while time.monotonic()<deadline:
    r=subprocess.run(['xdotool','search','--onlyvisible','--name','Shed'],env=env,capture_output=True,text=True)
    if r.returncode==0 and r.stdout.strip():window=r.stdout.splitlines()[-1];break
    time.sleep(.05)
   assert window is not None,'no GUI window';time.sleep(2)
   subprocess.run(['xdotool','windowfocus','--sync',window,'mousemove','--window',window,'500','250','click','1','key','--clearmodifiers','ctrl+q'],env=env,check=True)
   code=p.wait(timeout=30);assert code==0,code
  text=logfile.read_text();report[label]={'exit':code,'archive_bytes':archive.stat().st_size if archive.exists() else 0,'shared_editor':'shed.Texteditor source: shared objects file' in text}
 finally:
  if p and p.poll() is None:os.killpg(p.pid,signal.SIGKILL);p.wait()
  f.close()
(out/'cds-training.json').write_text(json.dumps(report,indent=2)+'\n');print(json.dumps(report,indent=2))
