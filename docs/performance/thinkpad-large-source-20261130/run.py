from pathlib import Path
import sys,subprocess,json
root=Path('/home/gongahkia/coding/projects/shed');sys.dont_write_bytecode=True;sys.path.insert(0,str(root/'scripts'))
from native_fixture import Fixture,digest
out=Path(__file__).resolve().parent;f=Fixture();report={}
try:
 f.validate();classes=f.run_root/'classes';classes.mkdir();jdk=Path('/usr/lib/jvm/java-21-openjdk');candidate=root/'target/shed-2.0.0.jar'
 subprocess.run([str(jdk/'bin/javac'),'-cp',str(candidate),'-d',str(classes),str(root/'src/benchmark/java/shed/LargeSourcePerformanceProbe.java')],env=f.env,check=True)
 for name,jar in [('baseline',out/'baseline.jar'),('candidate',candidate)]:
  common=[str(jdk/'bin/java'),'-Xmx1g','-Djava.awt.headless=true',f'-Duser.home={f.env["HOME"]}',f'-Djava.io.tmpdir={f.env["TMPDIR"]}',f'-Djava.util.prefs.userRoot={f.run_root/"config/prefs"}']
  for label,command in [('sources',['-cp',str(classes)+':'+str(jar),'shed.LargeSourcePerformanceProbe',str(f.run_root/'work')]),('responsiveness',['-cp',str(jar),'shed.EditorResponsivenessBenchmark','--samples=25'])]:
   r=subprocess.run(common+command,env=f.env,cwd=f.run_root/'work',text=True,capture_output=True,timeout=180)
   report[name+'-'+label]={'exit':r.returncode,'stdout':r.stdout,'stderr':r.stderr,'jar_sha256':digest(jar)};print(name,label,r.returncode,flush=True)
finally:
 f.close();report['fixture_removed']=not f.root.exists();(out/'report.json').write_text(json.dumps(report,indent=2)+'\n')
