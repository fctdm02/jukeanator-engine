package com.djt.jukeanator_engine.domain.cdripper.service.utils;

import java.io.Closeable;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Path;
import de.sciss.jump3r.mp3.BitStream;
import de.sciss.jump3r.mp3.GainAnalysis;
import de.sciss.jump3r.mp3.GetAudio;
import de.sciss.jump3r.mp3.ID3Tag;
import de.sciss.jump3r.mp3.Lame;
import de.sciss.jump3r.mp3.LameGlobalFlags;
import de.sciss.jump3r.mp3.MPEGMode;
import de.sciss.jump3r.mp3.Parse;
import de.sciss.jump3r.mp3.Presets;
import de.sciss.jump3r.mp3.Quantize;
import de.sciss.jump3r.mp3.QuantizePVT;
import de.sciss.jump3r.mp3.Reservoir;
import de.sciss.jump3r.mp3.Takehiro;
import de.sciss.jump3r.mp3.VBRTag;
import de.sciss.jump3r.mp3.Version;
import de.sciss.jump3r.mpg.Common;
import de.sciss.jump3r.mpg.Interface;
import de.sciss.jump3r.mpg.MPGLib;

/**
 * Encodes CD audio (16-bit little-endian stereo, 44.1 kHz) to a 320 kbps constant bit rate MP3 with
 * jump3r, a pure Java port of LAME.
 *
 * <p>
 * Uses the jump3r modules directly rather than its {@code LameEncoder} wrapper, which leaves the
 * file's first (information) frame blank. That frame tells players how much encoder padding to
 * skip, so tracks that run into each other play without a gap.
 */
public final class Mp3TrackEncoder implements Closeable {

  public static final int BIT_RATE = 320;

  private static final int SAMPLE_RATE = 44_100;
  private static final int BYTES_PER_SAMPLE_PAIR = 4;
  /** LAME's scale runs from 0 (best, slowest) to 9; 3 is its own choice for 320 kbps. */
  private static final int QUALITY = 3;

  private final Lame lame = new Lame();
  private final VBRTag infoFrame = new VBRTag();
  private final ID3Tag id3 = new ID3Tag();
  private final LameGlobalFlags flags;
  private final RandomAccessFile output;

  public Mp3TrackEncoder(Path mp3File) throws IOException {

    wireModules();

    flags = lame.lame_init();
    flags.num_channels = 2;
    flags.in_samplerate = SAMPLE_RATE;
    flags.out_samplerate = SAMPLE_RATE;
    flags.brate = BIT_RATE;
    flags.mode = MPEGMode.JOINT_STEREO;
    flags.quality = QUALITY;
    flags.findReplayGain = false;
    id3.id3tag_init(flags);
    // Tags are written afterwards with jaudiotagger, once the operator has settled the names.
    flags.write_id3tag_automatic = false;
    if (lame.lame_init_params(flags) < 0) {
      throw new IOException("The MP3 encoder could not be started");
    }

    output = new RandomAccessFile(mp3File.toFile(), "rw");
    output.setLength(0);
  }

  private void wireModules() {

    GetAudio getAudio = new GetAudio();
    GainAnalysis gainAnalysis = new GainAnalysis();
    BitStream bitStream = new BitStream();
    Presets presets = new Presets();
    QuantizePVT quantizePvt = new QuantizePVT();
    Quantize quantize = new Quantize();
    Version version = new Version();
    Reservoir reservoir = new Reservoir();
    Takehiro takehiro = new Takehiro();
    Parse parse = new Parse();
    MPGLib mpgLib = new MPGLib();
    Interface mpgInterface = new Interface();
    Common common = new Common();

    lame.setModules(gainAnalysis, bitStream, presets, quantizePvt, quantize, infoFrame, version,
        id3, mpgLib);
    bitStream.setModules(gainAnalysis, mpgLib, version, infoFrame);
    id3.setModules(bitStream, version);
    presets.setModules(lame);
    quantize.setModules(bitStream, reservoir, quantizePvt, takehiro);
    quantizePvt.setModules(takehiro, reservoir, lame.enc.psy);
    reservoir.setModules(bitStream);
    takehiro.setModules(quantizePvt);
    infoFrame.setModules(lame, bitStream, version);
    getAudio.setModules(parse, mpgLib);
    parse.setModules(version, id3, presets);
    mpgLib.setModules(mpgInterface, common);
    mpgInterface.setModules(infoFrame, common);
  }

  /** @param length number of bytes of {@code pcm} to encode; a multiple of 4 */
  public void write(byte[] pcm, int length) throws IOException {

    int samples = length / BYTES_PER_SAMPLE_PAIR;
    int[] left = new int[samples];
    int[] right = new int[samples];
    for (int i = 0; i < samples; i++) {
      int at = i * BYTES_PER_SAMPLE_PAIR;
      // LAME takes full-scale 32-bit samples.
      left[i] = (pcm[at] & 0xFF) << 16 | pcm[at + 1] << 24;
      right[i] = (pcm[at + 2] & 0xFF) << 16 | pcm[at + 3] << 24;
    }
    // LAME's documented worst case for one call.
    byte[] encoded = new byte[samples * 5 / 4 + 7200];
    int written =
        lame.lame_encode_buffer_int(flags, left, right, samples, encoded, 0, encoded.length);
    if (written < 0) {
      throw new IOException("The MP3 encoder failed (code " + written + ")");
    }
    output.write(encoded, 0, written);
  }

  /** Writes the last frames and the information frame. Call once, before {@link #close()}. */
  public void finish() throws IOException {

    byte[] encoded = new byte[Lame.LAME_MAXMP3BUFFER];
    int written = lame.lame_encode_flush(flags, encoded, 0, encoded.length);
    if (written < 0) {
      throw new IOException("The MP3 encoder failed (code " + written + ")");
    }
    output.write(encoded, 0, written);
    if (infoFrame.putVbrTag(flags, output) < 0) {
      throw new IOException("The MP3 information frame could not be written");
    }
  }

  @Override
  public void close() throws IOException {
    lame.lame_close(flags);
    output.close();
  }
}
