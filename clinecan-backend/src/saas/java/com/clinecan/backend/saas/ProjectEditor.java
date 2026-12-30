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
    ProjectEditor(JdbcTemplate db, ObjectMapper json) {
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
            where p.id=? and a.email=?
            """, (r,i) -> new Document(r.getLong(1), List.of(json.readValue(r.getString(2),GeneratedFile[].class))),
            id,user.getName()).stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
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
        return new Document(original.revision+1,change.files);
    }

    private static boolean safePath(String path, Set<String> paths) {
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
