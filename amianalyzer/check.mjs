import {readFileSync} from 'node:fs';
import assert from 'node:assert/strict';
const script=readFileSync(new URL('./index.html',import.meta.url),'utf8').split('<script>')[1].split('</script>')[0];
const {loadTar,channels,raw,temp,groupFor,ordinate}=Function(script.split('// UI')[0]+';return {loadTar,channels,raw,temp,groupFor,ordinate}')();
let c=channels();
raw(c,'UTC 1000000000 593 0D 01 30 B0 04 10 00 00');
assert.equal(c.low.v[0],2.69);assert.equal(c.lo.v[0],12);assert.equal(c.high.v[0],3);
assert.equal(c.low.t[0],1);assert.equal(temp(5997.5),4);assert.ok(Number.isNaN(temp(6000)));
await assert.rejects(loadTar(new Blob(['bad'])));
for(const name of process.argv.slice(2)){
 const {C,end,km,segments}=await loadTar(new Blob([readFileSync(name)]));
 console.log(segments,Object.keys(C).length,end,km,C.low?.v.length,C.low?.v.reduce((a,b)=>Math.min(a,b)),C.net_Wh?.v.at(-1));
}
import {gzipSync} from 'node:zlib';
function entry(name,s){
 const data=gzipSync(s),h=Buffer.alloc(512);
 h.write(name);h.write(data.length.toString(8).padStart(11,'0'),124);
 h.fill(32,148,156);h.write('0',156);h.write(h.reduce((a,b)=>a+b).toString(8).padStart(6,'0')+'\0 ',148);
 return [h,data,Buffer.alloc((512-data.length%512)%512)]
}
const s1=entry('000000.log.gz',[
 'UTC 1000000000 581 00 00 00 00 64 00 00 00',
 'UTC 1100000000 580 18 FC 94 11 00 32 00 00',
 'UTC 1200000000 593 1F 01 30 C4 04 50 20 00',
 'UTC 1300000000 5C0 00 00 00 70 00 80 00 00'
].join('\n'));
const s2=entry('000001.log.gz','UTC 2000000000 581 00 00 00 00 65 00 00 12');
const csv=entry('000000.csv.gz','elapsed_s,net_Wh\n1.2,0.42\n');
const {C,km}=await loadTar(new Blob([...s2,...csv,...s1,Buffer.alloc(1024)]));
assert.equal(km,0.1);assert.deepEqual(C.dist.km,[0,0.1]);
assert.equal(C.net_Wh.v[0],.42);assert.equal(C.power.v[0],4.5);
assert.equal(C.delta.v[0].toFixed(1),'180.0');assert.equal(C.hi.v[0],5);
assert.equal(C.g1.v[0],3.75);assert.equal(C.g2.v[0],3.75);
await assert.rejects(loadTar(new Blob([...s1,...s1])));
await assert.rejects(loadTar(new Blob([s1[0]])));


raw(c,'UTC 1000000000 591 32 00 08 01 00 00 00 00');
const sel=new Set(['amp','ccl','dcl']);
for(const id of sel)assert.equal(groupFor(c[id],sel),'Courant');
assert.equal(groupFor(c.ccl,new Set(['ccl'])),'Limites brutes');
assert.equal(ordinate({combined:true},c.ccl,0),-50);
assert.equal(ordinate({combined:true},c.dcl,0),264);
assert.equal(ordinate({combined:false},c.ccl,0),50);
assert.equal(c.ccl.v[0],50);
console.log('OK');
