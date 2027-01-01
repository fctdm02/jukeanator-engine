package com.djt.jukeanator_engine.web.buildinfo;

import com.djt.jukeanator_engine.config.BuildInfo;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public: the running server's build date (Web UI Admin screen), same value the Swing UI's License
 * panel shows -- so two instances, or a rebuild versus what is actually running, can be told apart
 * at a glance while troubleshooting.
 */
@RestController
public class BuildInfoController {

  @GetMapping("/api/build-info")
  public BuildInfoDto getBuildInfo() {
    return new BuildInfoDto(BuildInfo.buildDate());
  }

  public record BuildInfoDto(String buildDate) {
  }
}
