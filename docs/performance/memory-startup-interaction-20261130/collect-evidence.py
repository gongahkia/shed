from pathlib import Path
import json, shutil, gzip, hashlib, statistics, math, re, subprocess, zipfile
root=Path.cwd();src=root/'target/memory-startup-interaction';out=root/'docs/performance/memory-startup-interaction-20261130';out.mkdir(parents=True,exist_ok=True)
def digest(p):return hashlib.sha256(p.read_bytes()).hexdigest()
def copy(name,target=None):
 p=out/(target or name);p.parent.mkdir(parents=True,exist_ok=True)
 if (target is None and (name.endswith('-native-memory.txt') or name.endswith('-profile.log'))) or (target is not None and target.startswith('calibration/') and target.endswith('.json')):
  with gzip.open(str(p)+'.gz','wb') as stream:stream.write((src/name).read_bytes())
 else:shutil.copy2(src/name,p)
def load(name):return json.loads((src/name).read_text())
summary={}
model=load('models/report.json');assert model['exit']==0 and model['fixture_removed']
ops=sorted({s['operation'] for run in model['runs'] for s in run['result']['samples']})
summary['models']={}
for op in ops:
 summary['models'][op]={}
 for label in ['baseline','candidate']:
  rows=[s for run in model['runs'] if run['editor']==label for s in run['result']['samples'] if s['operation']==op]
  ms=sorted(s['ms'] for s in rows);result=dict(samples=len(ms),median_ms=statistics.median(ms),p95_ms=ms[math.ceil(len(ms)*.95)-1])
  for metric in ['allocated_bytes','retained_heap_delta']:
   values=[s[metric] for s in rows if metric in s]
   if values:result[metric+'_median']=statistics.median(values)
  summary['models'][op][label]=result
summary['startup']={};summary['typing']={};summary['input']={}
for size in [15000,150000]:
 r=load(f'startup-{size}/report.json');assert r['exit']==0 and len(r['runs'])==20 and not r['errors'];summary['startup'][str(size)]=r['metrics'];copy(f'startup-{size}/report.json')
 r=load(f'typing-{size}.json');assert len(r['runs'])==12;summary['typing'][str(size)]=r['metrics'];copy(f'typing-{size}.json')
 for label in ['baseline','candidate']:
  assert r['metrics'][label]['edit_paint_ms']['samples']==150
  if label=='candidate':assert r['metrics'][label]['edit_paint_ms']['p95']<16
 for lang in ['text','java']:
  if lang=='java' and size==150000:
   summary['input']['java-150000']={'status':'UNQUALIFIED','reason':'Sublime clipboard source verification failed in two attempts; no comparison timing published'}
   continue
  name=f'input-qualified2-{lang}-{size}' if size==150000 else f'input-qualified-{lang}-{size}';r=load(f'{name}/report.json');assert r['exit']==0 and len(r['runs'])==9 and not r['errors'];assert all(x['clipboard_source_verified'] and 3<=x['input_box'][2]-x['input_box'][0]<=31 for x in r['runs']);expected_runner=root/'scripts/benchmark-editor-interaction.py';assert r['runner_sha256']==digest(expected_runner);summary['input'][f'{lang}-{size}']=r['metrics'];copy(f'{name}/report.json')
summary['ownership']={k:load(v) for k,v in [('baseline','final-baseline-retention.json'),('candidate','candidate-retention.json')]}
summary['lifecycle']=load('lifecycle-retention.json')
for name in ['RetentionProbe.java','RetentionLifecycleProbe.java','profile-final-baseline.py','profile-candidate.py','profile-lifecycle.py','run-typing.py','train-cds.py','verify-cds.py','qualify.sh','qualify-input.sh','qualify-input-remaining.sh','qualify-input-final.sh','lifecycle-bare-buffer.json','startup-stack-summary.json','export-profile.py','debug-sublime-input.py','interrupted-matrix.json','harness-interval-equivalence.json','interaction-runner-qualified-v1.py','interaction-runner-recopy-rejected.py','models/report.json','candidate-retention.json','final-baseline-retention.json','candidate-histogram.txt','final-baseline-histogram.txt','candidate-native-memory.txt','final-baseline-native-memory.txt','candidate-profile.log','final-baseline-profile.log','lifecycle-retention.json','cds-automatic-guard.json']:
 copy(name)
