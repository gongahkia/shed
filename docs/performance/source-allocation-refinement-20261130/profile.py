from pathlib import Path
import sys,subprocess,json
root=Path.cwd();sys.path.insert(0,str(root/'scripts'));sys.dont_write_bytecode=True
from native_fixture import Fixture
out=root/'target/optimization-round3';f=Fixture()
try:
 f.validate();classes=f.run_root/'classes';classes.mkdir();jdk=Path('/usr/lib/jvm/java-21-openjdk')
 subprocess.run([str(jdk/'bin/javac'),'-cp',str(out/'baseline.jar'),'-d',str(classes),str(out/'ColdLexerProbe.java')],check=True,env=f.env)
 cmd=[str(jdk/'bin/java'),'-Xms64m','-Xmx512m','-Djava.awt.headless=true',f'-Duser.home={f.env["HOME"]}',f'-Djava.io.tmpdir={f.env["TMPDIR"]}',f'-XX:StartFlightRecording=filename={out}/cold.jfr,settings=profile,maxsize=32m,dumponexit=true','-cp',str(classes)+':'+str(out/'baseline.jar'),'shed.ColdLexerProbe']
 r=subprocess.run(cmd,env=f.env,cwd=f.run_root/'work',capture_output=True,text=True,timeout=120);(out/'profile.log').write_text(r.stdout+r.stderr);assert r.returncode==0
finally:f.close()
