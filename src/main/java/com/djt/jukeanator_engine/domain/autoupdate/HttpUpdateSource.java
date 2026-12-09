package com.djt.jukeanator_engine.domain.autoupdate;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Reads the build the master publishes for download: {@code <url>} and its checksum
 * {@code <url>.sha256} (both written by {@code deploy/jukeanator-deploy.sh}).
 */
public class HttpUpdateSource implements UpdateSource {

  private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

  private final String warUrl;
  private final HttpClient client;

  public HttpUpdateSource(String warUrl) {
    this.warUrl = warUrl;
    this.client = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(30))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build();
  }

  @Override
  public String fetchChecksum() throws IOException {
    HttpRequest request = HttpRequest.newBuilder(URI.create(warUrl + ".sha256"))
        .timeout(Duration.ofSeconds(60))
        .GET()
        .build();
    HttpResponse<String> response = send(request, HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() == 404) {
      return null;
    }
    if (response.statusCode() != 200) {
      throw new IOException("HTTP " + response.statusCode() + " from " + request.uri());
    }
    String body = response.body().trim();
    // sha256sum's format ("<hash>  <file>") is accepted as well as the bare hash.
    String hash = body.isEmpty() ? "" : body.split("\\s+")[0].toLowerCase(Locale.ROOT);
    if (!SHA256.matcher(hash).matches()) {
      throw new IOException("Not a SHA-256 checksum at " + request.uri());
    }
    return hash;
  }

  @Override
  public Instant download(Path target) throws IOException {
    HttpRequest request = HttpRequest.newBuilder(URI.create(warUrl))
        .timeout(Duration.ofMinutes(30))
        .GET()
        .build();
    HttpResponse<Path> response = send(request, HttpResponse.BodyHandlers.ofFile(target));
    if (response.statusCode() != 200) {
      Files.deleteIfExists(target);
      throw new IOException("HTTP " + response.statusCode() + " from " + request.uri());
    }
    return response.headers().firstValue("Last-Modified").map(HttpUpdateSource::parseHttpDate)
        .orElse(null);
  }

  private <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler)
      throws IOException {
    try {
      return client.send(request, handler);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("Interrupted while contacting " + request.uri(), e);
    }
  }

  private static Instant parseHttpDate(String value) {
    try {
      return ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
    } catch (DateTimeParseException e) {
      return null;
    }
  }
}
