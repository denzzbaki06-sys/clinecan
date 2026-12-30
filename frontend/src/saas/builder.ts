import type { GeneratedFile } from "../types/agent";

export const themes = {
  shop:"E-ticaret", portfolio:"Portföy", admin:"Yönetim paneli", booking:"Rezervasyon",
  saas:"SaaS", tasks:"Görev yönetimi", blog:"Blog", finance:"Finans takibi", company:"Kurumsal",
};

export function revise(files: GeneratedFile[], request: string, image?: string) {
  const react = files.some(f=>f.path==="src/App.tsx");
  const path = react ? "src/App.tsx" : "index.html";
  const css = react ? "src/App.css" : "style.css";
  const result = files.slice();
  function modify(name:string, edit:(text:string)=>string) {
    const i = result.findIndex(f=>f.path===name);
    if (i<0) throw Error();
    const content = edit(result[i].content);
    if (content===result[i].content || content.length>250000) throw Error();
    result[i]={path:name,content};
  }
  const cmd=request.toLowerCase();
  const color=cmd.match(/#[a-f0-9]{6}\b/)?.[0] ??
    (/mavi|blue/.test(cmd)?"#315ba3":/yeşil|green/.test(cmd)?"#157557":/koyu|dark/.test(cmd)?"#20252d":"");
  const label=request.replace(/^(başlık|title|ekle|add|section|bölüm)\s*:?\s*/i,"")
    .replaceAll("&","&amp;").replaceAll("<","&lt;").replaceAll(">","&gt;").replaceAll("{","&#123;").replaceAll("}","&#125;");
  if (color && !image) {
    const luminance=[1,3,5].reduce((sum,i,k)=>sum+parseInt(color.slice(i,i+2),16)*[.299,.587,.114][k],0);
    const ink=luminance>145?"#20252d":"white";
    const layout=cmd.endsWith(" layout")?
      "main{max-width:68rem;margin:auto;padding:5vw}main>section{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(14rem,100%),1fr));gap:1rem}article{background:white;color:#20252d;border-radius:1rem;padding:1.5rem}":"";
    modify(css,text=>text+"\nbody,main{background:"+color+";color:"+ink+"}"+layout+"\n");
  }
  else if (/^(başlık|title)/.test(cmd)) modify(path,text=>text.replace(/(<h1\b[^>]*>)[\s\S]*?<\/h1>/i,(_,tag)=>tag+label+"</h1>"));
  else {
    const block=image ? '<img alt="Reference" width="100%" src="'+image+'" />' :
      /faq|sık sorulan/.test(cmd) ? "<details><summary>FAQ</summary><p>info@example.org</p></details>" :
      /iletişim|contact/.test(cmd) ? '<address><a href="mailto:info@example.org">info@example.org</a></address>' :
      "<section><h2>"+label+"</h2></section>";
    modify(path,text=> {
      const end=text.search(/<\/main>/i);
      if(end>=0) return text.slice(0,end)+block+text.slice(end);
      if(!react) return block+text;
      return text.replace(/(return\s*\(?\s*<[a-z][^>]*>)/,(_,tag)=>tag+block);
    });
  }
  return result;
}

export function compare(old:GeneratedFile[], current:GeneratedFile[]) {
  const rows:string[]=[];
  for(const path of new Set([...old,...current].map(f=>f.path))) {
    const a=old.find(f=>f.path===path)?.content;
    const b=current.find(f=>f.path===path)?.content;
    if(a===b) continue;
    rows.push((a===undefined?"+ ":b===undefined?"− ":"~ ")+path);
    const before=a?.split("\n")??[], after=b?.split("\n")??[];
    for(let i=0;i<Math.max(before.length,after.length);i++){
      if(before[i]===after[i]) continue;
      if(rows.length>=250) return rows.join("\n")+"\n…";
      if(before[i]!==undefined) rows.push("- "+before[i].slice(0,300));
      if(after[i]!==undefined) rows.push("+ "+after[i].slice(0,300));
    }
  }
  return rows.join("\n");
}

// Inspect the PNG header before decoding. Only re-encoded pixels enter a project.
export async function raster(file:File) {
  if(file.type!=="image/png" || file.size>1048576 || file.size<33) throw Error();
  const view=new DataView(await file.slice(0,33).arrayBuffer());
  if(view.getUint32(0)!==0x89504e47 || view.getUint32(4)!==0x0d0a1a0a ||
     view.getUint32(12)!==0x49484452 || view.getUint32(16)>2048 || view.getUint32(20)>2048) throw Error();
  const bitmap=await createImageBitmap(file);
  const canvas=document.createElement("canvas");
  const scale=Math.min(1,720/Math.max(bitmap.width,bitmap.height));
  canvas.width=Math.max(1,Math.round(bitmap.width*scale));
  canvas.height=Math.max(1,Math.round(bitmap.height*scale));
  const ctx=canvas.getContext("2d")!;
  ctx.drawImage(bitmap,0,0,canvas.width,canvas.height);
  bitmap.close();
  const data=canvas.toDataURL("image/jpeg",0.76);
  if(data.length>180000) throw Error();
  ctx.drawImage(canvas,0,0,1,1);
  const rgb=ctx.getImageData(0,0,1,1).data.slice(0,3);
  return {data,color:"#"+Array.from(rgb,n=>n.toString(16).padStart(2,"0")).join("")};
}
