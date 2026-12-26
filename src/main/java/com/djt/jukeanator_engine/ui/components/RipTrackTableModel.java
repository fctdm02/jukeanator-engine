package com.djt.jukeanator_engine.ui.components;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.swing.table.AbstractTableModel;
import com.djt.jukeanator_engine.domain.cdripper.dto.RippedTrackDto;
import com.djt.jukeanator_engine.domain.cdripper.model.DiscToc;
import com.djt.jukeanator_engine.domain.cdripper.model.TocTrack;
import com.djt.jukeanator_engine.domain.cdripper.service.utils.LibraryNames;
import com.djt.jukeanator_engine.domain.songlibrary.dto.DiscReleaseDto;
import com.djt.jukeanator_engine.domain.songlibrary.dto.DiscTrackDto;

/** The audio tracks of the CD in the Rip CD wizard: names, selection and rip state. EDT only. */
class RipTrackTableModel extends AbstractTableModel {

  private static final long serialVersionUID = 1L;

  static final int COLUMN_RIP = 0;
  static final int COLUMN_ARTIST = 1;
  static final int COLUMN_TRACK = 2;
  static final int COLUMN_SONG = 3;
  static final int COLUMN_LENGTH = 4;
  static final int COLUMN_STATUS = 5;

  private static final String[] COLUMN_NAMES =
      {"Rip", "Song Artist", "Track", "Song Name", "Length", "Status"};
  private static final int MAX_TRACK_NUMBER = 99;

  enum State {
    WAITING, RIPPING, DONE, FAILED
  }

  static final class Row {
    private final TocTrack track;
    private boolean selected = true;
    private String artistName = "";
    private int trackNumber;
    private String songName = "";
    private State state = State.WAITING;
    private int percent;
    private String error = "";

    private Row(TocTrack track) {
      this.track = track;
      this.trackNumber = track.number();
    }

    int discTrackNumber() {
      return track.number();
    }

    String error() {
      return error;
    }
  }

  private final transient List<Row> rows = new ArrayList<>();

  void setDisc(DiscToc toc) {
    rows.clear();
    if (toc != null) {
      toc.audioTracks().forEach(track -> rows.add(new Row(track)));
    }
    fireTableDataChanged();
  }

  /** Fills in the names of a release; tracks it does not list are left blank. */
  void setNames(DiscReleaseDto release) {
    for (Row row : rows) {
      DiscTrackDto match = release.tracks().stream()
          .filter(track -> track.trackNumber() == row.discTrackNumber()).findFirst().orElse(null);
      row.artistName = match == null ? release.artistName() : match.artistName();
      row.songName = match == null ? "" : match.songName();
      row.trackNumber = row.discTrackNumber();
    }
    fireTableDataChanged();
  }

  void clearNames(String artistName) {
    for (Row row : rows) {
      row.artistName = artistName;
      row.songName = "";
      row.trackNumber = row.discTrackNumber();
    }
    fireTableDataChanged();
  }

  void setArtistOnAll(String artistName) {
    rows.forEach(row -> row.artistName = artistName);
    fireTableDataChanged();
  }

  Row row(int index) {
    return rows.get(index);
  }

  // ── Rip state ───────────────────────────────────────────────────────────

  /** Makes failed tracks eligible again. */
  void retryFailed() {
    rows.stream().filter(row -> row.state == State.FAILED).forEach(row -> setState(row,
        State.WAITING, ""));
  }

  /** The next selected track that has not been tried yet, or null. */
  Row nextToRip() {
    return rows.stream().filter(row -> row.selected && row.state == State.WAITING).findFirst()
        .orElse(null);
  }

  void setState(Row row, State state, String error) {
    row.state = state;
    row.percent = 0;
    row.error = error;
    fireStatusChanged(row);
  }

  boolean isRipping(Row row) {
    return row.state == State.RIPPING;
  }

  void setPercent(Row row, int percent) {
    row.percent = percent;
    fireStatusChanged(row);
  }

  private void fireStatusChanged(Row row) {
    int index = rows.indexOf(row);
    if (index >= 0) {
      fireTableCellUpdated(index, COLUMN_STATUS);
    }
  }

  boolean hasRippedTracks() {
    return rows.stream().anyMatch(row -> row.state == State.DONE);
  }

  long failedCount() {
    return rows.stream().filter(row -> row.selected && row.state == State.FAILED).count();
  }

