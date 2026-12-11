package com.djt.jukeanator_engine.domain.user.dto;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One row of a patron's Transaction History in the Web/Mobile UI: either an Add Funds purchase
 * ({@link Type#FUNDS_ADDED}, from {@code UserAddFundsTransactionEntity}) or a spend of credits
 * (from {@code UserSongCreditUsageEntity}).
 *
 * <p>{@code credits} is signed: positive for a purchase (credits awarded plus bonus credits),
 * negative for a spend. {@code amountUsd}, {@code paymentSource} and {@code bonusCredits} apply to
 * purchases only; {@code albumId}, {@code songId}, {@code songName} and {@code artistName} to
 * song plays only ({@code songName}, {@code artistName}, {@code albumName} and {@code artistId} are
 * {@code null} when the song is no longer in the location's library).
 *
 * @author tmyers
 */
public record TransactionHistoryEntryDto(Type type, Instant timestamp, Integer locationId,
    String locationName, int credits, int bonusCredits, BigDecimal amountUsd,
    String paymentSource, Integer albumId, Integer songId, String songName, String artistName,
    String albumName, Integer artistId, int resultingBalance) {

  public enum Type {
    FUNDS_ADDED,
    SONG_PLAY,
    QUEUE_CHANGE,
    ADJUSTMENT
  }
}
