from pathlib import Path
import subprocess,sys,json
root=Path('/home/gongahkia/coding/projects/shed');sys.path.insert(0,str(root/'scripts'));sys.dont_write_bytecode=True
from native_fixture import Fixture
out=Path(__file__).resolve().parent;f=Fixture();report={}
try:
 f.validate();(f.run_root/'home/.shed').mkdir();(f.run_root/'home/.shed/config.toml').write_text('schema_version = 1\n"keymap.profile" = "plain"\n"session.restore.on.start" = false\n')
 classes=f.run_root/'classes';classes.mkdir();subprocess.run(['/usr/lib/jvm/java-21-openjdk/bin/javac','-cp',str(root/'target/shed-2.0.0.jar'),'-d',str(classes),str(root/'src/benchmark/java/shed/CodeViewportQualification.java')],check=True,env=f.env)
 fixture=f.run_root/'work/fixture.java';fixture.write_text('class Widget { int value = 42; String text = \"text\"; } // comment\n'*150000)
 cmd=['/usr/bin/xvfb-run','-a','-s','-screen 0 1440x900x24 -dpi 96 -nolisten tcp','/usr/lib/jvm/java-21-openjdk/bin/java','-Xms64m','-Xmx512m',f'-Duser.home={f.env["HOME"]}',f'-Djava.io.tmpdir={f.env["TMPDIR"]}',f'-Djava.util.prefs.userRoot={f.run_root/"config/prefs"}','-cp',str(classes)+':'+str(root/'target/shed-2.0.0.jar'),'shed.CodeViewportQualification',str(fixture)]
 r=subprocess.run(cmd,cwd=f.run_root/'work',env=f.env,text=True,capture_output=True,timeout=90);report.update(exit=0 if r.returncode==0 and "CODE_VIEWPORT_PASS" in r.stdout else 1,stdout=r.stdout,stderr=r.stderr);print(json.dumps(report,indent=2))
finally:
 f.close();report['fixture_removed']=not f.root.exists();(out/'code-viewport.json').write_text(json.dumps(report,indent=2)+'\n')
