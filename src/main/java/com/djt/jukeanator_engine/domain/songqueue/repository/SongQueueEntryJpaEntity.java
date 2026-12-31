package com.djt.jukeanator_engine.domain.songqueue.repository;

import java.time.Instant;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import com.djt.jukeanator_engine.domain.songqueue.dto.AddSongToQueueRequest;
import com.djt.jukeanator_engine.domain.songqueue.dto.SongIdentifier;

/**
 * Flat JPA persistence row for the {@code song_queue} table -- see {@link
 * SongQueueRepositoryJpaImpl}'s class javadoc for why {@link
 * com.djt.jukeanator_engine.domain.songqueue.model.SongQueueEntryEntity} isn't JPA-mapped
 * directly. Reuses {@link SongIdentifier} (already {@code @Embeddable}, and already used by {@code
 * UserEntity.songPlayHistory}/{@code PlaylistEntity.songs}) for the {@code (locationId, albumId,
 * songId)} triple rather than duplicating those three columns here.
 *
 * @author tmyers
 */
@Entity
@Table(name = "song_queue")
public class SongQueueEntryJpaEntity {

  /**
   * Ids reserved per trip to {@link #SONG_QUEUE_SEQUENCE}. Each trip is its own committed
   * transaction, and on MySQL every commit waits for the disk, so this is sized well above a
   * typical queue: most saves then need no trip at all and commit only once. Ids are used up at
   * the same rate whatever this is (the reserved block lasts across saves); at most one block is
   * left unused per restart. Changing it requires a migration that moves {@code next_val} past
   * every id already handed out (see V9__song_queue_seq_larger_blocks.sql).
   */
  static final int ID_ALLOCATION_SIZE = 1000;

  /** Rows per JDBC batch when the repository re-inserts the queue. */
  static final int INSERT_BATCH_SIZE = 50;

  /**
   * Own id counter (table, created by V8__song_queue_seq.sql), not the shared {@code
   * persistent_identity_seq}: storeAggregateRoot re-inserts the whole queue on every change, and
   * reserving {@link #ID_ALLOCATION_SIZE} ids per trip, rather than one per row, cuts the database
   * round trips (and commits) for a 200-song queue from about 400 to usually none.
   */
  static final String SONG_QUEUE_SEQUENCE = "song_queue_seq";

  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = SONG_QUEUE_SEQUENCE)
  @SequenceGenerator(name = SONG_QUEUE_SEQUENCE, sequenceName = SONG_QUEUE_SEQUENCE,
      allocationSize = ID_ALLOCATION_SIZE)
  @Column(name = "persistent_identity")
  private Integer persistentIdentity;

  @Embedded
  private SongIdentifier songIdentifier;

  @Column(name = "username", nullable = false)
  private String username;

  @Column(name = "priority", nullable = false)
  private Integer priority;

  @Column(name = "queued_at_time", nullable = false)
  private Instant queuedAtTime;

  /** Karaoke only; null if not given. */
  @Column(name = "singer_name", length = AddSongToQueueRequest.MAX_SINGER_NAME_LENGTH)
  private String singerName;

  // Explicit persisted order: a queue entry has no identity of its own to diff against previously
  // persisted rows (unlike UserEntity's unique email address), and its position in the list can
  // change independent of priority/queuedAtTime (moveSongUpInQueue/moveSongDownInQueue,
  // randomizeQueue), so SongQueueRepositoryJpaImpl records the in-memory list index directly
  // rather than trying to recompute order from other fields on load.
  @Column(name = "queue_order", nullable = false)
  private Integer queueOrder;

  @CreationTimestamp
  @Column(name = "date_added", nullable = false, updatable = false)
  private Instant dateAdded;

  @UpdateTimestamp
  @Column(name = "date_updated", nullable = false)
  private Instant dateUpdated;

  protected SongQueueEntryJpaEntity() {} // for JPA

  public SongQueueEntryJpaEntity(SongIdentifier songIdentifier, String username, Integer priority,
      Instant queuedAtTime, Integer queueOrder, String singerName) {
    this.songIdentifier = songIdentifier;
    this.username = username;
    this.priority = priority;
    this.queuedAtTime = queuedAtTime;
    this.queueOrder = queueOrder;
    this.singerName = singerName;
  }

  public Integer getPersistentIdentity() {
    return persistentIdentity;
  }

  public SongIdentifier getSongIdentifier() {
    return songIdentifier;
  }

  public String getUsername() {
    return username;
  }

  public Integer getPriority() {
    return priority;
  }

  public Instant getQueuedAtTime() {
    return queuedAtTime;
  }

  public String getSingerName() {
    return singerName;
  }

  public Integer getQueueOrder() {
    return queueOrder;
  }

  public Instant getDateAdded() {
    return dateAdded;
  }

  public Instant getDateUpdated() {
    return dateUpdated;
  }
}