  /** Progress over all selected tracks, by length. */
  int overallPercent() {
    long total = 0;
    long done = 0;
    for (Row row : rows) {
      if (row.selected) {
        total += row.track.sectorCount();
        done += row.track.sectorCount() * (row.state == State.DONE ? 100L : row.percent) / 100;
      }
    }
    return total == 0 ? 0 : (int) (done * 100 / total);
  }

  /** The name the track's file will get in the library. */
  String fileName(int index) {
    Row row = rows.get(index);
    return LibraryNames.songFileName(row.artistName, row.trackNumber, row.songName);
  }

  // ── Results ─────────────────────────────────────────────────────────────

  List<String> selectedArtists() {
    return rows.stream().filter(row -> row.selected).map(row -> row.artistName).toList();
  }

  /** What has to be corrected in the track list, or null if nothing. */
  String problem() {

    List<Row> selected = rows.stream().filter(row -> row.selected).toList();
    if (selected.isEmpty()) {
      return "Select at least one track.";
    }
    Set<Integer> numbers = new HashSet<>();
    for (Row row : selected) {
      if (row.artistName.isBlank() || row.songName.isBlank()) {
        return "Track " + row.discTrackNumber() + " needs a song artist and a song name.";
      }
      if (!numbers.add(row.trackNumber)) {
        return "Two tracks have the number " + row.trackNumber + ".";
      }
    }
    return null;
  }

  /** Whether every selected track has been ripped. */
  boolean allRipped() {
    return rows.stream().anyMatch(row -> row.selected)
        && rows.stream().allMatch(row -> !row.selected || row.state == State.DONE);
  }

  /** How far the rip is, in words. */
  String progressText() {

    long selected = rows.stream().filter(row -> row.selected).count();
    long done = rows.stream().filter(row -> row.selected && row.state == State.DONE).count();
    for (int i = 0; i < rows.size(); i++) {
      if (rows.get(i).state == State.RIPPING) {
        return "Ripping track " + (done + 1) + " of " + selected + ": " + fileName(i);
      }
    }
    return done + " of " + selected + (selected == 1 ? " track" : " tracks") + " ripped";
  }

  List<RippedTrackDto> rippedTracks() {
    return rows.stream().filter(row -> row.selected && row.state == State.DONE)
        .map(row -> new RippedTrackDto(row.discTrackNumber(), row.trackNumber,
            row.artistName.strip(), row.songName.strip()))
        .toList();
  }

  // ── Table ───────────────────────────────────────────────────────────────

  @Override
  public int getRowCount() {
    return rows == null ? 0 : rows.size();
  }

  @Override
  public int getColumnCount() {
    return COLUMN_NAMES.length;
  }

  @Override
  public String getColumnName(int column) {
    return COLUMN_NAMES[column];
  }

  @Override
  public Class<?> getColumnClass(int column) {
    return column == COLUMN_RIP ? Boolean.class : Object.class;
  }

  @Override
  public boolean isCellEditable(int row, int column) {
    return column <= COLUMN_SONG;
  }

  @Override
  public Object getValueAt(int rowIndex, int column) {
    Row row = rows.get(rowIndex);
    return switch (column) {
      case COLUMN_RIP -> row.selected;
      case COLUMN_ARTIST -> row.artistName;
      case COLUMN_TRACK -> String.format("%02d", row.trackNumber);
      case COLUMN_SONG -> row.songName;
      case COLUMN_LENGTH -> formatLength(row.track.lengthSeconds());
      default -> switch (row.state) {
        case WAITING -> row.selected ? "Waiting" : "Not selected";
        case RIPPING -> "Ripping " + row.percent + "%";
        case DONE -> "Done";
        case FAILED -> "Failed";
      };
    };
  }

  @Override
  public void setValueAt(Object value, int rowIndex, int column) {
    Row row = rows.get(rowIndex);
    String text = String.valueOf(value).strip();
    switch (column) {
      case COLUMN_RIP -> row.selected = Boolean.TRUE.equals(value);
      case COLUMN_ARTIST -> row.artistName = text;
      case COLUMN_SONG -> row.songName = text;
      case COLUMN_TRACK -> {
        // Anything but a track number leaves the old value in place.
        if (text.matches("\\d{1,2}") && Integer.parseInt(text) >= 1
            && Integer.parseInt(text) <= MAX_TRACK_NUMBER) {
          row.trackNumber = Integer.parseInt(text);
        }
      }
      default -> {
        return;
      }
    }
    fireTableRowsUpdated(rowIndex, rowIndex);
  }

  static String formatLength(int seconds) {
    return String.format("%d:%02d", seconds / 60, seconds % 60);
  }
}
