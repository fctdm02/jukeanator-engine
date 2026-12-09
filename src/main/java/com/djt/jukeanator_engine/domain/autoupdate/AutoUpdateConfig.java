package com.djt.jukeanator_engine.domain.autoupdate;

import java.nio.file.Path;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;

import com.djt.jukeanator_engine.config.AppProperties;
import com.djt.jukeanator_engine.config.NotMasterModeCondition;

/**
 * Wires the nightly automatic update check for standalone and slave instances. A master instance
 * is updated by {@code deploy/deploy-prod.ps1} instead and never constructs these beans.
 */
@Configuration
@Conditional(NotMasterModeCondition.class)
public class AutoUpdateConfig {

  private static final Logger log = LoggerFactory.getLogger(AutoUpdateConfig.class);

  @Bean(initMethod = "start", destroyMethod = "stop")
  public AutoUpdateScheduler autoUpdateScheduler(AutoUpdateProperties properties,
      AppProperties appProperties) {
    return new AutoUpdateScheduler(createUpdater(properties, appProperties), properties);
  }

  /** The updater, or null (with the reason logged) when automatic updates are off. */
  private static AutoUpdater createUpdater(AutoUpdateProperties properties,
      AppProperties appProperties) {
    if (!properties.isEnabled()) {
      log.info("Automatic updates are off (auto-update.enabled: false)");
      return null;
    }
    String url = properties.resolveDownloadUrl(appProperties.getMasterInstanceUrl());
    if (url == null) {
      log.info("Automatic updates are off: neither auto-update.download-url nor"
          + " app.master-instance-url is set");
      return null;
    }
    Optional<Path> war = AutoUpdater.findRunningWar();
    if (war.isEmpty()) {
      log.info("Automatic updates are off: the application was not started from a WAR file");
      return null;
    }
    return new AutoUpdater(war.get(), new HttpUpdateSource(url));
  }
}
