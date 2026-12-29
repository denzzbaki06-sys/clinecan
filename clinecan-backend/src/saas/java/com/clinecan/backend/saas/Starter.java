package com.clinecan.backend.saas;

import com.clinecan.backend.model.*;
import java.util.*;

/** Offline starters. No prompt text is interpolated into executable code. */
final class Starter {
    record Theme(String title, String action, String items, String color) {}
    static final Map<String,Theme> THEMES = Map.of(
        "shop", new Theme("Atölye Market","Sepete ekle","Seramik kupa · 240 ₺|Keten çanta · 320 ₺|Defter · 90 ₺","#995037"),
        "portfolio", new Theme("Studio Işık","Favoriye al","Kıyı · Fotoğraf|Gece · Afiş|Rota · Marka","#514489"),
        "admin", new Theme("Operasyon","İncelendi","12 yeni üye|8 destek talebi|3 bildirim","#164e63"),
        "booking", new Theme("Takvim","Ayır","09:30 · Danışma|13:00 · Görüşme|16:30 · Atölye","#386653"),
        "saas", new Theme("Orbit","Planı seç","Başlangıç|Takım|Kurumsal","#3658ab"),
        "tasks", new Theme("Bugün","Tamamla","Tasarımı incele|Testleri çalıştır|Sürümü yayınla","#126661"),
        "blog", new Theme("Notlar","Okuma listesine ekle","Kent bahçeleri|Bisiklet yolları|Sakin sabahlar","#734668"),
        "finance", new Theme("Bütçem","Ödendi","Kira · 9000 ₺|İnternet · 400 ₺|Elektrik · 580 ₺","#265763"),
        "company", new Theme("Pusula","Teklif listesine ekle","Strateji|Tasarım|Mühendislik","#253b62"));

    static AgentResponse build(String prompt) {
        int end = prompt.indexOf(']');
        if (end<0 || !prompt.startsWith("[")) return null;
        String[] parts = prompt.substring(0,end).split(":");
        if (parts.length!=2 || !Set.of("[WEB","[API","[SQL").contains(parts[0])) return null;
        Theme t = THEMES.get(parts[1]);
        if (t==null) return null;
        var files = new ArrayList<GeneratedFile>();
        boolean web = !parts[0].equals("[API");
        boolean db = !parts[0].equals("[WEB");
        String title = prompt.substring(end+1).strip().replace("&","&amp;").replace("<","&lt;").replace(">","&gt;");
        if (web) {
            files.add(new GeneratedFile("index.html","""
                <!doctype html><html lang="tr"><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
                <link rel="stylesheet" href="style.css"><title>%s</title>
                <main><small>%s</small><h1>%s</h1><output>0</output><section></section></main><script src="app.js"></script></html>
                """.formatted(t.title,t.title,title)));
            files.add(new GeneratedFile("style.css","""
                body{margin:auto;max-width:64rem;padding:6vw;font:18px system-ui;background:#faf8f4;color:#20252d}
                section{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%%,15rem),1fr));gap:1rem}
                article{padding:2rem;background:white;border-radius:1rem}button{color:white;background:%s;border:0;border-radius:2rem;padding:.8rem;cursor:pointer}
                output{display:block;margin-bottom:1rem}button[aria-pressed=true]{opacity:.55}h1{overflow-wrap:anywhere}
                """.formatted(t.color)));
            files.add(new GeneratedFile("app.js","""
                function render(items){
                  for(const label of items){
                    const card=document.createElement('article'), text=document.createElement('p'), button=document.createElement('button');
                    text.textContent=label; button.textContent='%s'; button.ariaPressed='false';
                    button.onclick=()=>{
                      button.ariaPressed=String(button.ariaPressed!=='true');
                      document.querySelector('output').value=document.querySelectorAll('button[aria-pressed=true]').length;
                    };
                    card.append(text,button); document.querySelector('section').append(card);
                  }
                }
                const samples='%s'.split('|');
                """.formatted(t.action,t.items)+(db?"fetch('/api/tasks').then(r=>r.json()).catch(()=>samples).then(render);":"render(samples);")));
        }
        if (db) files.add(new GeneratedFile("server.mjs","""
            // Node 24: node server.mjs (local development only)
            import {DatabaseSync} from 'node:sqlite';
            import {createServer} from 'node:http';
            import {readFileSync} from 'node:fs';
            const db = new DatabaseSync(process.env.DB_FILE || 'app.sqlite');
            db.exec('CREATE TABLE IF NOT EXISTS items(label TEXT PRIMARY KEY)');
            for(const label of '%s'.split('|')) db.prepare('INSERT OR IGNORE INTO items VALUES(?)').run(label);
            const assets=new Map(%s);
            createServer((req,res)=>{
              if(req.url==='/api/tasks') return res.writeHead(200,{'Content-Type':'application/json'}).end(JSON.stringify(db.prepare('SELECT label FROM items').all().map(row=>row.label)));
              const file=assets.get(req.url);
              if(!file) return res.writeHead(404).end();
              res.end(readFileSync(new URL(file,import.meta.url)));
            }).listen(3000,'127.0.0.1');
            """.formatted(t.items,web?"[['/','index.html'],['/style.css','style.css'],['/app.js','app.js']]":"[]")));
        return new AgentResponse(parts[1],prompt,"COMPLETED",List.of(),files,"DEMO","",null,null,null,null,null);
    }
}
