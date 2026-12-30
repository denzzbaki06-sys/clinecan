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
