package com.clinecan.backend.saas;

import com.clinecan.backend.llm.StructuredJson;
import com.clinecan.backend.model.GeneratedFile;
import java.util.*;
import tools.jackson.databind.JsonNode;

/** Only text source files. Never install dependencies or run provider commands here. */
final class ModelFiles {
    private static final java.util.regex.Pattern SENSITIVE=java.util.regex.Pattern.compile(
        "(?i)-----BEGIN [A-Z ]*PRIVATE KEY-----|github_pat_|gh[pousr]_[a-z0-9]{20,}|sk-[a-z0-9_-]{24,}|AKIA[A-Z0-9]{16}");

    static boolean sensitive(String input) {return SENSITIVE.matcher(input).find();}

    static void validate(List<GeneratedFile> files) {
        if (files.isEmpty() || files.size()>80) throw new IllegalArgumentException();
        Set<String> seen=new HashSet<>();
        for (GeneratedFile f:files) {
            String path=f.path();
            String lower=path.toLowerCase(Locale.ROOT);
            if (path.length()>200 || !ProjectEditor.safePath(path,seen)
                    || !lower.matches(".*[.](html|css|js|mjs|jsx|tsx|ts|json|md|txt|sql)")
                    || lower.matches("(.*/)?(credentials|secrets?|service-account|package-lock|npm-shrinkwrap)[.]json")
                    || sensitive(f.content()) || f.content().length()>250000 || f.content().indexOf(0)>=0)
                throw new IllegalArgumentException();
            if (lower.endsWith(".json")) {
                JsonNode config=StructuredJson.MAPPER.readTree(f.content());
                if(config==null || config.isMissingNode()) throw new IllegalArgumentException();
                if(lower.endsWith("package.json") && config.has("scripts")) {
                    var scripts=config.get("scripts");
                    if(!scripts.isObject()) throw new IllegalArgumentException();
                    for(String name:scripts.propertyNames())
                        if(!Set.of("dev","build","preview","start","test").contains(name)) throw new IllegalArgumentException();
                }
            }
        }
        for(String name:seen)
            for(int slash=name.indexOf('/');slash>=0;slash=name.indexOf('/',slash+1))
                if(seen.contains(name.substring(0,slash))) throw new IllegalArgumentException();
        if(StructuredJson.MAPPER.writeValueAsString(files).length()>1500000) throw new IllegalArgumentException();
    }

    static List<GeneratedFile> parse(String text,boolean full,List<GeneratedFile> original) {
        JsonNode source=StructuredJson.MAPPER.readTree(text);
        var changes=new ArrayList<GeneratedFile>();
        if(source.has("files")){
            var array=source.get("files");
            if(!array.isArray() || array.isEmpty() || array.size()>80) throw new IllegalArgumentException();
            for(var file:array) {
                if(!file.path("path").isString() || !file.path("content").isString())
                    throw new IllegalArgumentException();
                changes.add(new GeneratedFile(file.get("path").asString(),file.get("content").asString()));
            }
        } else {
            // Backwards-compatible fixtures and responses during the transition.
            for(String field:full?List.of("html","css","js","server"):List.of("html","css","js")) {
                if(!source.path(field).isString()) throw new IllegalArgumentException();
                changes.add(new GeneratedFile(switch(field) {
                    case "html" -> "index.html";
                    case "css" -> "style.css";
                    case "js" -> "app.js";
                    default -> "server.mjs";
                },source.get(field).asString()));
            }
        }
        validate(changes);
        Map<String,GeneratedFile> merged=new LinkedHashMap<>();
        original.forEach(f->merged.put(f.path(),f));
        for(var f:changes) {
            if(f.content().isBlank()) throw new IllegalArgumentException();
            merged.put(f.path(),f);
        }
        var files=List.copyOf(merged.values());
        validate(files);
        if (files.equals(original) || (!merged.containsKey("index.html") && !merged.containsKey("src/App.tsx")
            && !merged.containsKey("server.mjs")) || (full && !merged.containsKey("server.mjs")))
            throw new IllegalArgumentException();
        return files;
    }
}
