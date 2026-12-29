package com.clinecan.backend.saas;

import com.clinecan.backend.model.GeneratedFile;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.io.*;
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

    @PutMapping("/editor")
    Document save(Principal user, @PathVariable UUID id, @Valid @RequestBody Edit edit) {
        Document original = load(user,id);
        if (original.files.stream().noneMatch(f -> f.path().equals(edit.path)) || edit.content.indexOf(0)>=0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var files = original.files.stream().map(f -> f.path().equals(edit.path)
                ? new GeneratedFile(edit.path, edit.content) : f).toList();
        String encoded = json.writeValueAsString(files);
        if (encoded.length()>1_500_000) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        int count = db.update("""
            update project set files=?,revision=revision+1 where id=? and revision=?
            and owner=(select id from account where email=?)
            """,encoded,id,edit.revision,user.getName());
        if (count!=1) throw new ResponseStatusException(HttpStatus.CONFLICT);
        return new Document(edit.revision+1,files);
    }

    static byte[] zip(List<GeneratedFile> files) throws IOException {
        var bytes = new ByteArrayOutputStream();
        var paths = new HashSet<String>();
        try (var zip = new ZipOutputStream(bytes)) {
            for (GeneratedFile file : files) {
                String path = file.path();
                if (!path.matches("[a-zA-Z0-9_-][a-zA-Z0-9_.-]*(/[a-zA-Z0-9_-][a-zA-Z0-9_.-]*)*")
                        || !paths.add(path.toLowerCase(Locale.ROOT)))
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
