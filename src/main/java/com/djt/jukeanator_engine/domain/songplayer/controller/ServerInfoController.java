package com.djt.jukeanator_engine.domain.songplayer.controller;

import static java.util.Objects.requireNonNull;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import com.djt.jukeanator_engine.domain.songplayer.dto.ServerInfoDto;
import com.djt.jukeanator_engine.domain.songplayer.service.SongStreamService;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Public: what the Web UI's Settings &gt; Private Server URL needs to know about this server (its
 * license type and whether it offers Stream to Device). Not blocked by LicenseWebAccessFilter, so
 * a server without the web interface can still say so.
 *
 * @author tmyers
 */
@RestController
public class ServerInfoController {

  private final SongStreamService songStreamService;

  public ServerInfoController(SongStreamService songStreamService) {
    this.songStreamService = requireNonNull(songStreamService, "songStreamService cannot be null");
  }

  @GetMapping("/api/server-info")
  public ServerInfoDto getServerInfo(HttpServletRequest request) {
    return songStreamService.getServerInfo(request.getRemoteAddr());
  }
}
