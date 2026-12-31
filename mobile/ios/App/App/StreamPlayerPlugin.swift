import AVFoundation
import Capacitor
import Foundation
import MediaPlayer
import UIKit

/// Stream to Device in the phone app: the Web UI (app.js, "Native player") starts and stops this
/// player, which plays the jukebox's current song with iOS background audio, so it keeps playing
/// with the screen locked or another app in front. Registered in JukeANatorBridgeViewController.
///
/// Methods: start({serverUrl, locationId, token, tokenExpiresAt, coverArtUrlTemplate}), stop(),
/// sync(), getPosition() returning {songKey, positionMs, playing, status} (status: the last
/// streamStatus answer), getLog() returning {entries}, clearLog(). The same behaviour as the Android
/// StreamPlayerService (mobile/android/.../streamplayer).
@objc(StreamPlayerPlugin)
public class StreamPlayerPlugin: CAPPlugin, CAPBridgedPlugin {
    public let identifier = "StreamPlayerPlugin"
    public let jsName = "StreamPlayer"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "start", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "stop", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "sync", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getPosition", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getLog", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "clearLog", returnType: CAPPluginReturnPromise),
    ]

    @objc func start(_ call: CAPPluginCall) {
        guard let serverUrl = call.getString("serverUrl"), !serverUrl.isEmpty,
              let locationId = call.getInt("locationId"),
              let token = call.getString("token"), !token.isEmpty else {
            call.reject("serverUrl, locationId and token are required")
            return
        }
        var trimmed = serverUrl
        while trimmed.hasSuffix("/") { trimmed.removeLast() }
        let settings = StreamSettings(serverUrl: trimmed, locationId: locationId, token: token,
                                      coverArtUrlTemplate: call.getString("coverArtUrlTemplate"))
        DispatchQueue.main.async {
            StreamPlayer.shared.start(settings)
            call.resolve()
        }
    }

    @objc func stop(_ call: CAPPluginCall) {
        DispatchQueue.main.async {
            StreamPlayer.shared.stop(reason: "stopped by the app")
            call.resolve()
        }
    }

    @objc func sync(_ call: CAPPluginCall) {
        DispatchQueue.main.async {
            StreamPlayer.shared.pollSoon()
            call.resolve()
        }
    }

    /// What plays and where, so the Web UI can show a video or karaoke lyrics in step with the
    /// sound.
    @objc func getPosition(_ call: CAPPluginCall) {
        DispatchQueue.main.async {
            call.resolve(StreamPlayer.shared.position())
        }
    }

    @objc func getLog(_ call: CAPPluginCall) {
        call.resolve(["entries": StreamPlayerLog.entries()])
    }

    @objc func clearLog(_ call: CAPPluginCall) {
        StreamPlayerLog.clear()
        call.resolve()
    }
}

/// What start() passes to the player.
struct StreamSettings {
    let serverUrl: String
    let locationId: Int
    let token: String
    /// Cover art address with {albumId} to replace, or nil.
    let coverArtUrlTemplate: String?

    func sameJukebox(_ other: StreamSettings?) -> Bool {
        guard let other = other else { return false }
        return serverUrl == other.serverUrl && locationId == other.locationId
    }
}

/// The player's log: the last 150 lines, each starting with the time (HH:mm:ss). The Web UI
/// merges it into Settings > Stream log and Send Log to Server.
enum StreamPlayerLog {
    private static let max = 150
    private static var lines: [String] = []
    private static let lock = NSLock()
    private static let formatter: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "HH:mm:ss"
        return f
    }()

    static func add(_ message: String) {
        lock.lock()
        defer { lock.unlock() }
        lines.append("\(formatter.string(from: Date())) \(message)")
        if lines.count > max { lines.removeFirst(lines.count - max) }
    }

    static func entries() -> [String] {
        lock.lock()
        defer { lock.unlock() }
        return lines
    }

    static func clear() {
        lock.lock()
        defer { lock.unlock() }
        lines.removeAll()
    }
}

