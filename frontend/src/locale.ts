export const english=(()=>{
  try {return localStorage.getItem("clinecan.language")==="en";} catch {return false;}
})();
export function tr(turkish:string,translation:string){return english?translation:turkish;}
export function toggleLanguage(){
  localStorage.setItem("clinecan.language",english?"tr":"en");
  location.reload();
}
export function pageTitle(page:string){
  if(!english)return page;
  return ({"Ana Sayfa":"Home",Projelerim:"My projects","Şablonlar":"Templates",Ayarlar:"Settings"} as Record<string,string>)[page]??page;
}
