package com.clinecan.backend.sandbox;

import com.clinecan.backend.model.GeneratedFile;
import java.util.List;

/** Public deployments have no executable sandbox or Docker lifecycle hooks. */
public final class StaticDemoSandbox implements SandboxService {
    @Override public SandboxOutcome build(List<GeneratedFile> files) {
        throw new IllegalStateException("Public demo cannot run builds");
    }
}
