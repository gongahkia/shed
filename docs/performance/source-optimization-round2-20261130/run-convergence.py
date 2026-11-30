from pathlib import Path
import sys,subprocess,json,os
root=Path('/home/gongahkia/coding/projects/shed');sys.dont_write_bytecode=True;sys.path.insert(0,str(root/'scripts'))
from native_fixture import Fixture
out=Path(__file__).resolve().parent;runs=[]
for pair in range(2):
 for label in (['candidate','baseline'] if pair==0 else ['baseline','candidate']):
  f=Fixture()
  try:
   f.validate();jar=root/'target/shed-2.0.0.jar' if label=='candidate' else out/'baseline.jar';cmd=['/usr/lib/jvm/java-21-openjdk/bin/java','-Xmx1g','-Djava.awt.headless=true',f'-Duser.home={f.env["HOME"]}',f'-Djava.io.tmpdir={f.env["TMPDIR"]}','-cp',str(jar),'shed.EditorResponsivenessBenchmark','--samples=25'];load=os.getloadavg()
   r=subprocess.run(cmd,env=f.env,text=True,capture_output=True,timeout=120);runs.append(dict(editor=label,pair=pair,exit=r.returncode,stdout=r.stdout,stderr=r.stderr,load=load));print(label,pair,r.returncode,flush=True)
  finally:f.close()
(out/'convergence-recheck.json').write_text(json.dumps(runs,indent=2)+'\n')