/// Follows the jukebox by itself, without the Web UI (whose JavaScript iOS suspends in the
/// background): polls GET .../song-player/streamStatus?st=<token> every 10 seconds, and every 1.5
/// seconds near a song's end or while waiting for the jukebox's next song; a new song loads GET
/// .../song-player/nowPlayingAudio at the jukebox's position. streamStatus also hands out a fresh
/// token before the current one expires.
///
/// Pausing on the lock screen or Control Center (or an interruption such as a call, or
/// headphones unplugged) silences only this phone, and polling stops until play is pressed, which
/// resyncs with the jukebox. The jukebox pausing or stopping pauses this phone.
///
/// iOS suspends an app whose audio has stopped, so the moment between two songs is kept short:
/// polling is fast near a song's end, and a background task keeps the app running while it waits
/// for the jukebox's next song.
/// Main thread only.
final class StreamPlayer: NSObject {
    static let shared = StreamPlayer()

    private static let pollSeconds = 10.0
    private static let pollFastSeconds = 1.5
    private static let retrySeconds = 5.0
    private static let errorRetrySeconds = 2.0
    private static let nearEndSeconds: Int64 = 5
    private static let maxDriftSeconds = 2.0
    /// After the jukebox stops, poll fast for this long: it is usually between two songs.
    private static let betweenSongsSeconds = 20.0

    private let player = AVPlayer()
    private var settings: StreamSettings?
    private var token: String?
    /// The song the player holds (albumId_songId), or nil.
    private var currentKey: String?
    /// The song that just ended here; wait for the jukebox's next one instead of reloading it.
    private var endedKey: String?
    /// Paused on the phone (lock screen, Control Center, interruption, headphones).
    private var listenerPaused = false
    /// The pause came from an audio interruption, not from the listener's own pause button: play
    /// again when it ends, or when the app comes back to the front.
    private var pausedByInterruption = false
    /// Whether the jukebox is playing, as of the last poll.
    private var shouldPlay = false
    private var pollWork: DispatchWorkItem?
    private var pollInFlight = false
    private var lastJukeboxStatus: String?
    /// The last streamStatus answer, for position().
    private var lastStatus: [String: Any]?
    /// When the jukebox was first seen with nothing playing, or nil.
    private var jukeboxIdleSince: Date?
    private var itemStatusObservation: NSKeyValueObservation?
    private var backgroundTask: UIBackgroundTaskIdentifier = .invalid
    private var nowPlaying: [String: Any] = [:]
    private let session = URLSession(configuration: {
        let c = URLSessionConfiguration.default
        c.timeoutIntervalForRequest = 8
        c.requestCachePolicy = .reloadIgnoringLocalCacheData
        return c
    }())

    private override init() {
        super.init()
        player.automaticallyWaitsToMinimizeStalling = true
        let center = NotificationCenter.default
        center.addObserver(self, selector: #selector(itemEnded(_:)),
                           name: .AVPlayerItemDidPlayToEndTime, object: nil)
        center.addObserver(self, selector: #selector(itemFailed(_:)),
                           name: .AVPlayerItemFailedToPlayToEndTime, object: nil)
        center.addObserver(self, selector: #selector(audioInterrupted(_:)),
                           name: AVAudioSession.interruptionNotification, object: nil)
        center.addObserver(self, selector: #selector(audioRouteChanged(_:)),
                           name: AVAudioSession.routeChangeNotification, object: nil)
        setUpRemoteCommands()
    }

    // MARK: Called by the plugin

    func start(_ newSettings: StreamSettings) {
        let sameJukebox = newSettings.sameJukebox(settings)
        settings = newSettings
        token = newSettings.token
        if sameJukebox {
            // The app came back to the front or started again: keep playing, just check now.
            if listenerPaused && pausedByInterruption {
                activateAudioSession()
                playForListener(reason: "back in the app after an interruption")
            } else {
                pollNow()
            }
            return
        }
        StreamPlayerLog.add("start: \(newSettings.serverUrl), location \(newSettings.locationId)")
        do {
            try AVAudioSession.sharedInstance().setCategory(.playback, mode: .default)
            try AVAudioSession.sharedInstance().setActive(true)
        } catch {
            StreamPlayerLog.add("audio session error: \(error.localizedDescription)")
        }
        currentKey = nil
        endedKey = nil
        listenerPaused = false
        shouldPlay = false
        player.pause()
        player.replaceCurrentItem(with: nil)
        pollNow()
    }

