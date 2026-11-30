from pathlib import Path
import subprocess,json,collections
p=Path('target/memory-startup-interaction');result={}
for label in ['final-baseline','candidate']:
 text=subprocess.check_output(['/usr/lib/jvm/java-21-openjdk/bin/jfr','print','--json','--stack-depth','256','--events','jdk.ExecutionSample,jdk.NativeMethodSample',str(p/(label+'-startup.jfr'))],text=True)
 events=json.loads(text)['recording']['events'];counter=collections.Counter();truncated=0
 for e in events:
  v=e['values'];stack=v.get('stackTrace') or {};frames=stack.get('frames') or []
  names=[f['method']['type']['name'].replace('/','.')+'.'+f['method']['name'] for f in frames]
  if 'shed.Texteditor.<init>' not in names:continue
  if stack.get('truncated'):truncated+=1
  counter[(v['sampledThread']['javaName'],tuple(names))]+=1
 result[label]=dict(boundary='Sampled stacks containing Texteditor constructor only; not CPU-time percentages or total startup attribution',total_recorded_samples=len(events),constructor_samples=sum(counter.values()),truncated_constructor_stacks=truncated,stacks=[dict(count=n,thread=t,frames=list(frames)) for (t,frames),n in counter.most_common()])
(p/'startup-stack-summary.json').write_text(json.dumps(result,indent=2)+'\n')
for label,r in result.items():
 print(label,r['constructor_samples'],'constructor samples, truncated',r['truncated_constructor_stacks'])
 for s in r['stacks'][:5]:print(s['count'],s['frames'][:5])
