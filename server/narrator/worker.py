import sys,os,time,json,base64,traceback
start=time.perf_counter()
out=sys.stdout.buffer
sys.stdout=sys.stderr
os.environ.update(HF_HUB_OFFLINE='1',TRANSFORMERS_OFFLINE='1',TOKENIZERS_PARALLELISM='false')
import torch,numpy as np
from faster_qwen3_tts import FasterQwen3TTS
torch.set_num_threads(4)
torch.manual_seed(38)
model=FasterQwen3TTS.from_pretrained('model',device='cuda',dtype=torch.bfloat16,attn_implementation='sdpa')
torch.cuda.synchronize()
load=time.perf_counter()-start
for line in sys.stdin.buffer:
 try:
  req=json.loads(line)
  t=time.perf_counter()
  torch.cuda.reset_peak_memory_stats()
  with torch.inference_mode():
   wav,sr=model.generate_custom_voice(text=req['text'],language='Spanish',speaker=req['speaker'],instruct=req['style'],max_new_tokens=min(1000,60+len(req['text'])*2),do_sample=True)
  torch.cuda.synchronize()
  a=np.asarray(wav[0],dtype=np.float32).reshape(-1)
  assert sr==24000 and np.isfinite(a).all() and np.std(a)>0.0001
  data=dict(load=load,seconds=time.perf_counter()-t,duration=len(a)/sr,peak=torch.cuda.max_memory_allocated()/2**20,pcm=base64.b64encode((a.clip(-1,1)*32767).astype('<i2').tobytes()).decode())
  load=0
 except Exception:
  traceback.print_exc()
  data={'error':True}
 out.write(json.dumps(data).encode()+b'\n');out.flush()
