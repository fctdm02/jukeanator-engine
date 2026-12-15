package com.jukeanator.app;

import android.os.Bundle;
import com.getcapacitor.BridgeActivity;
import com.jukeanator.app.streamplayer.StreamPlayerPlugin;

public class MainActivity extends BridgeActivity {

  @Override
  public void onCreate(Bundle savedInstanceState) {
    // Plugins kept inside this app (not npm packages) are registered here, before the bridge
    // starts. StreamPlayer: Stream to Device's native player.
    registerPlugin(StreamPlayerPlugin.class);
    super.onCreate(savedInstanceState);
  }
}