    func stop(reason: String) {
        guard settings != nil else { return }
        StreamPlayerLog.add("stop: \(reason)")
        settings = nil
        token = nil
        lastStatus = nil
        currentKey = nil
        endedKey = nil
        shouldPlay = false
        pollWork?.cancel()
        pollWork = nil
        itemStatusObservation = nil
        player.pause()
        player.replaceCurrentItem(with: nil)
        nowPlaying = [:]
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
        endBackgroundTask()
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }

    /// See StreamPlayerPlugin.getPosition.
    func position() -> [String: Any] {
        guard settings != nil else { return [:] }
        var result: [String: Any] = [:]
        if let key = currentKey, player.currentItem?.status == .readyToPlay {
            let seconds = player.currentTime().seconds
            result["songKey"] = key
            result["positionMs"] = seconds.isFinite ? Int(seconds * 1000) : 0
            result["playing"] = player.timeControlStatus == .playing
        }
        if let status = lastStatus { result["status"] = status }
        return result
    }

    /// A hint from the Web UI (e.g. the jukebox changed songs): check now rather than later.
    func pollSoon() {
        if settings != nil && !listenerPaused { pollNow() }
    }

    // MARK: Polling the jukebox

    private func pollNow() {
        schedulePoll(after: 0)
    }

    private func schedulePoll(after seconds: Double) {
        pollWork?.cancel()
        guard settings != nil, !listenerPaused else { return }
        let work = DispatchWorkItem { [weak self] in self?.poll() }
        pollWork = work
        DispatchQueue.main.asyncAfter(deadline: .now() + seconds, execute: work)
    }

    private func poll() {
        guard let settings = settings, !listenerPaused, !pollInFlight else { return }
        let st = encode(token ?? "")
        guard let url = URL(string: "\(settings.serverUrl)/api/locations/\(settings.locationId)"
                                + "/song-player/streamStatus?st=\(st)") else {
            stop(reason: "bad server address")
            return
        }
        pollInFlight = true
        let sentAt = Date()
        session.dataTask(with: url) { [weak self] data, response, error in
            let oneWay = Date().timeIntervalSince(sentAt) / 2
            DispatchQueue.main.async {
                guard let self = self else { return }
                self.pollInFlight = false
                guard self.settings?.sameJukebox(settings) == true else { return }
                self.handleStatus(data: data, response: response, error: error, oneWay: oneWay)
            }
        }.resume()
    }

