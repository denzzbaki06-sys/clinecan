package com.clinecan.backend.saas;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import com.clinecan.backend.model.GeneratedFile;
import org.springframework.web.server.ResponseStatusException;

class StarterTest {
    @Test void paths() {
        for (String path : List.of("../token","a/../b",".git/config","x/","/root","foo."))
            assertThrows(ResponseStatusException.class,()->ProjectEditor.zip(List.of(new GeneratedFile(path,"x"))));
    }
    @Test void templates() {
        assertEquals(9, Starter.THEMES.size());
        for (String key:Starter.THEMES.keySet()) {
            for (String mode:List.of("WEB","SQL","API")) {
                var files=Starter.build("["+mode+":"+key+"] <script>alert(1)</script>").files();
                assertEquals(switch(mode){case "API" -> 1; case "SQL" -> 4; default -> 3;}, files.size());
                assertTrue(files.stream().noneMatch(f->f.content().contains("<script>alert")));
                assertEquals(!mode.equals("WEB"),files.stream().anyMatch(f->f.content().contains("node:sqlite")));
            }
        }
    }
}
