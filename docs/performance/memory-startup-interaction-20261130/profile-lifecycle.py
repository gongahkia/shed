from pathlib import Path
import sys,subprocess,json
root=Path.cwd();sys.path.insert(0,str(root/'scripts'));sys.dont_write_bytecode=True
from native_fixture import Fixture
out=root/'target/memory-startup-interaction';rows={}
for label,jar in [('baseline',out/'baseline.jar'),('candidate',root/'target/shed-2.0.0.jar')]:
 f=Fixture()
 try:
  f.validate();classes=f.run_root/'classes';classes.mkdir();jdk=Path('/usr/lib/jvm/java-21-openjdk');source=f.run_root/'work/fixture.java';source.write_text('class Widget { int value = 42; }\n'*300000)
  subprocess.run([str(jdk/'bin/javac'),'-cp',str(jar),'-d',str(classes),str(out/'RetentionLifecycleProbe.java')],check=True,env=f.env)
  r=subprocess.run([str(jdk/'bin/java'),'-Xmx512m','-Djava.awt.headless=true','--add-opens=java.base/java.lang=ALL-UNNAMED',f'-Duser.home={f.env["HOME"]}',f'-Djava.io.tmpdir={f.env["TMPDIR"]}','-cp',str(classes)+':'+str(jar),'shed.RetentionLifecycleProbe',str(source)],env=f.env,cwd=f.run_root/'work',text=True,capture_output=True,timeout=90);assert r.returncode==0,r.stderr;rows[label]=json.loads(r.stdout)
 finally:f.close()
(out/'lifecycle-retention.json').write_text(json.dumps(rows,indent=2)+'\n');print(json.dumps(rows,indent=2))
