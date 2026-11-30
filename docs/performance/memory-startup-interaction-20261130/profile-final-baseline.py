from pathlib import Path
import sys,subprocess,json,os,signal
root=Path.cwd();sys.path.insert(0,str(root/'scripts'));sys.dont_write_bytecode=True
from native_fixture import Fixture
out=root/'target/memory-startup-interaction';f=Fixture();p=None
try:
 f.validate();classes=f.run_root/'classes';classes.mkdir();jdk=Path('/usr/lib/jvm/java-21-openjdk');jar=out/'baseline.jar';home=f.run_root/'home';(home/'.shed').mkdir();(home/'.shed/config.toml').write_text('schema_version = 1\n"keymap.profile" = "plain"\n"session.restore.on.start" = false\n')
 subprocess.run([str(jdk/'bin/javac'),'-cp',str(jar),'-d',str(classes),str(out/'RetentionProbe.java')],check=True,env=f.env)
 file=f.run_root/'work/fixture.java';file.write_text('class Widget { String value = "text"; int count = 42; } // comment\n'*150000)
 cmd=['/usr/bin/xvfb-run','-a','-s','-screen 0 1440x900x24 -dpi 96 -nolisten tcp',str(jdk/'bin/java'),'-Xms64m','-Xmx512m','--add-opens=java.base/java.lang=ALL-UNNAMED','-XX:NativeMemoryTracking=summary',f'-XX:StartFlightRecording=filename={out}/final-baseline-startup.jfr,settings=profile,maxsize=32m,dumponexit=true','-Dshed.startup.profile=true',f'-Duser.home={home}',f'-Djava.io.tmpdir={f.run_root/"tmp"}',f'-Djava.util.prefs.userRoot={f.run_root/"config/prefs"}','-cp',str(classes)+':'+str(jar),'shed.RetentionProbe',str(file)]
 p=subprocess.Popen(cmd,env=f.env,cwd=f.run_root/'work',stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,start_new_session=True);lines=[]
 for line in p.stdout:
  lines.append(line)
  if line.startswith('RETENTION_READY '):break
 else:raise RuntimeError('no profile readiness: '+''.join(lines)[-1500:])
 report=json.loads(lines[-1][len('RETENTION_READY '):]);pid=report['pid'];assert Path(f'/proc/{pid}/exe').resolve()==(jdk/'bin/java').resolve()
 report['smaps_rollup']=Path(f'/proc/{pid}/smaps_rollup').read_text()
 for name,args in [('histogram',['GC.class_histogram']),('native-memory',['VM.native_memory','summary'])]:
  r=subprocess.run([str(jdk/'bin/jcmd'),str(pid),*args],env=f.env,text=True,capture_output=True,timeout=60);assert r.returncode==0;rpath=out/f'final-baseline-{name}.txt';rpath.write_text(r.stdout)
 rest,_=p.communicate('x\n',timeout=60);lines.append(rest);assert p.returncode==0
 (out/'final-baseline-profile.log').write_text(''.join(lines));(out/'final-baseline-retention.json').write_text(json.dumps(report,indent=2)+'\n');print(json.dumps({k:v for k,v in report.items() if k not in ['perf','smaps_rollup']},indent=2))
finally:
 if p and p.poll() is None:os.killpg(p.pid,signal.SIGKILL);p.wait()
 f.close()