for pilot in ['interaction-pilot','interaction-pilot2','interaction-pilot3','interaction-pilot4','interaction-pilot5','interaction-pilot6','interaction-pilot7','interaction-pilot8','input-text-15000','input-text-150000','input-final-text-150000','input-final2-text-150000','input-final3-text-150000','input-final-text-15000','input-final4-text-150000','input-final-java-15000','interaction-java-pilot','interaction-java-pilot2','interaction-java-pilot3','interaction-java-pilot4','interaction-java-pilot5','input-qualified-java-150000']:
 copy(f'{pilot}/report.json',f'calibration/{pilot}.json')
 if (src/(pilot+'.log')).exists():copy(pilot+'.log',f'calibration/{pilot}.log')
copy('interaction-pilot6/0-baseline-save-failure.json','calibration/baseline-save-conflict.json')
copy('interaction-pilot6/0-baseline-save-failure.png','calibration/baseline-save-conflict.png')
copy('input-qualified-text-150000.log','calibration/interrupted-matrix.log')
copy('sublime-input-debug/result.json','calibration/sublime-input-debug.json')
copy('input-text-150000/2-baseline-failed.png','calibration/caret-joined-marker.png')
for name in ['baseline','candidate','sublime']:
 copy(f'input-qualified-java-15000/2-{name}-final.png',f'captures/{name}-java-small.png')
for attempt,folder in [(1,'input-qualified-java-150000'),(2,'input-qualified2-java-150000')]:
 for name in ['report.json','0-sublime-clipboard-error.txt','0-sublime-failure-screen.png']:
  copy(f'{folder}/{name}',f'unqualified-java-large/attempt-{attempt}-{name}')
 copy(folder+'.log',f'unqualified-java-large/attempt-{attempt}.log')
(out/'visual-runner-measured.py').write_bytes(subprocess.check_output(['git','show','3c23eeba3:scripts/benchmark-editor-visual.py']))
for filename in ['shed-memory-startup-final-full.json','shed-memory-startup-focused.json']:
 with gzip.open(out/(filename+'.gz'),'wb') as f:f.write((Path('/tmp')/filename).read_bytes())
with zipfile.ZipFile(root/'target/shed-2.0.0.jar') as z:
 assert all(z.read(n)==(root/'target/classes'/n).read_bytes() for n in z.namelist() if n.endswith('.class') and any(n.startswith('shed/'+prefix) for prefix in ['VersionedTextSnapshot','FontFamilyCatalog','LspController']))
metadata=dict(baseline_product_commit='a92171128',baseline_preserved_from_commit='79dc6206f',candidate_product_commit='3c23eeba3',machine='ThinkPad i7-1355U, Omarchy Linux x86-64',java='21.0.13+9',sublime='4215',jar_hashes={label:digest(p) for label,p in [('baseline',src/'baseline.jar'),('candidate',root/'target/shed-2.0.0.jar')]},verification=dict(total=799,passed=792,skipped=7,failures=0,errors=0,build='PASS',packaged_changed_class_identity='PASS',python_detector_tests=7),boundary='Private Xvfb and disposable reviewed fixtures; no personal desktop/config changes. Not OS process confinement or physical input/display latency.',platform_scope='ThinkPad Linux only; macOS deliberately excluded by user, Windows not rerun',recipes='Experimental wrappers use explicit local paths; copy beside a preserved baseline JAR in target and review before reuse. No executable, JAR, JSA or JFR artifacts committed.',harness_cleanup='ProcessLookupError from a disappearing process during /proc ownership scan is now ignored; fixture cleanup runs even on retirement failure. The interrupted workload was rerun. Sampling logic unchanged; three matched workloads completed; large Java remained unqualified after two clipboard failures. A re-copy prototype changed only clipboard setup and did not resolve it; prototype rejected and qualified runner restored.', lifecycle_boundary='The initial bare FileBuffer probe omitted the editor incremental snapshot callback; superseded by a corrected listener-driven probe. Both raw results retained.', failed_calibration='Tall OCR marker bounding box included adjacent row via caret; rejected, constrained and rerun. Scores from original attempts excluded.',baseline_save_conflict='Save-based calibration exposed baseline self-save/external replacement dialog; guard unchanged. Final input workload has no saves and checks clipboard source restoration. Lifecycle save probe uses FileBuffer without a desktop watcher.',input_qualification={'qualified':['text-15000','text-150000','java-15000'],'unqualified':['java-150000'],'timed_launches':27,'timed_observations':648},hashes={})
for p in sorted(out.rglob('*')):
 if p.is_file() and p.name!='metadata.json':metadata['hashes'][str(p.relative_to(out))]=digest(p)
(out/'summary.json').write_text(json.dumps(summary,indent=2)+'\n');metadata['hashes']['summary.json']=digest(out/'summary.json');(out/'metadata.json').write_text(json.dumps(metadata,indent=2)+'\n')
print('Evidence verified:',out)
