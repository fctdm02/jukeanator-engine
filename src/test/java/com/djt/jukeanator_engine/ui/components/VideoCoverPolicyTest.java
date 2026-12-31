package com.djt.jukeanator_engine.ui.components;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class VideoCoverPolicyTest {

  private static final long IDLE = VideoCoverPolicy.IDLE_MS;
  private final VideoCoverPolicy policy = new VideoCoverPolicy(0);

  @Test
  void aVideoCoversAnIdleScreenAtOnce_andLeavesItWhenItEnds() {

    assertFalse(policy.update(0, false));
    policy.setVideoPlaying(true);
    assertTrue(policy.update(0, false));
    policy.setVideoPlaying(false);
    assertFalse(policy.update(1, false));
  }

  @Test
  void aVideoWaitsWhileSomeoneUsesTheScreen() {

    policy.activity(1000);
    policy.setVideoPlaying(true);
    assertFalse(policy.update(1000, false));
    policy.activity(20_000);
    assertFalse(policy.update(20_000 + IDLE - 1, false));
    assertTrue(policy.update(20_000 + IDLE, false));
  }

  @Test
  void showHomeUncoversTheScreenUntilItIsIdle_orShowVideoIsPressed() {

    policy.setVideoPlaying(true);
    policy.update(0, false);

    policy.showHome(5000);
    assertFalse(policy.update(5000, false));
    policy.showVideo();
    assertTrue(policy.update(6000, false));

    policy.showHome(7000);
    assertFalse(policy.update(7000 + IDLE - 1, false));
    assertTrue(policy.update(7000 + IDLE, false));
  }

  @Test
  void neverCoversWhatBlocksIt() {

    policy.setVideoPlaying(true);
    assertFalse(policy.update(0, true));
    policy.showVideo();
    assertFalse(policy.update(1, true));
    assertTrue(policy.update(2, false));
  }

  @Test
  void theNextVideoStaysOnScreen() {

    policy.setVideoPlaying(true);
    policy.update(0, false);
    policy.activity(100);
    policy.setVideoPlaying(true);
    assertTrue(policy.update(200, false));
  }
}
