from pathlib import Path
import subprocess,sys,json,os,time,math,threading
root=Path('/home/gongahkia/coding/projects/shed');sys.path.insert(0,str(root/'scripts'));sys.dont_write_bytecode=True
from native_fixture import Fixture
out=Path(__file__).resolve().parent;samples=[]
for i in range(10):
 f=Fixture()
 try:
  f.validate();source=''.join(f'line {j:06d} alpha beta gamma delta epsilon zeta eta theta iota kappa\n' for j in range(20000));file=f.run_root/'work/fixture.txt';file.write_text(source);assert source.count(chr(10))==20000
  lua=f.run_root/'work/probe.lua';lua.write_text('''local before=vim.api.nvim_buf_get_lines(0,0,1,false)[1];assert(vim.api.nvim_buf_line_count(0)==20000,tostring(vim.api.nvim_buf_line_count(0)));assert(before=="line 000000 alpha beta gamma delta epsilon zeta eta theta iota kappa",before);io.stdout:write("BUFFER_READY\\n");io.stdout:flush();vim.wait(1000);vim.cmd("qa!")''')
  cmd=['/usr/bin/nvim','--clean','--headless','-i','NONE',str(file),'-c','lua dofile('+json.dumps(str(lua))+')']
  start=time.monotonic();p=subprocess.Popen(cmd,cwd=f.run_root/'work',env=f.env,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True)
  watchdog=threading.Timer(10,lambda:p.kill() if p.poll() is None else None);watchdog.start()
  lines=[];ready=None
  for line in p.stdout:
   lines.append(line)
   if 'BUFFER_READY' in line:
    ready=(time.monotonic()-start)*1000;rss=int(subprocess.check_output(['ps','-o','rss=','-p',str(p.pid)],text=True).strip())/1024
  code=p.wait(timeout=5);watchdog.cancel();assert code==0 and ready is not None,(code,ready,lines)
  samples.append({'headless_buffer_ready_ms':ready,'rss_mib':rss,'load':os.getloadavg()});print(i,ready,flush=True)
 finally:f.close()
report={'version':subprocess.check_output(['/usr/bin/nvim','--version'],text=True).splitlines()[0],'method':'Clean headless file load, buffer content verified; no GUI, drawing, plugins or LSP; not comparable to source-paint startup','samples':samples,'metrics':{}}
for k in ['headless_buffer_ready_ms','rss_mib']:
 v=sorted(s[k] for s in samples);report['metrics'][k]={'median':v[math.ceil(len(v)*.5)-1],'p95':v[-1]}
(out/'nvim.json').write_text(json.dumps(report,indent=2)+'\n')
