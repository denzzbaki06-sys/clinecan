import type {GeneratedFile} from "../types/agent";

// Never execute candidate source. A single local suggestion is allowed for a
// missing closing delimiter. Anything ambiguous needs a new reviewed edit.
export function checkCandidate(files:GeneratedFile[],parse:(file:GeneratedFile)=>void){
  let repaired="";
  const checked=files.map(file=>{
    if(file.path.endsWith(".json"))JSON.parse(file.content);
    if(!/\.(mjs|js|jsx|ts|tsx)$/.test(file.path))return file;
    try {parse(file);return file;}
    catch(error){
      if(repaired || file.content.length>=250000)throw error;
      const suggestions=[];
      for(const suffix of ["}",")","]"]){
        const candidate={...file,content:file.content+suffix};
        try{parse(candidate);suggestions.push(candidate);}catch{continue;}
      }
      if(suggestions.length!==1)throw error;
      repaired=file.path;
      return suggestions[0];
    }
  });
  return {checked,repaired};
}
