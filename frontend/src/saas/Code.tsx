import {useEffect,useRef} from "react";
import {basicSetup} from "codemirror";
import {EditorView} from "@codemirror/view";
import {Compartment,EditorState} from "@codemirror/state";
import {javascript} from "@codemirror/lang-javascript";
import {html} from "@codemirror/lang-html";
import {css} from "@codemirror/lang-css";
import {syntaxHighlighting,HighlightStyle} from "@codemirror/language";
import {tags} from "@lezer/highlight";

const theme=EditorView.theme({
  "&":{backgroundColor:"var(--bg-primary)",color:"var(--cream)",border:"1px solid var(--border)",borderRadius:"12px",overflow:"hidden",margin:"18px 0"},
  ".cm-content":{minHeight:"260px",caretColor:"var(--cream)"},
  ".cm-scroller":{maxHeight:"60vh",font:"13px/1.55 monospace"},
  ".cm-gutters,.cm-tooltip":{backgroundColor:"var(--espresso)",color:"var(--caramel)",borderColor:"var(--border)"},
  ".cm-activeLine,.cm-activeLineGutter,.cm-selectionBackground":{backgroundColor:"var(--mocha)"},
  ".cm-cursor":{borderLeftColor:"var(--cream)"},
  "@media(max-width:540px)":{".cm-scroller":{fontSize:"16px"}}
},{dark:true});

export default function Code({path,value,label,disabled,change}:{
  path:string;value:string;label:string;disabled:boolean;change:(s:string)=>void
}) {
  const host=useRef<HTMLDivElement>(null);
  const view=useRef<EditorView|null>(null);
  const config=useRef(new Compartment());
  const current=useRef({value,change});
  useEffect(()=>{current.current={value,change};},[value,change]);
  useEffect(()=>{
    const language=path.endsWith(".html")?html():path.endsWith(".css")?css():javascript({jsx:true,typescript:true});
    const instance=new EditorView({parent:host.current!,doc:current.current.value,extensions:[
      basicSetup,theme,language,EditorView.lineWrapping,config.current.of([]),
      syntaxHighlighting(HighlightStyle.define([
        {tag:[tags.keyword,tags.tagName,tags.propertyName],color:"var(--caramel)"},
        {tag:[tags.string,tags.comment],color:"#c5aea0"}
      ])),
      EditorState.transactionFilter.of(tr=>tr.newDoc.length>250000?[]:tr),
      EditorView.updateListener.of(update=>{
        if(update.docChanged) current.current.change(update.state.doc.toString());
      })
    ]});
    view.current=instance;
    return ()=>{instance.destroy();view.current=null;};
  },[path]);
  useEffect(()=>{
    const instance=view.current!;
    if(instance.state.doc.toString()!==value)
      instance.dispatch({changes:{from:0,to:instance.state.doc.length,insert:value}});
  },[value]);
  useEffect(()=>{
    view.current!.dispatch({effects:config.current.reconfigure([
      EditorState.readOnly.of(disabled),EditorView.editable.of(!disabled),
      EditorView.contentAttributes.of({"aria-label":label})
    ])});
  },[disabled,label,path]);
  return <div ref={host} />;
}
