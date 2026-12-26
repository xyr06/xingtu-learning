import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
const read=name=>readFileSync(new URL(name,import.meta.url),'utf8').trim()
const rows=name=>read(name).split(/\r?\n/).map(line=>JSON.parse(line))
const get=name=>JSON.parse(read('r4-'+name+'.json')).data
const pending=get('pending'),graded=get('regraded'),blocked=get('exhausted')
assert.deepEqual([pending.practiceRevision,graded.practiceRevision,blocked.practiceRevision],[2,3,4])
for(const r of [pending,blocked]){
  assert.equal(r.gradingStatus,'REVIEW_PENDING')
  assert.equal(r.result,undefined)
  assert.deepEqual(r.answers,graded.answers)
  assert.equal(r.canRetry,r.reviewAttempts<3)
}
assert.equal(graded.result.score,50)
for(const f of ['live1','live2']){
  const events=rows(f+'.jsonl')
  const get=label=>events.find(x=>x.label===label).data
  for(const [name,score] of Object.entries({guided:0,daily:100,accounting0:100,accounting1:50,accounting2:0,python0:100,python1:50,python2:0})){
    const attempts=events.filter(e=>e.label.startsWith(name+'-'))
    assert.ok(attempts.length>0&&attempts.length<=3)
    attempts.forEach(({label,data},i)=>{
      assert.equal(label,name+'-'+i)
      assert.deepEqual(data.answers,attempts[0].data.answers)
      if(i<attempts.length-1){assert.equal(data.gradingStatus,'REVIEW_PENDING');assert.equal(data.evidenceRows,0)}
      else {assert.equal(data.result.score,score);assert.equal(data.evidenceRows,data.answers.length)}
    })
  }
  assert.ok(get('accountingAudit0').issue&&get('accountingAudit1').issue)
  assert.equal(get('accountingAudit2').issue,null)
  assert.equal(get('appeal').result.score,100)
  assert.equal(get('corrected').records.length,0)
  assert.ok(get('dayAudit').issue)
  console.log(f,'deferred appeals',events.filter(x=>x.label==='appeal-deferred').length)
}
for(const row of rows('long.mjs.jsonl').filter(x=>x[0]==='plan')){
 const days=row[3].days
 assert.equal(new Set(days.map(x=>x.title)).size,days.length)
 for(const d of days)assert.equal(d.units.reduce((s,u)=>s+u.minutes,0)+d.reviewMinutes+d.assessment.minutes,d.minutesPlanned)
 console.log(days.length,days.reduce((s,d)=>s+d.minutesPlanned,0))
}
console.log('R4 evidence verified')