    private func handleStatus(data: Data?, response: URLResponse?, error: Error?,
                              oneWay: TimeInterval) {
        let code = (response as? HTTPURLResponse)?.statusCode ?? 0
        if code == 403 {
            let body = data.flatMap { String(data: $0, encoding: .utf8) } ?? ""
            StreamPlayerLog.add("refused by the server (\(body))")
            stop(reason: "refused by the server")
            return
        }
        guard code == 200, let data = data,
              let json = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else {
            StreamPlayerLog.add("status check failed: "
                                + (error?.localizedDescription ?? "HTTP \(code)"))
            schedulePoll(after: StreamPlayer.retrySeconds)
            return
        }

        lastStatus = json
        if let newToken = json["token"] as? String {
            token = newToken
            StreamPlayerLog.add("token renewed")
        }
        let status = json["status"] as? String
        let key = json["songKey"] as? String
        let elapsed = (json["elapsedSeconds"] as? NSNumber)?.int64Value
        let total = (json["totalSeconds"] as? NSNumber)?.int64Value
        if let status = status, status != lastJukeboxStatus {
            StreamPlayerLog.add("jukebox \(status)")
            lastJukeboxStatus = status
        }
        let playing = status == "PLAYING"
        let paused = status == "PAUSED"

        if let ended = endedKey, key == nil || key == ended || !(playing || paused) {
            // This phone finished the song a moment before the jukebox moved on.
            schedulePoll(after: StreamPlayer.pollFastSeconds)
            return
        }
        guard let songKey = key, playing || paused else {
            if shouldPlay {
                StreamPlayerLog.add("nothing playing on the jukebox: pausing")
                // Usually the moment between two songs, when the jukebox stops before this phone
                // has finished the song: keep running for the next one, since iOS suspends an app
                // whose audio has stopped.
                beginBackgroundTask()
            }
            shouldPlay = false
            player.pause()
            updateNowPlayingRate()
            // Check often at first, so the next song is not joined several seconds late.
            let now = Date()
            if jukeboxIdleSince == nil { jukeboxIdleSince = now }
            let betweenSongs = now.timeIntervalSince(jukeboxIdleSince ?? now)
                < StreamPlayer.betweenSongsSeconds
            schedulePoll(after: betweenSongs ? StreamPlayer.pollFastSeconds : StreamPlayer.pollSeconds)
            return
        }
        jukeboxIdleSince = nil

        let jukeboxSeconds = Double(elapsed ?? 0) + (playing ? oneWay : 0)
        shouldPlay = playing
        if songKey != currentKey {
            loadSong(json, key: songKey, at: jukeboxSeconds, total: total)
        } else if player.currentItem?.status == .readyToPlay {
            let here = player.currentTime().seconds
            if here.isFinite && abs(here - jukeboxSeconds) > StreamPlayer.maxDriftSeconds {
                StreamPlayerLog.add("resync \(Int(here))s to \(Int(jukeboxSeconds))s")
                player.seek(to: CMTime(seconds: jukeboxSeconds, preferredTimescale: 1000))
            }
            applyPlayState()
        }

        let nearEnd = total != nil && elapsed != nil && total! - elapsed! <= StreamPlayer.nearEndSeconds
        schedulePoll(after: nearEnd ? StreamPlayer.pollFastSeconds : StreamPlayer.pollSeconds)
    }

    private func loadSong(_ json: [String: Any], key: String, at seconds: Double, total: Int64?) {
        guard let settings = settings else { return }
        let songName = json["songName"] as? String
        StreamPlayerLog.add("load \(songName ?? key) at \(Int(seconds))s")
        currentKey = key
        endedKey = nil

        let urlString = "\(settings.serverUrl)/api/locations/\(settings.locationId)"
            + "/song-player/nowPlayingAudio?st=\(encode(token ?? ""))&k=\(encode(key))"
        guard let url = URL(string: urlString) else { return }
        let item = AVPlayerItem(url: url)
        let loadedAt = Date()
        itemStatusObservation = item.observe(\.status, options: [.new]) { [weak self] item, _ in
            DispatchQueue.main.async {
                guard let self = self, self.player.currentItem === item else { return }
                switch item.status {
                case .readyToPlay:
                    self.itemStatusObservation = nil
                    // Where the jukebox is now: its position plus the time spent loading.
                    let target = seconds + (self.shouldPlay ? Date().timeIntervalSince(loadedAt) : 0)
                    self.player.seek(to: CMTime(seconds: target, preferredTimescale: 1000)) { _ in
                        DispatchQueue.main.async { self.applyPlayState() }
                    }
                case .failed:
                    self.itemStatusObservation = nil
                    self.playbackFailed(item.error)
                default:
                    break
                }
            }
        }
        player.replaceCurrentItem(with: item)

        nowPlaying = [
            MPMediaItemPropertyTitle: songName ?? "",
            MPMediaItemPropertyArtist: json["artistName"] as? String ?? "",
            MPMediaItemPropertyAlbumTitle: json["albumName"] as? String ?? "",
        ]
        if let total = total { nowPlaying[MPMediaItemPropertyPlaybackDuration] = Double(total) }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nowPlaying
        if let albumId = (json["albumId"] as? NSNumber)?.intValue,
           let template = settings.coverArtUrlTemplate,
           let artUrl = URL(string: template.replacingOccurrences(of: "{albumId}",
                                                                   with: String(albumId))) {
            loadArtwork(artUrl, forKey: key)
        }
    }

