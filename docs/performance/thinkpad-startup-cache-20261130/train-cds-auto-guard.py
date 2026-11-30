from pathlib import Path
import subprocess,sys,os,time,json,signal
root=Path('/home/gongahkia/coding/projects/shed');sys.path.insert(0,str(root/'scripts'));sys.dont_write_bytecode=True
from native_fixture import Fixture
out=Path(__file__).resolve().parent;cache=out/'automatic-cache-guard';archive=None;report={}
for label in ['training','cached','corrupt']:
 f=Fixture();p=None
 try:
  f.validate();home=f.run_root/'home';(home/'.shed').mkdir();(home/'.shed/config.toml').write_text('schema_version = 1\n"keymap.profile" = "plain"\n"session.restore.on.start" = false\n')
  file=f.run_root/'work/cache-training.txt';file.write_text('safe cache training source\n');env=dict(f.env)
  for key in ['DISPLAY','XAUTHORITY']:
   if key in os.environ:env[key]=os.environ[key]
  env.update(JAVA='/usr/lib/jvm/java-21-openjdk/bin/java',SHED_JAR=str(root/'target/shed-2.0.0.jar'),XDG_CACHE_HOME=str(cache))
  env['JAVA_TOOL_OPTIONS']=f'-Xms64m -Xmx512m -Xlog:cds=info,class+load=info -Duser.home={home} -Djava.io.tmpdir={f.run_root/"tmp"} -Djava.util.prefs.userRoot={f.run_root/"config/prefs"}'
  if label=='training':
   selected=subprocess.run([str(root/'scripts/shed-cds.sh'),env['JAVA'],env['SHED_JAR']],env=env,text=True,capture_output=True,check=True);archive=Path(selected.stdout.strip())
  if label=='corrupt':
   archive.chmod(0o600);archive.write_bytes(b'corrupt archive')
  cmd=[str(root/'scripts/shed'),str(file)]
  logfile=out/f'cds-auto-guard-{label}.log'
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
  archive=next((cache/'shed/cds').glob('*.jsa'));text=logfile.read_text();report[label]={'exit':code,'archive_bytes':archive.stat().st_size if archive.exists() else 0,'shared_editor':'shed.Texteditor source: shared objects file' in text}
 finally:
  if p and p.poll() is None:os.killpg(p.pid,signal.SIGKILL);p.wait()
  f.close()
(out/'cds-automatic-guard.json').write_text(json.dumps(report,indent=2)+'\n');print(json.dumps(report,indent=2))
