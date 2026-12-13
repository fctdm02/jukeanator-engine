package com.djt.jukeanator_engine.domain.location.controller;

import java.util.List;
import org.springframework.context.annotation.Conditional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import com.djt.jukeanator_engine.config.NotMasterModeCondition;
import com.djt.jukeanator_engine.domain.location.dto.LocationSummaryDto;

/**
 * Standalone/slave counterpart of {@link LocationController#listLocations}: the Web/Mobile UI asks
 * every instance for the location picker list, but only master has one. Answering with an empty
 * list (rather than letting the request 404) keeps the browser console and the server log free of
 * a routine error on every page load and sign-in/out; the UI treats an empty list exactly as it
 * did the 404, falling back to the instance's own location.
 *
 * @author tmyers
 */
@RestController
@Conditional(NotMasterModeCondition.class)
public class NonMasterLocationListController {

  @GetMapping("/api/locations")
  public List<LocationSummaryDto> listLocations() {

    return List.of();
  }
}
