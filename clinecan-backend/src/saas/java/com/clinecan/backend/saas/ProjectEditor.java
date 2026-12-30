package com.clinecan.backend.saas;

import com.clinecan.backend.model.GeneratedFile;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.io.*;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.*;
import java.util.zip.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@Profile("saas")
@RestController
@RequestMapping("/api/saas/projects/{id}")
class ProjectEditor {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    @org.springframework.beans.factory.annotation.Value("${saas.edits.allow-provider:false}")
    private boolean providerEdits;
    private final GenerationQueue queue;
    ProjectEditor(JdbcTemplate db, ObjectMapper json, GenerationQueue queue) {
        this.queue=queue;
        this.db = db;
        this.json = json;
    }

    record Document(long revision, List<GeneratedFile> files) {}
    record Edit(@NotNull @PositiveOrZero Long revision, @NotBlank @Size(max=200) String path,
                @NotNull @Size(max=250000) String content) {}

    @GetMapping("/editor")
    Document load(Principal user, @PathVariable UUID id) {
        return db.query("""
            select p.revision,p.files from project p join account a on p.owner=a.id
            where not p.erased and p.id=? and a.email=?
            """, (r,i) -> new Document(r.getLong(1), List.of(json.readValue(r.getString(2),GeneratedFile[].class))),
            id,user.getName()).stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    record Fork(@NotNull UUID requestId, @NotNull Long revision, @NotBlank @Size(max=480) String instruction,
                @NotNull ModelRate model, @Positive int quote) {}

    // Paid edits use a separate candidate project. Settlement never overwrites the source.
    @Transactional
    @PostMapping("/candidates")
    @ResponseStatus(HttpStatus.ACCEPTED)
    GenerationQueue.Job fork(Principal user,@PathVariable UUID id,@Valid @RequestBody Fork fork) {
        WorkspaceQuota.lock(db,user.getName());
        var doc=load(user,id);
        if (doc.revision()!=fork.revision()) throw new ResponseStatusException(HttpStatus.CONFLICT);
        if (fork.model()==ModelRate.DEMO) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY);
        try { ModelFiles.validate(doc.files()); }
        catch(RuntimeException invalid) { throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY); }
        var job=queue.enqueue(user.getName(),fork.requestId(),fork.instruction(),fork.model(),fork.quote());
        if ("OPENAI".equals(job.engine()) && !providerEdits)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (db.update("""
            insert into edit_source(job,project_id,revision) values(?,?,?)
            on conflict(job) do update set job=excluded.job
            where edit_source.project_id=excluded.project_id and edit_source.revision=excluded.revision
            """,job.id(),id,doc.revision())!=1) throw new ResponseStatusException(HttpStatus.CONFLICT);
        return job;
    }

    record Candidate(UUID id,long revision,String engine,String instruction) {}

    @GetMapping("/candidates")
    List<Candidate> candidates(Principal user,@PathVariable UUID id){
        load(user,id);
        return db.query("""
            select g.project_id,e.revision,g.engine,g.prompt from edit_source e
            join generation g on g.id=e.job join account a on a.id=g.owner
            join project p on p.id=g.project_id and p.owner=g.owner
            where e.project_id=? and a.email=? and g.state='COMPLETED' and not p.erased
            and p.revision=0 order by g.finished_at desc limit 10
            """,(r,i)->new Candidate(r.getObject(1,UUID.class),r.getLong(2),r.getString(3),r.getString(4)),id,user.getName());
    }

    record Change(@NotNull @PositiveOrZero Long revision, @NotBlank @Size(max=500) String instruction,
                  @NotEmpty @Size(max=80) List<@NotNull GeneratedFile> files) {}
    record Version(long revision, String instruction, String savedAt) {}

    @GetMapping("/versions")
    List<Version> history(Principal user, @PathVariable UUID id) {
        load(user,id);
        return db.query("""
            select revision,instruction,saved_at from project_version where project_id=? order by revision desc
            """, (r,i) -> new Version(r.getLong(1),r.getString(2),r.getTimestamp(3).toInstant().toString()),id);
    }

    @GetMapping("/versions/{number}")
    Document version(Principal user, @PathVariable UUID id, @PathVariable long number) {
        load(user,id);
        return db.query("select files from project_version where project_id=? and revision=?",
            (r,i) -> new Document(number,List.of(json.readValue(r.getString(1),GeneratedFile[].class))),
            id,number).stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @Transactional
    @PutMapping("/editor")
    Document save(Principal user, @PathVariable UUID id, @Valid @RequestBody Edit edit) {
        Document original = load(user,id);
        if (original.files.stream().noneMatch(f -> f.path().equals(edit.path)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var files = original.files.stream().map(f -> f.path().equals(edit.path)
                ? new GeneratedFile(edit.path, edit.content) : f).toList();
        return commit(user,id,new Change(edit.revision,"✎ " + edit.path,files));
    }

    @Transactional
    @PostMapping("/versions")
    Document commit(Principal user, @PathVariable UUID id, @Valid @RequestBody Change change) {
        UUID owner = WorkspaceQuota.lock(db,user.getName());
        Document original = load(user,id);
        if (original.revision != change.revision) throw new ResponseStatusException(HttpStatus.CONFLICT);
        Set<String> names = new HashSet<>();
        for (var file : change.files) {
            if (file.path()==null || file.path().length()>200 || !safePath(file.path(),names)
                    || file.content()==null || file.content().length()>250000 || file.content().indexOf(0)>=0)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        for (String name : names) {
            for (int slash=name.indexOf('/'); slash>=0; slash=name.indexOf('/',slash+1))
                if (names.contains(name.substring(0,slash))) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        String encoded = json.writeValueAsString(change.files);
        if (encoded.length()>1_500_000) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        int count = db.update("""
            update project set files=?,revision=revision+1 where id=? and revision=?
            and owner=(select id from account where email=?)
            """,encoded,id,change.revision,user.getName());
        if (count!=1) throw new ResponseStatusException(HttpStatus.CONFLICT);
        db.update("insert into project_version(project_id,revision,files,instruction) values(?,?,?,?)",
            id,original.revision,json.writeValueAsString(original.files),change.instruction);
        db.update("delete from project_version where project_id=? and revision<=?",id,original.revision-25);
        WorkspaceQuota.enforce(WorkspaceQuota.fits(db,owner,0,false));
        return new Document(original.revision+1,change.files);
    }

    static boolean safePath(String path, Set<String> paths) {
        return path.matches("[a-zA-Z0-9_-][a-zA-Z0-9_.-]*(/[a-zA-Z0-9_-][a-zA-Z0-9_.-]*)*")
            && !path.endsWith(".") && !path.contains("./") && paths.add(path.toLowerCase(Locale.ROOT));
    }

    static byte[] zip(List<GeneratedFile> files) throws IOException {
        var bytes = new ByteArrayOutputStream();
        var paths = new HashSet<String>();
        try (var zip = new ZipOutputStream(bytes)) {
            for (GeneratedFile file : files) {
                String path = file.path();
                if (!safePath(path,paths))
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                zip.putNextEntry(new ZipEntry(path));
                zip.write(file.content().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    @GetMapping(value="/archive",produces="application/zip")
    ResponseEntity<byte[]> archive(Principal user,@PathVariable UUID id) throws IOException {
        return ResponseEntity.ok().header("Content-Disposition","attachment; filename=clinecan-" + id + ".zip")
                .body(zip(load(user,id).files));
    }
}
