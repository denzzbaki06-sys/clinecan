package com.clinecan.backend.saas;

import com.clinecan.backend.model.GeneratedFile;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import tools.jackson.databind.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Only fixed GitHub hosts. Never forward credentials on redirects or expose remote errors. */
final class GithubClient {
    interface Transport { JsonNode send(HttpRequest request); }
    private static final String API="https://api.github.com";
    private final String client, secret;
    private final ObjectMapper json;
    private final Transport transport;
    GithubClient(String client,String secret,ObjectMapper json,Transport transport) {
        if(secret.isBlank()) throw new IllegalArgumentException();
        this.client=client;
        this.secret=secret;
        this.json=json;
        this.transport=transport;
    }
    static Transport http(ObjectMapper json) {
        var http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        return request -> {
            try {
                var response=http.send(request,HttpResponse.BodyHandlers.ofInputStream());
                try(var input=response.body()){
                    if(response.statusCode()==204) return json.createObjectNode();
                    if(response.statusCode()!=200) throw new IllegalStateException();
                    byte[] bytes=input.readNBytes(8000001);
                    if(bytes.length>8000000) throw new IllegalStateException();
                    return json.readTree(bytes);
                }
            } catch(InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException();
            } catch(java.io.IOException e) { throw new IllegalStateException(); }
        };
    }
    private JsonNode request(String path,String auth,String method,Object payload){
        var builder=HttpRequest.newBuilder(URI.create(path.startsWith("/")?API+path:path))
            .timeout(Duration.ofSeconds(20)).header("Accept","application/json")
            .header("User-Agent","ClineCan-export");
        if(auth!=null) builder.header("Authorization",auth);
        if(payload!=null) builder.header("Content-Type","application/json")
            .method(method,HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload)));
        return transport.send(builder.build());
    }
    record Grant(String token,Instant expiry,long id,String login) {
        @Override public String toString(){return "GitHub grant";}
    }
    Grant exchange(String code,String verifier,URI redirect){
        var result=request("https://github.com/login/oauth/access_token",null,"POST",
            Map.of("client_id",client,"client_secret",secret,"code",code,"code_verifier",verifier,
                   "redirect_uri",redirect.toString()));
        String token=result.path("access_token").asString("");
        long seconds=result.path("expires_in").asLong(0);
        if(!token.startsWith("ghu_") || seconds<60 || seconds>28800) throw new SecurityException();
        var user=request("/user","Bearer "+token,"GET",null);
        long id=user.path("id").asLong(0);
        String login=user.path("login").asString("");
        if(id<=0 || login.isBlank()) throw new SecurityException();
        return new Grant(token,Instant.now().plusSeconds(Math.min(900,seconds-30)),id,login);
    }
    void revoke(Grant grant){
        request("/applications/"+client+"/token","Basic "+base64(client+":"+secret),"DELETE",
            Map.of("access_token",grant.token));
    }
    private static String base64(String value){return Base64.getEncoder().encodeToString(value.getBytes(UTF_8));}
    private JsonNode graphql(Grant grant,String query,Map<String,?> variables) {
        if(!Instant.now().isBefore(grant.expiry)) throw new SecurityException();
        var body=request("/graphql","Bearer "+grant.token,"POST",Map.of("query",query,"variables",variables));
        if(body.has("errors") || !body.path("data").isObject()) throw new IllegalStateException();
        return body.get("data");
    }
    record Target(String node,String name,String branch,String head,String refId){}
    Target target(Grant grant,String name){
        if(name==null || !name.matches("[a-zA-Z0-9-]{1,100}/[a-zA-Z0-9_.-]{1,100}")) throw new SecurityException();
        String[] pair=name.split("/");
        var repo=graphql(grant,"""
            query($owner:String!,$name:String!){
              repository(owner:$owner,name:$name){
                id nameWithOwner visibility isArchived viewerPermission defaultBranchRef{id name target{oid}}
              }
            }
            """,Map.of("owner",pair[0],"name",pair[1])).path("repository");
        if(!name.equalsIgnoreCase(repo.path("nameWithOwner").asString("")) ||
           !"PRIVATE".equals(repo.path("visibility").asString("")) || repo.path("isArchived").asBoolean(true) ||
           !Set.of("WRITE","MAINTAIN","ADMIN").contains(repo.path("viewerPermission").asString("")))
            throw new SecurityException();
        var ref=repo.path("defaultBranchRef");
        var target=new Target(repo.path("id").asString(""),repo.get("nameWithOwner").asString(),
            ref.path("name").asString(""),ref.path("target").path("oid").asString(""),ref.path("id").asString(""));
        if(target.refId.isBlank() || target.node.isBlank() || target.branch.isBlank() || !target.head.matches("[a-f0-9]{40}"))
            throw new SecurityException();
        return target;
    }
    record Change(String path,String before,String after){}
    List<Change> changes(Grant grant,Target target,List<GeneratedFile> files){
        ModelFiles.validate(files);
        var query=new StringBuilder("query($id:ID!){node(id:$id){... on Repository { id ");
        // Paths have already passed the ASCII allowlist. Pin all reads to the reviewed commit.
        for(int i=0;i<files.size();i++)
            query.append("f").append(i).append(":object(expression:\"").append(target.head).append(":")
                .append(files.get(i).path()).append("\"){... on Blob {text isBinary isTruncated}} ");
        var data=graphql(grant,query.append("}}}").toString(),Map.of("id",target.node)).path("node");
        if(!target.node.equals(data.path("id").asString(""))) throw new SecurityException();
        var changes=new ArrayList<Change>();
        int size=0;
        for(int i=0;i<files.size();i++){
            var file=files.get(i);
            var blob=data.get("f"+i);
            if(blob==null || (!blob.isNull() && (!blob.path("text").isString() ||
                blob.path("isBinary").asBoolean(true) || blob.path("isTruncated").asBoolean(true))))
                throw new SecurityException();
            String old=blob.isNull()?null:blob.get("text").asString();
            if(old!=null && ((size+=old.length())>1500000 || ModelFiles.sensitive(old))) throw new SecurityException();
            if(!file.content().equals(old)) changes.add(new Change(file.path(),old,file.content()));
        }
        return changes;
    }
    String commit(Grant grant,Target target,List<GeneratedFile> files){
        var additions=files.stream().map(f->Map.of("path",f.path(),"contents",base64(f.content()))).toList();
        var input=Map.of("branch",Map.of("id",target.refId),
            "expectedHeadOid",target.head,"message",Map.of("headline","Update project from ClineCan"),
            "fileChanges",Map.of("additions",additions));
        var oid=graphql(grant,"mutation($input:CreateCommitOnBranchInput!){createCommitOnBranch(input:$input){commit{oid}}}",
            Map.of("input",input)).path("createCommitOnBranch").path("commit").path("oid").asString("");
        if(!oid.matches("[a-f0-9]{40}")) throw new IllegalStateException();
        return oid;
    }
}
