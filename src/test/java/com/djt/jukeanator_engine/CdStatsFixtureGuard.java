package com.djt.jukeanator_engine;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.ContextConfigurationAttributes;
import org.springframework.test.context.ContextCustomizer;
import org.springframework.test.context.ContextCustomizerFactory;
import org.springframework.test.context.MergedContextConfiguration;
import com.djt.jukeanator_engine.domain.songlibrary.config.SongLibraryScheduler;

/**
 * Keeps the checked-in {@code CDStats.TXT} fixture in the test {@code app.data-dir} unchanged by a
 * test run, so running the tests leaves no outgoing change behind.
 *
 * <p>Many Spring tests queue or play songs, which raises the in-memory play counts. Those counts
 * reach {@code CDStats.TXT} through {@link SongLibraryScheduler#storeSongLibraryAndStatisticsOnShutdown()},
 * a {@code @PreDestroy} that runs when the cached test contexts are closed -- by the JVM shutdown
 * hook, after every test's own teardown has finished. A per-test restore therefore cannot help;
 * the file has to be put back after that shutdown store.
 *
 * <p>So this:
 * <ul>
 * <li>captures the fixture's bytes and timestamp once per run, from
 * {@link TestDataDirResetListener#launcherSessionOpened}, before any Spring context starts;</li>
 * <li>registers (through {@link Factory}, listed in {@code META-INF/spring.factories}) a guard bean
 * in every Spring test context, and makes the {@link SongLibraryScheduler} bean depend on it, so
 * Spring destroys the scheduler -- which stores the statistics -- before the guard, whose
 * {@link #destroy()} then restores the captured fixture;</li>
 * <li>restores it once more when the launcher session closes, for any write not followed by a
 * context close.</li>
 * </ul>
 *
 * <p>The timestamp is restored with the bytes because the engine compares it against the song
 * library's (see {@code SongLibraryServiceImpl.restoreSongStatisticsIfCdStatsFileIsNewer()}).
 *
 * @author tmyers
 */
public class CdStatsFixtureGuard implements DisposableBean {

  /** The checked-in fixture in {@code app.data-dir} for tests (see application-test.yml). */
  static final Path CD_STATS_FIXTURE =
      Path.of("src/test/resources/com/djt/jukeanator_engine/test-data-dir/CDStats.TXT");

  private static final String GUARD_BEAN_NAME = "cdStatsFixtureGuard";

  private static byte[] originalBytes;
  private static FileTime originalLastModified;

  /** Captures the fixture as it is before any test runs. A missing fixture is left alone. */
  static synchronized void capture() {

    if (!Files.isRegularFile(CD_STATS_FIXTURE)) {
      return;
    }
    try {
      originalBytes = Files.readAllBytes(CD_STATS_FIXTURE);
      originalLastModified = Files.getLastModifiedTime(CD_STATS_FIXTURE);
    } catch (IOException e) {
      throw new UncheckedIOException("Could not capture " + CD_STATS_FIXTURE, e);
    }
  }

  /** Puts the captured fixture back, if it was captured and has since changed. */
  static synchronized void restore() {

    if (originalBytes == null) {
      return;
    }
    try {
      if (!Files.isRegularFile(CD_STATS_FIXTURE)
          || !Arrays.equals(originalBytes, Files.readAllBytes(CD_STATS_FIXTURE))) {
        Files.write(CD_STATS_FIXTURE, originalBytes);
      }
      Files.setLastModifiedTime(CD_STATS_FIXTURE, originalLastModified);
    } catch (IOException e) {
      throw new UncheckedIOException("Could not restore " + CD_STATS_FIXTURE, e);
    }
  }

  @Override
  public void destroy() {
    restore();
  }

  /** Adds the guard to every Spring test context (see {@code META-INF/spring.factories}). */
  public static class Factory implements ContextCustomizerFactory {

    @Override
    public ContextCustomizer createContextCustomizer(Class<?> testClass,
        List<ContextConfigurationAttributes> configAttributes) {
      return new Customizer();
    }
  }

  /**
   * Stateless, and equal to every other instance, so it does not split Spring's context cache.
   */
  private static final class Customizer implements ContextCustomizer {

    @Override
    public void customizeContext(ConfigurableApplicationContext context,
        MergedContextConfiguration mergedConfig) {

      if (!(context instanceof BeanDefinitionRegistry registry)
          || registry.containsBeanDefinition(GUARD_BEAN_NAME)) {
        return;
      }
      registry.registerBeanDefinition(GUARD_BEAN_NAME,
          new RootBeanDefinition(CdStatsFixtureGuard.class));

      // Dependents are destroyed first: the scheduler stores the statistics, then the guard
      // restores the fixture.
      context.addBeanFactoryPostProcessor((BeanFactoryPostProcessor) beanFactory -> {
        for (String name : beanFactory.getBeanNamesForType(SongLibraryScheduler.class, true,
            false)) {
          BeanDefinition definition = beanFactory.getBeanDefinition(name);
          Set<String> dependsOn = new LinkedHashSet<>();
          if (definition.getDependsOn() != null) {
            dependsOn.addAll(Arrays.asList(definition.getDependsOn()));
          }
          dependsOn.add(GUARD_BEAN_NAME);
          definition.setDependsOn(new ArrayList<>(dependsOn).toArray(String[]::new));
        }
      });
    }

    @Override
    public boolean equals(Object other) {
      return other != null && other.getClass() == getClass();
    }

    @Override
    public int hashCode() {
      return getClass().hashCode();
    }
  }
}
