import {test} from "node:test";
import assert from "node:assert/strict";
import {revise,compare,themes,raster} from "../src/saas/builder.ts";

const base=[{path:"index.html",content:"<main><h1>Demo</h1></main>"},{path:"style.css",content:""}];
test("instructions preserve previous edits and escape source",()=>{
  const changed=revise(revise(base,"title: <script>{code}"),"add contact");
  assert.match(changed[0].content,/&lt;script&gt;&#123;code&#125;/);
  assert.match(changed[0].content,/mailto:/);
  assert.equal(base[0].content,"<main><h1>Demo</h1></main>");
  assert.equal(Object.keys(themes).length,9);
});
test("compare additions, removal and style",()=>{
  const next=revise(base,"mavi").slice(1);
  assert.match(compare(base,next),/− index.html/);
  assert.match(compare(next,base),/\+ index.html/);
  assert.match(compare(base,next),/#315ba3/);
});
test("reject fake and oversized references before decode",async()=>{
  for(const file of [new File(["<svg>".repeat(20)],"fake.png",{type:"image/png"}),
    new File([new Uint8Array(1048577)],"big.png",{type:"image/png"})]){
    await assert.rejects(raster(file),e=>e.constructor===Error);
  }
});

import {move,plan} from "../src/saas/builder.ts";
test("review multi-file changes without mutating input or losing history",()=>{
  const candidate=plan(base,"title: Sunrise and blue background",[]);
  assert.match(candidate[0].content,/Sunrise/);
  assert.match(candidate[1].content,/#315ba3/);
  assert.equal(base[1].content,"");
  assert.match(plan(base,"repeat",["💬 add contact"])[0].content,/mailto/);
  assert.throws(()=>plan(base,"a;b;c;d;e;f;g",[]));
});
test("move a subtree without overwriting siblings",()=>{
  const files=[{path:"src/a",content:"ok"},{path:"b",content:"B"}];
  assert.equal(move(files,"src","lib")[0].path,"lib/a");
  assert.throws(()=>move(files,"src/a","b"));
});

import {checkCandidate} from "../src/saas/review.ts";
import {transform} from "sucrase";
test("one bounded local repair never mutates the original",()=>{
  const parse=file=>transform(file.content,{transforms:["typescript","jsx"]});
  const broken={path:"app.js",content:"function go(){"};
  const result=checkCandidate([broken],parse);
  assert.equal(result.repaired,"app.js");
  assert.equal(result.checked[0].content,"function go(){}");
  assert.equal(broken.content,"function go(){");
  assert.throws(()=>checkCandidate([broken,{...broken,path:"more.js"}],parse));
  assert.throws(()=>checkCandidate([{path:"app.js",content:"const = ;"}],parse));
});
