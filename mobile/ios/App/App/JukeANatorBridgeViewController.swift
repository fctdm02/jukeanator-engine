import Capacitor
import UIKit

/// The app's Capacitor view controller (see SceneDelegate). Plugins kept inside this app (not npm
/// packages) are registered here, before the web page loads. StreamPlayer: Stream to Device's
/// native player (StreamPlayerPlugin.swift).
class JukeANatorBridgeViewController: CAPBridgeViewController {
    override open func capacitorDidLoad() {
        bridge?.registerPluginInstance(StreamPlayerPlugin())
    }
}
