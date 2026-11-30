from pathlib import Path
import subprocess,sys,json,os,time,threading,math
source_lines=int(sys.argv[1]) if len(sys.argv)>1 else 15000
root=Path('/home/gongahkia/coding/projects/shed');sys.path.insert(0,str(root/'scripts'));sys.dont_write_bytecode=True
from native_fixture import Fixture,digest
out=Path(__file__).resolve().parent;compile_fixture=Fixture();observations=[]
try:
 compile_fixture.validate();classes=compile_fixture.run_root/'classes';classes.mkdir()
 subprocess.run(['/usr/lib/jvm/java-21-openjdk/bin/javac','-cp',str(out/'baseline.jar'),'-d',str(classes),str(out/'profile-source/EditorWorkflowProbe.java')],env=compile_fixture.env,check=True)
 for pair in range(1):
  for name in ['candidate']:
   f=Fixture();p=None;watchdog=None
   try:
    f.validate();home=f.run_root/'home';(home/'.shed').mkdir();(home/'.shed/config.toml').write_text('schema_version = 1\n"keymap.profile" = "plain"\n"session.restore.on.start" = false\n')
    file=f.run_root/'work/fixture.java';file.write_text(''.join('class Widget%06d { String value = "text"; int count = 42; } // comment\n' % i for i in range(source_lines)))
    jar=out/'baseline.jar' if name=='baseline' else root/'target/shed-2.0.0.jar';env=dict(f.env)
    for k in ['DISPLAY','XAUTHORITY']:
     if k in os.environ:env[k]=os.environ[k]
    cmd=['/usr/lib/jvm/java-21-openjdk/bin/java',f'-XX:StartFlightRecording=filename={out}/edit-paint-long.jfr,settings=profile,maxsize=32m,dumponexit=true','-XX:FlightRecorderOptions=stackdepth=256','-Xms64m','-Xmx512m',f'-Duser.home={home}',f'-Djava.io.tmpdir={f.run_root/"tmp"}',f'-Djava.util.prefs.userRoot={f.run_root/"config/prefs"}','-cp',str(classes)+':'+str(jar),'shed.EditorWorkflowProbe',str(file)]
    sample={'editor':name,'pair':pair,'load_before':os.getloadavg()};started=time.time()*1000;p=subprocess.Popen(cmd,cwd=f.run_root/'work',env=env,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True)
    watchdog=threading.Timer(60,lambda:p.kill() if p.poll() is None else None);watchdog.start();lines=[]
    for line in p.stdout:
     lines.append(line)
     for prefix,key in [('SHED_WINDOW ','window_ms'),('SHED_SOURCE ','source_ready_ms'),('SHED_READY ','startup_ms')]:
      if line.startswith(prefix):sample[key]=float(line.split()[1])-started
     if line.startswith('SHED_READY '):sample['rss_mib']=int(subprocess.check_output(['ps','-o','rss=','-p',str(p.pid)],text=True).strip())/1024
     if line.startswith('SHED_RESULT '):sample.update(json.loads(line[len('SHED_RESULT '):]))
    code=p.wait(timeout=5);watchdog.cancel();assert code==0 and 'edit_paint_ms' in sample,lines
    sample['load_after']=os.getloadavg();assert sample['language_servers']==0;observations.append(sample);(out/f'alternating-{pair}-{name}.log').write_text(''.join(lines));print(name,pair,round(sample['startup_ms']),flush=True)
   finally:
    if watchdog:watchdog.cancel()
    if p and p.poll() is None:p.kill();p.wait()
    f.close()
 report={'runs':observations,'jar_hashes':{'baseline':digest(out/'baseline.jar'),'candidate':digest(root/'target/shed-2.0.0.jar')},'probe_sha256':digest(out/'profile-source/EditorWorkflowProbe.java'),'metrics':{}}
 for name in ['candidate']:
  report['metrics'][name]={}
  for metric in ['window_ms','source_ready_ms','startup_ms','rss_mib','heap_used_mib','edit_paint_ms','edit_cpu_ms','picker_ms']:
   values=[]
   for s in observations:
    if s['editor']==name:values.extend(s[metric] if isinstance(s[metric],list) else [s[metric]])
   values.sort();report['metrics'][name][metric]={'p50':values[math.ceil(len(values)*.5)-1],'p95':values[math.ceil(len(values)*.95)-1],'samples':len(values)}
 (out/('typing-long-profile-'+str(source_lines)+'.json')).write_text(json.dumps(report,indent=2)+'\n')
finally:compile_fixture.close()