    /// Plays or pauses to match the jukebox and the listener.
    private func applyPlayState() {
        if shouldPlay && !listenerPaused {
            if player.timeControlStatus == .paused { player.play() }
            endBackgroundTask()
        } else if player.timeControlStatus != .paused {
            player.pause()
        }
        updateNowPlayingRate()
    }

    private func playbackFailed(_ error: Error?) {
        guard settings != nil else { return }
        StreamPlayerLog.add("error: \(error?.localizedDescription ?? "unknown")")
        // Start the song again where the jukebox is, shortly.
        currentKey = nil
        schedulePoll(after: StreamPlayer.errorRetrySeconds)
    }

    // MARK: Player and audio session events

    @objc private func itemEnded(_ note: Notification) {
        DispatchQueue.main.async {
            guard self.settings != nil, (note.object as? AVPlayerItem) === self.player.currentItem
            else { return }
            StreamPlayerLog.add("ended")
            // Keep running while waiting for the jukebox's next song: iOS suspends an app whose
            // audio has stopped.
            self.beginBackgroundTask()
            self.endedKey = self.currentKey
            self.currentKey = nil
            self.pollNow()
        }
    }

    @objc private func itemFailed(_ note: Notification) {
        DispatchQueue.main.async {
            guard (note.object as? AVPlayerItem) === self.player.currentItem else { return }
            let error = note.userInfo?[AVPlayerItemFailedToPlayToEndTimeErrorKey] as? Error
            self.playbackFailed(error)
        }
    }

    @objc private func audioInterrupted(_ note: Notification) {
        guard let raw = note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt,
              let type = AVAudioSession.InterruptionType(rawValue: raw) else { return }
        let optionsRaw = note.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt ?? 0
        let reasonRaw = note.userInfo?[AVAudioSessionInterruptionReasonKey] as? UInt
        DispatchQueue.main.async {
            guard self.settings != nil else { return }
            let details = self.interruptionDetails(reasonRaw: reasonRaw)
            if type == .began {
                // A deliberate pause stays a deliberate pause.
                let alreadyPausedByListener = self.listenerPaused && !self.pausedByInterruption
                self.pauseForListener(reason: "interrupted: \(details)")
                self.pausedByInterruption = !alreadyPausedByListener
                return
            }
            let shouldResume = AVAudioSession.InterruptionOptions(rawValue: optionsRaw)
                .contains(.shouldResume)
            StreamPlayerLog.add("interruption ended: \(details), should resume \(shouldResume)")
            // Without "should resume" (e.g. a video app was paused or closed, the listener may
            // still be in it), stay paused: coming back to this app plays again.
            if shouldResume && self.listenerPaused && self.pausedByInterruption {
                self.activateAudioSession()
                self.playForListener(reason: "interruption ended")
            }
        }
    }

    /// What iOS says about an interruption, for the Stream log.
    private func interruptionDetails(reasonRaw: UInt?) -> String {
        let reason: String
        switch reasonRaw {
        case .none: reason = "none given"
        case .some(0): reason = "default"
        case .some(1): reason = "app was suspended"
        case .some(2): reason = "built-in mic muted"
        case .some(4): reason = "route disconnected"
        case .some(let other): reason = "\(other)"
        }
        let appState: String
        switch UIApplication.shared.applicationState {
        case .active: appState = "active"
        case .inactive: appState = "inactive"
        case .background: appState = "background"
        @unknown default: appState = "unknown"
        }
        let session = AVAudioSession.sharedInstance()
        return "reason \(reason), app \(appState), category \(session.category.rawValue), "
            + "other audio \(session.isOtherAudioPlaying)"
    }

    private func activateAudioSession() {
        do {
            try AVAudioSession.sharedInstance().setActive(true)
        } catch {
            StreamPlayerLog.add("audio session error: \(error.localizedDescription)")
        }
    }

