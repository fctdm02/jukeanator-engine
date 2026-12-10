package com.djt.jukeanator_engine.domain.useractivity.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import com.djt.jukeanator_engine.domain.useractivity.service.UserActivityService;
import com.djt.jukeanator_engine.domain.useractivity.web.WebActivityInterceptor;

/** Registers {@link WebActivityInterceptor} for the REST API the Web/Mobile UI calls. */
@Configuration
public class WebActivityConfig implements WebMvcConfigurer {

  private final UserActivityService userActivityService;

  public WebActivityConfig(UserActivityService userActivityService) {
    this.userActivityService = userActivityService;
  }

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(new WebActivityInterceptor(userActivityService))
        .addPathPatterns("/api/users/**", "/api/locations/*/song-library/**");
  }
}
