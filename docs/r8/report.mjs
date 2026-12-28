import {readFileSync} from 'node:fs'
import {join} from 'node:path'
const root=process.argv[2]||'backend/target'
const read=file=>readFileSync(join(root,file),'utf8').trim()
const db=JSON.parse(read('r8-db.json'))
let first=0, automatic=0, final=0, manual=0
console.log('|项目/节|任务号|队列轮数|总稿数|手动|排队 ms|处理 ms|快照|来源数|最后状态|拒绝阶段与次数|')
console.log('|---|---|---|---|---|---|---|---|---|---|---|')
for(let n=0;n<5;n++){
 const log=read('r8-'+n+'.jsonl').split('\n').map(line=>JSON.parse(line))
 const day=log.find(row=>row[1]==='day')
 if(!day){console.error(n,log.at(-1)[1]);process.exitCode=1;continue}
 let index=0
 for(const [uid] of day[4]){
  const row=db.find(r=>r.unitId===uid)
  if(!row){console.error(n,uid,'missing job');process.exitCode=1;continue}
  const steps=JSON.parse(row.diagnostics)
  const queue=steps.filter(s=>s.stage==="QUEUE").reduce((sum,s)=>sum+s.ms,0)
  const total=steps.filter(s=>s.stage!=="QUEUE").reduce((sum,s)=>sum+s.ms,0)
  const drafts=steps.filter(s=>s.stage==='AUTHOR').length
  const reasons={}
  for(const s of steps.filter(s=>s.code!=='OK')){
   const key=s.stage+'/'+s.code
   reasons[key]=(reasons[key]||0)+1
  }
  const blocks=log.find(e=>e[1]==='unit'&&e[2]===uid)?.[3]||[]
  const sources=new Set(blocks.map(b=>b.body?.materialId).filter(Boolean)).size
  const tasks=blocks.filter(b=>b.type==='practice')
  const ok=row.state==='READY'&&row.snapshots===1&&tasks.length===1&&sources===2&&day[3]===45&&day[4].length===2
  const retries=Number(row.retries||0)
  if(ok)final++
  else process.exitCode=1
  if(ok&&retries===0)automatic++
  if(ok&&row.attempts===1&&drafts===1)first++
  manual+=retries
  console.log('|'+[n+'/'+(++index),row.id,row.attempts,drafts,retries,queue,total,row.snapshots,sources,row.state,Object.entries(reasons).map(([k,v])=>k+'×'+v).join('，')||'无'].join('|')+'|')
 }
}
console.log('\n首稿 '+first+'/10，含自动改写 '+automatic+'/10，主动重试 '+manual+' 次，最终满足正文与双来源断言 '+final+'/10。')