    @objc private func audioRouteChanged(_ note: Notification) {
        guard let raw = note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt,
              AVAudioSession.RouteChangeReason(rawValue: raw) == .oldDeviceUnavailable else { return }
        DispatchQueue.main.async {
            // Headphones unplugged: AVPlayer has paused; stay paused until play is pressed.
            if self.settings != nil && !self.listenerPaused {
                self.pauseForListener(reason: "headphones disconnected")
            }
        }
    }

    private func pauseForListener(reason: String) {
        listenerPaused = true
        pausedByInterruption = false
        StreamPlayerLog.add("paused on the phone (\(reason))")
        pollWork?.cancel()
        player.pause()
        updateNowPlayingRate()
    }

    private func playForListener(reason: String) {
        listenerPaused = false
        pausedByInterruption = false
        StreamPlayerLog.add("\(reason): resync")
        pollNow()
        // Plays straight away if the jukebox is playing; the poll then corrects the position.
        applyPlayState()
    }

    // MARK: Lock screen and Control Center

    /// Only play and pause: the jukebox owns the queue.
    private func setUpRemoteCommands() {
        let center = MPRemoteCommandCenter.shared()
        center.playCommand.addTarget { [weak self] _ in
            guard let self = self, self.settings != nil else { return .noActionableNowPlayingItem }
            self.playForListener(reason: "play pressed on the phone")
            return .success
        }
        center.pauseCommand.addTarget { [weak self] _ in
            guard let self = self, self.settings != nil else { return .noActionableNowPlayingItem }
            self.pauseForListener(reason: "pause pressed")
            return .success
        }
        center.togglePlayPauseCommand.addTarget { [weak self] _ in
            guard let self = self, self.settings != nil else { return .noActionableNowPlayingItem }
            if self.listenerPaused {
                self.playForListener(reason: "play pressed on the phone")
            } else {
                self.pauseForListener(reason: "pause pressed")
            }
            return .success
        }
        center.nextTrackCommand.isEnabled = false
        center.previousTrackCommand.isEnabled = false
        center.skipForwardCommand.isEnabled = false
        center.skipBackwardCommand.isEnabled = false
        center.seekForwardCommand.isEnabled = false
        center.seekBackwardCommand.isEnabled = false
        center.changePlaybackPositionCommand.isEnabled = false
    }

    private func updateNowPlayingRate() {
        guard !nowPlaying.isEmpty else { return }
        let seconds = player.currentTime().seconds
        nowPlaying[MPNowPlayingInfoPropertyElapsedPlaybackTime] = seconds.isFinite ? seconds : 0
        nowPlaying[MPNowPlayingInfoPropertyPlaybackRate] =
            (shouldPlay && !listenerPaused) ? 1.0 : 0.0
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nowPlaying
    }

    private func loadArtwork(_ url: URL, forKey key: String) {
        session.dataTask(with: url) { [weak self] data, _, _ in
            guard let data = data, let image = UIImage(data: data) else { return }
            DispatchQueue.main.async {
                guard let self = self, self.currentKey == key else { return }
                self.nowPlaying[MPMediaItemPropertyArtwork] =
                    MPMediaItemArtwork(boundsSize: image.size) { _ in image }
                MPNowPlayingInfoCenter.default().nowPlayingInfo = self.nowPlaying
            }
        }.resume()
    }

    // MARK: Helpers

    private func beginBackgroundTask() {
        guard backgroundTask == .invalid else { return }
        backgroundTask = UIApplication.shared.beginBackgroundTask(withName: "StreamToDevice") {
            [weak self] in self?.endBackgroundTask()
        }
    }

    private func endBackgroundTask() {
        guard backgroundTask != .invalid else { return }
        UIApplication.shared.endBackgroundTask(backgroundTask)
        backgroundTask = .invalid
    }

    private func encode(_ value: String) -> String {
        var allowed = CharacterSet.urlQueryAllowed
        allowed.remove(charactersIn: "&=+?/")
        return value.addingPercentEncoding(withAllowedCharacters: allowed) ?? value
    }
}
