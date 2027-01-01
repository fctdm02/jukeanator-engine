(() => {
  // ── Server base URL ─────────────────────────────────────────────────────
  // Empty when the UI is served by the JukeANator server itself (paths stay same-origin, e.g.
  // "/api/..."). When the UI is bundled into a native mobile wrapper (Capacitor), js/config.js
  // sets apiBaseUrl to the master's absolute URL, and every REST call, the websocket, and every
  // server-hosted image (cover art, location logos, /images/...) is prefixed with it.
  //
  // Settings > Private Server URL overrides it on this device (localStorage 'serverUrl'), e.g. a
  // Professional customer's own jukebox at home. Changing it reloads the app, so API_BASE never
  // changes while the page is running.
  const SERVER_URL_KEY = 'serverUrl';
  const DEFAULT_SERVER_URL = ((window.JUKEANATOR_CONFIG && window.JUKEANATOR_CONFIG.apiBaseUrl) || '')
    .replace(/\/+$/, '');
  const API_BASE = (localStorage.getItem(SERVER_URL_KEY) || DEFAULT_SERVER_URL).replace(/\/+$/, '');

  // True inside the native iOS/Android app: Capacitor's native bridge defines window.Capacitor.
  const IN_NATIVE_APP = !!(window.Capacitor && window.Capacitor.isNativePlatform
    && window.Capacitor.isNativePlatform());

  // How long a server call may take before it fails as if offline, so a server that cannot be
  // reached (e.g. a Private Server URL at home, used away from home) never leaves a screen
  // waiting for the operating system's own network timeout.
  const API_TIMEOUT_MS = 30000;
  // How long the startup check waits for the server before showing "Can't reach".
  const PROBE_TIMEOUT_MS = 8000;
  const timeoutSignal = ms => (AbortSignal.timeout ? AbortSignal.timeout(ms) : undefined);
  // True while the "Can't reach" screen stands in for the app (see the startup code at the end).
  let serverUnreachable = false;

  // Cover art <img> onerror handlers call this first. A load that fails once (a dropped mobile
  // request, or the server restarting during a deploy) is retried a single time after a short
  // delay before the handler falls back to its placeholder. Returns true while that retry is
  // pending, so the handler stops there. Global because inline onerror attributes run in the
  // window scope, not inside this closure.
  window.jukeRetryImg = function (img) {
    if (img.dataset.retried) return false;
    img.dataset.retried = '1';
    const src = img.src;
    setTimeout(() => { img.src = src + (src.includes('?') ? '&' : '?') + 'retry=1'; }, 2000);
    return true;
  };

  // Server images in the native app when the server has no HTTPS (Settings > Private Server URL,
  // e.g. http://192.168.1.20:8080). The app's page is itself secure (https://localhost on
  // Android), and its WebView does not load http:// images into it, although fetch() to the same
  // server works (see capacitor.config.json). So each <img> whose src is on the server is loaded
  // with fetch() instead and shown from a blob: URL. An image fetch() cannot load either goes back
  // to its server URL, so it fails as before and the <img>'s onerror fallback still runs.
  if (IN_NATIVE_APP && API_BASE.startsWith('http:')) {
    const BLANK_IMG = 'data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7';
    const blobUrls = new Map(); // server image URL -> Promise of its blob: URL
    const loadViaFetch = url => {
      let blobUrl = blobUrls.get(url);
      if (!blobUrl) {
        blobUrl = fetch(url)
          .then(res => {
            if (!res.ok) throw new Error(`HTTP ${res.status}`);
            return res.blob();
          })
          .then(blob => URL.createObjectURL(blob));
        blobUrl.catch(() => blobUrls.delete(url)); // not cached, so a retry fetches it again
        blobUrls.set(url, blobUrl);
      }
      return blobUrl;
    };
    const proxyImg = img => {
      const url = img.getAttribute('src');
      if (!url || !url.startsWith(`${API_BASE}/`) || img.dataset.directSrc === url) return;
      img.dataset.fetchingSrc = url;
      img.setAttribute('src', BLANK_IMG); // cancels the WebView's own load of url
      loadViaFetch(url).then(
        blobUrl => {
          if (img.dataset.fetchingSrc === url) img.setAttribute('src', blobUrl);
        },
        () => {
          if (img.dataset.fetchingSrc !== url) return;
          img.dataset.directSrc = url;
          img.setAttribute('src', url);
        });
    };
    new MutationObserver(records => {
      for (const record of records) {
        if (record.type === 'attributes') {
          if (record.target.tagName === 'IMG') proxyImg(record.target);
          continue;
        }
        for (const node of record.addedNodes) {
          if (node.nodeType !== Node.ELEMENT_NODE) continue;
          if (node.tagName === 'IMG') proxyImg(node);
          node.querySelectorAll('img').forEach(proxyImg);
        }
      }
    }).observe(document.documentElement,
      { subtree: true, childList: true, attributes: true, attributeFilter: ['src'] });
  }

  // ── State ───────────────────────────────────────────────────────────────
  const state = {
    token: localStorage.getItem('jwt'),
    role: localStorage.getItem('role'),
    emailAddress: localStorage.getItem('emailAddress'),
    refreshToken: localStorage.getItem('refreshToken'), // persistent sign-in; see refreshSession
    locationId: null,     // this instance's own location; fetched once at boot (see init below)
    currentLocation: null, // {locationId, name, logoName} shown in the header; fetched at boot
    locations: [],         // full picker list from GET /api/locations; empty on standalone/slave
                            // (master-only endpoint) — see init below
    pendingScreen: null,   // { screen, params } to navigate to after login
    navStack: [],          // { screen, params } entries for back navigation
    currentMainTab: 'music',
    searchHistory: null,   // cached from GET /api/users/home; null = not yet loaded
    recentPlays: [],       // cached from GET /api/users/home; updated live via STOMP
    hotHereArtists: [],    // cached from home page API; refreshed on loadHomePage
    hotHereAlbums: [],     // cached from home page API; refreshed on loadHomePage
    hotHereSongs: [],      // cached from home page API; refreshed on loadHomePage
    hotHereGenres: [],     // the location's genres, most played first ([] when genres are off)
    browseAlbums: [],      // Browse Music teaser row (first page by album name), genres-off only
    numCredits: 0,         // credits at the selected location; refreshed on loadCredits()
    myPlaylists: [],       // [{name, songCount, firstSongAlbumId}] from GET /api/users/playlists
    favoriteSongIds: new Set(), // Set of 'albumId_songId' strings (selected location only)
    queueHasSongs: false,   // drives "View Queue" button visibility; kept live via /topic/queue
    pricingConfig: null,    // {priorityCostMultiplier, webCostMultiplier, creditsPerDollar, ...}
                            // from GET /api/users/pricing-config; refreshed at boot and on
                            // selectLocation() — see loadPricingConfig()
    geoFence: null,         // {enforced, radiusMeters, allowSimulatedPosition, latitude, ...}
                            // from GET /api/locations/{id}/geo-fence; refreshed at boot and on
                            // selectLocation() — see loadGeoFenceStatus()
    serverInfo: null,       // {appMode, licenseType, streamToDevice, sameMachine, ...} from
                            // GET /api/server-info, loaded at boot for a private server only
  };

  // Fallback used only until the real config loads (matches JukeANatorUserInterfaceProperties'
  // own field defaults) so nothing here can divide/multiply against an unset value.
  const DEFAULT_PRICING_CONFIG = {
    priorityCostMultiplier: 2, webCostMultiplier: 2, creditsPerDollar: 3,
    displayCurrencyForCost: false, freePlay: false,
  };

  async function loadPricingConfig() {
    if (state.locationId == null) {
      state.pricingConfig = null; // no location chosen yet (master): nothing to price
    } else {
      try {
        state.pricingConfig = await api(`/api/users/pricing-config?locationId=${state.locationId}`);
      } catch {
        state.pricingConfig = null;
      }
    }
    applyFreePlayClass();
  }

  function pricingConfig() {
    return state.pricingConfig || DEFAULT_PRICING_CONFIG;
  }

  /**
   * Free play: a customer's own jukebox whose license is not commercial (e.g. Professional), the
   * same rule that puts the jukebox's own screen in free play (see PricingServiceImpl). Nothing
   * costs anything there, so Add Funds, costs, credits and the spend confirmations are all hidden.
   */
  function freePlay() {
    return !!(state.pricingConfig && state.pricingConfig.freePlay);
  }

  /** Marks <html> for free play's CSS (e.g. the bottom safe-area spacing the tab bar gave). */
  function applyFreePlayClass() {
    document.documentElement.classList.toggle('free-play', freePlay());
  }

  /**
   * Asks the server again whether it is in free play, and reloads the app if that changed (e.g.
   * the jukebox was restarted with another license or mode while the app stayed open): the reload
   * reopens the same screen, now with or without Add Funds, costs and credits. Called when the
   * connection comes back and when the app returns to the foreground.
   */
  let freePlayRecheck = null;
  function recheckFreePlay() {
    if (starting || freePlayRecheck || state.locationId == null) return;
    // Only an answer counts: a failed request (e.g. still reconnecting) changes nothing.
    freePlayRecheck = api(`/api/users/pricing-config?locationId=${state.locationId}`)
      .then((config) => { if (config && !!config.freePlay !== freePlay()) window.location.reload(); })
      .catch(() => {})
      .finally(() => { freePlayRecheck = null; });
  }

  // Every Web/Mobile UI cost is the equivalent JFC/Swing cost x webCostMultiplier -- mirrors
  // CreditCostCalculator server-side (see its javadoc for why the Swing formulas are duplicated
  // here rather than shared: the JFC/Swing UI's own cost math lives in Swing-only Java classes
  // this JS can't call). At webCostMultiplier=1, Web/Mobile costs exactly match JFC/Swing.

  /**
   * isPriorityPlay mirrors which action the user picked -- normal play is JFC/Swing's fixed
   * 1-credit cost. A priority play is priced by the level it jumps, not the level it queues at:
   * it queues one above the song it jumps, so it costs (priority - 1) * priorityCostMultiplier
   * (mirrors CreditCostCalculator.webQueueAddCost and AddSongToQueueCard.priorityPlayCost).
   */
  function queueAddCost(priority, isPriorityPlay) {
    if (freePlay()) return 0;
    const cfg = pricingConfig();
    const swingCost = isPriorityPlay ? Math.max(1, priority - 1) * cfg.priorityCostMultiplier : 1;
    return swingCost * cfg.webCostMultiplier;
  }

  /** Reordering/removing an already-queued song — mirrors QueuePanel's fixed priority * 3 (min 1). */
  function queueActionCost(priority) {
    if (freePlay()) return 0;
    const cfg = pricingConfig();
    const swingCost = Math.max(1, (priority != null ? priority : 1) * 3);
    return swingCost * cfg.webCostMultiplier;
  }

  // The Web/Mobile UI always shows credits -- never dollars, since web credits are bought at
  // package prices and spent at each location's webCostMultiplier, so no single dollar rate is
  // right (displayCurrencyForCost applies to the JFC/Swing kiosk only); and never a song count,
  // since priority plays and queue changes cost more than a normal play. See docs/pricing.md.

  /**
   * Formats a credit amount for display -- "Ncr", or "N Credits" (passing unit: 'Credits', to
   * match a given call site's own pre-existing wording).
   */
  function formatCredits(credits, unit = 'cr') {
    return unit === 'cr' ? `${credits}cr` : `${credits} Credits`;
  }

  /** Formats a credit shortfall -- "ADD N CREDIT(S)". */
  function formatShortfall(neededCredits) {
    return `ADD ${neededCredits} CREDIT${neededCredits === 1 ? '' : 'S'}`;
  }

  /** The header widget's balance text -- "Credits: N". */
  function creditsWidgetText(numCredits) {
    return `Credits: ${numCredits}`;
  }

  const contentPanel = document.getElementById('contentPanel');

  // Devices whose status bar / notch overlaps the page (the iOS app) give #app-shell a top
  // safe-area padding (style.css), leaving less height for content; this class switches on the
  // tighter home-screen spacing that wins that height back. 0px everywhere else.
  if (parseFloat(getComputedStyle(document.getElementById('app-shell')).paddingTop) > 0) {
    document.documentElement.classList.add('has-top-inset');
  }

  // Some screens (e.g. subScreenShell-based ones) have no internally-scrolling container of
  // their own -- #contentPanel itself is the real scroll region for them, matching how the rest
  // of the app already works. A screen that wants to do infinite-scroll against #contentPanel
  // registers a handler here instead of attaching its own 'scroll' listener directly, so only
  // one is ever active. Cleared explicitly at the top of every navigation entry point (below) --
  // NOT from the MutationObserver's callback, since MutationObserver callbacks fire as a
  // microtask (batched until the current synchronous stack empties). A render function that
  // registers its handler before its own first `await` would have that registration silently
  // wiped out the moment that `await` yields, by a *stale* reset queued from this same render
  // pass's earlier `contentPanel.innerHTML = ...` mutation -- resetting synchronously up front
  // instead avoids that race entirely, regardless of when a screen registers its handler.
  let activeContentPanelScrollHandler = null;
  function setContentPanelScrollHandler(handler) {
    activeContentPanelScrollHandler = handler;
  }
  contentPanel.addEventListener('scroll', () => activeContentPanelScrollHandler?.());

  // Whenever a screen's top-level markup is replaced (navigation, back, tab
  // switch), snap the scroll position back to the top so the new header is
  // never left hidden above the fold from the previous screen's scroll spot.
  new MutationObserver(() => { contentPanel.scrollTop = 0; })
    .observe(contentPanel, { childList: true });

  // ── Auth helpers ────────────────────────────────────────────────────────
  function authHeaders() {
    return state.token ? { Authorization: `Bearer ${state.token}` } : {};
  }

  // ── Persistent sign-in ──────────────────────────────────────────────────
  // Login returns a 24-hour JWT, plus a long-lived refresh token when asked to remember the
  // patron (always in the native app; on the web only with 'Keep me signed in'). When the JWT
  // expires, the refresh token is exchanged at /api/users/refresh for a new JWT and a new refresh
  // token (each refresh token works once), so a remembered patron never sees the login screen.
  // In the native app everything is also mirrored to Capacitor Preferences (UserDefaults /
  // SharedPreferences), because the OS can evict a WebView's localStorage.
  const REFRESH_TOKEN_KEY = 'refreshToken';
  const LAST_LOGIN_EMAIL_KEY = 'lastLoginEmail'; // prefills the login form; kept on sign-out
  const PREFERENCES_PLUGIN = 'Preferences';
  const NATIVE_AUTH_KEY = 'jukeanatorAuth';
  const CLIENT_TYPE = IN_NATIVE_APP ? 'APP' : 'WEB';

  /** True in the native app when the named Capacitor plugin is installed in this build. */
  function nativePluginAvailable(pluginName) {
    const cap = window.Capacitor;
    return IN_NATIVE_APP && typeof cap.nativePromise === 'function'
      && Array.isArray(cap.PluginHeaders)
      && cap.PluginHeaders.some((h) => h.name === pluginName);
  }

  function nativePreferencesAvailable() {
    return nativePluginAvailable(PREFERENCES_PLUGIN);
  }

  /** Copies the sign-in to native Preferences (native app only; fire-and-forget). */
  function mirrorAuthToNative() {
    if (!nativePreferencesAvailable()) return;
    const value = JSON.stringify({
      token: state.token, role: state.role, emailAddress: state.emailAddress,
      refreshToken: state.refreshToken, lastLoginEmail: localStorage.getItem(LAST_LOGIN_EMAIL_KEY),
    });
    window.Capacitor.nativePromise(PREFERENCES_PLUGIN, 'set', { key: NATIVE_AUTH_KEY, value })
      .catch(() => { /* localStorage still has it */ });
  }

  /** Restores the sign-in from native Preferences at startup (native app only). */
  async function restoreAuthFromNative() {
    if (!nativePreferencesAvailable()) return;
    let saved = null;
    try {
      const result = await window.Capacitor.nativePromise(PREFERENCES_PLUGIN, 'get',
        { key: NATIVE_AUTH_KEY });
      saved = result && result.value ? JSON.parse(result.value) : null;
    } catch {
      return;
    }
    if (!saved) {
      mirrorAuthToNative(); // first launch since Preferences was added: seed it
      return;
    }
    const restore = (key, value) => {
      if (value) localStorage.setItem(key, value); else localStorage.removeItem(key);
    };
    state.token = saved.token || null;
    state.role = saved.role || null;
    state.emailAddress = saved.emailAddress || null;
    state.refreshToken = saved.refreshToken || null;
    restore('jwt', state.token);
    restore('role', state.role);
    restore('emailAddress', state.emailAddress);
    restore(REFRESH_TOKEN_KEY, state.refreshToken);
    restore(LAST_LOGIN_EMAIL_KEY, saved.lastLoginEmail || localStorage.getItem(LAST_LOGIN_EMAIL_KEY));
  }

  // ── Device settings (Settings screen) ───────────────────────────────────
  // Kept on this device only (not the account), so each phone or browser has its own. In the
  // native app also mirrored to Capacitor Preferences, like the sign-in above. Kept on sign-out.
  const CONFIRM_PURCHASE_KEY = 'confirmPurchase';

  /** Settings > Confirm Purchase: ask before credits are spent. Off unless the patron turns it on. */
  function confirmPurchaseEnabled() {
    return localStorage.getItem(CONFIRM_PURCHASE_KEY) === 'true';
  }

  function setConfirmPurchase(on) {
    localStorage.setItem(CONFIRM_PURCHASE_KEY, on ? 'true' : 'false');
    if (nativePreferencesAvailable()) {
      window.Capacitor.nativePromise(PREFERENCES_PLUGIN, 'set',
        { key: CONFIRM_PURCHASE_KEY, value: on ? 'true' : 'false' })
        .catch(() => { /* localStorage still has it */ });
    }
  }

  const CONFIRM_RESULTS_KEY = 'confirmResults';

  /** Settings > Confirm Results: summarize what credits bought. Off unless the patron turns it on. */
  function confirmResultsEnabled() {
    return localStorage.getItem(CONFIRM_RESULTS_KEY) === 'true';
  }

  function setConfirmResults(on) {
    localStorage.setItem(CONFIRM_RESULTS_KEY, on ? 'true' : 'false');
    if (nativePreferencesAvailable()) {
      window.Capacitor.nativePromise(PREFERENCES_PLUGIN, 'set',
        { key: CONFIRM_RESULTS_KEY, value: on ? 'true' : 'false' })
        .catch(() => { /* localStorage still has it */ });
    }
  }

  // ── Biometric Login (native app only) ───────────────────────────────────
  // The app stays signed in through its refresh token, so biometrics matter only after Sign Out:
  // the account's email and password are kept in the Android Keystore / iOS Keychain by the
  // @capgo/capacitor-native-biometric plugin, and fingerprint or Face ID unlocks them to sign in
  // again. One entry per server (a Private Server URL gets its own). The address whose password is
  // stored is remembered here (not a secret) so the login screen can offer the button; Sign Out
  // keeps both. Not offered on the website, or in an app build without the plugin.
  const BIOMETRIC_PLUGIN = 'NativeBiometric';
  const BIOMETRIC_SERVER = API_BASE || window.location.origin;
  const BIOMETRIC_LOGIN_KEY = `biometricLoginEmail:${BIOMETRIC_SERVER}`;
  let biometricInfoPromise = null;

  function biometricCall(method, options = {}) {
    return window.Capacitor.nativePromise(BIOMETRIC_PLUGIN, method, options);
  }

  /** Resolves to { available, label } -- label names the device's biometric, e.g. "Face ID". */
  function biometricInfo() {
    if (!nativePluginAvailable(BIOMETRIC_PLUGIN)) return Promise.resolve({ available: false });
    if (!biometricInfoPromise) {
      biometricInfoPromise = biometricCall('isAvailable', { useFallback: false })
        .then((r) => ({ available: !!(r && r.isAvailable), label: biometricLabel(r && r.biometryType) }))
        .catch(() => ({ available: false }));
    }
    return biometricInfoPromise;
  }

  /** The plugin's BiometryType: 1 Touch ID, 2 Face ID, 3 fingerprint, 4 face, 5 iris. */
  function biometricLabel(type) {
    switch (type) {
      case 1: return 'Touch ID';
      case 2: return 'Face ID';
      case 3: return 'Fingerprint';
      case 4: return 'Face Unlock';
      case 5: return 'Iris';
      default: return 'Biometrics';
    }
  }

  /** The account whose password is stored for Biometric Login on this server, or null. */
  function biometricLoginEmail() {
    return localStorage.getItem(BIOMETRIC_LOGIN_KEY) || null;
  }

  function setBiometricLoginEmail(emailAddress) {
    if (emailAddress) localStorage.setItem(BIOMETRIC_LOGIN_KEY, emailAddress);
    else localStorage.removeItem(BIOMETRIC_LOGIN_KEY);
    if (nativePreferencesAvailable()) {
      const call = emailAddress
        ? window.Capacitor.nativePromise(PREFERENCES_PLUGIN, 'set',
          { key: BIOMETRIC_LOGIN_KEY, value: emailAddress })
        : window.Capacitor.nativePromise(PREFERENCES_PLUGIN, 'remove', { key: BIOMETRIC_LOGIN_KEY });
      call.catch(() => { /* localStorage still has it */ });
    }
  }

  /** Stores the account's credentials behind biometrics. Resolves to true when they were stored. */
  async function enableBiometricLogin(emailAddress, password) {
    try {
      await biometricCall('setCredentials',
        { username: emailAddress, password, server: BIOMETRIC_SERVER });
      setBiometricLoginEmail(emailAddress);
      return true;
    } catch {
      return false;
    }
  }

  async function disableBiometricLogin() {
    const wasOn = biometricLoginEmail() != null;
    setBiometricLoginEmail(null);
    if (!wasOn || !nativePluginAvailable(BIOMETRIC_PLUGIN)) return;
    try {
      await biometricCall('deleteCredentials', { server: BIOMETRIC_SERVER });
    } catch { /* nothing stored */ }
  }

  /** After a password change on this device: keeps the stored password current. */
  function updateBiometricPassword(emailAddress, newPassword) {
    if (biometricLoginEmail() && biometricLoginEmail() === emailAddress) {
      enableBiometricLogin(emailAddress, newPassword);
    }
  }

  /**
   * "Sign in with Face ID / Fingerprint": the device checks the patron, then the stored
   * credentials sign in like the password form does. A refused password (changed elsewhere, e.g.
   * through Recover Password) turns Biometric Login off until the patron signs in with it again.
   */
  async function biometricSignIn(label) {
    const emailAddress = biometricLoginEmail();
    if (!emailAddress) return;
    try {
      await biometricCall('verifyIdentity', {
        reason: 'Sign in to JukeANator', title: 'Sign in to JukeANator',
        subtitle: emailAddress, negativeButtonText: 'Cancel',
      });
    } catch {
      return; // cancelled, or not recognized: the patron can try again or use the password
    }
    let credentials;
    try {
      credentials = await biometricCall('getCredentials', { server: BIOMETRIC_SERVER });
    } catch {
      credentials = null;
    }
    if (!credentials || !credentials.password) {
      await disableBiometricLogin();
      renderLogin(`${label} sign-in is no longer set up on this device. Sign in with your password `
        + 'to turn it back on.');
      return;
    }
    try {
      await completeLogin(await api('/api/users/login', {
        method: 'POST',
        body: JSON.stringify({
          emailAddress: credentials.username || emailAddress,
          password: credentials.password,
          rememberMe: true,
          clientType: CLIENT_TYPE,
        }),
      }));
    } catch (err) {
      if (err.status === 401) {
        await disableBiometricLogin();
        renderLogin('Your password has changed. Sign in with your new password to turn '
          + `${label} sign-in back on.`);
        return;
      }
      if (err.status === 403) {
        renderLogin(err.serverMessage || 'Please verify your email address before signing in.',
          { resendEmail: emailAddress });
        return;
      }
      // 429: too many failed sign-ins; the server's message says how long to wait.
      renderLogin((err.status === 429 && err.serverMessage) || 'Login failed. Please try again.');
    }
  }

  /**
   * Settings > Private Server URL. The saved override, or '' for the default server (the master in
   * the native app; the server this page came from in a browser).
   */
  function savedServerUrl() {
    return localStorage.getItem(SERVER_URL_KEY) || '';
  }

  /** The URL shown for a server value: '' (same-origin) is shown as this page's own origin. */
  function displayedServerUrl(url) {
    return url || DEFAULT_SERVER_URL || window.location.origin;
  }

  /** True when `url` (normalized, or '') means the default server. */
  function isDefaultServerUrl(url) {
    return !url || url === DEFAULT_SERVER_URL
      || (!DEFAULT_SERVER_URL && url === window.location.origin);
  }

  /**
   * Checks a typed server URL. Returns { url } with only the scheme, host and port kept (https://
   * assumed when no scheme is given), or { error } with a message for the user.
   */
  function normalizeServerUrl(input) {
    let text = (input || '').trim();
    if (!text) return { error: 'Enter the server address, e.g. https://jukebox.example.com' };
    if (!/^[a-z][a-z0-9+.-]*:\/\//i.test(text)) text = 'https://' + text;
    let parsed;
    try {
      parsed = new URL(text);
    } catch {
      return { error: 'That is not a valid web address.' };
    }
    if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
      return { error: 'The address must start with https:// or http://.' };
    }
    if (!parsed.hostname) return { error: 'That is not a valid web address.' };
    return { url: parsed.origin };
  }

  // Settings > Stream to Device (Professional private servers only; see the Stream to Device
  // section near the websocket code).
  const STREAM_TO_DEVICE_KEY = 'streamToDevice';
  const STREAM_NOT_ENABLED_TEXT = 'Stream to Device has not been enabled on this jukebox. '
    + "Contact the jukebox's administrator to turn it on.";

  function streamToDeviceEnabled() {
    return localStorage.getItem(STREAM_TO_DEVICE_KEY) === 'true';
  }

  function setStreamToDevice(on) {
    localStorage.setItem(STREAM_TO_DEVICE_KEY, on ? 'true' : 'false');
    if (nativePreferencesAvailable()) {
      window.Capacitor.nativePromise(PREFERENCES_PLUGIN, 'set',
        { key: STREAM_TO_DEVICE_KEY, value: on ? 'true' : 'false' })
        .catch(() => { /* localStorage still has it */ });
    }
  }

  /** Saves the Private Server URL (null or the default clears it). The caller reloads the app. */
  function setServerUrl(url) {
    const value = url && !isDefaultServerUrl(url) ? url : null;
    if (value) localStorage.setItem(SERVER_URL_KEY, value);
    else localStorage.removeItem(SERVER_URL_KEY);
    if (nativePreferencesAvailable()) {
      const call = value
        ? window.Capacitor.nativePromise(PREFERENCES_PLUGIN, 'set', { key: SERVER_URL_KEY, value })
        : window.Capacitor.nativePromise(PREFERENCES_PLUGIN, 'remove', { key: SERVER_URL_KEY });
      call.catch(() => { /* localStorage still has it */ });
    }
  }

  // Settings > Private Server URL's drop-down: the private servers saved before, most recent
  // first. Kept on this device like the other settings (mirrored to native Preferences).
  const SERVER_URL_HISTORY_KEY = 'serverUrlHistory';
  const SERVER_URL_HISTORY_MAX = 10;

  function serverUrlHistory() {
    let list = [];
    try {
      const parsed = JSON.parse(localStorage.getItem(SERVER_URL_HISTORY_KEY) || '[]');
      if (Array.isArray(parsed)) list = parsed.filter(u => typeof u === 'string' && u);
    } catch { /* unreadable: start over */ }
    // The private server in use before this list existed seeds it.
    const current = savedServerUrl();
    if (current && !isDefaultServerUrl(current) && !list.includes(current)) list.push(current);
    return list;
  }

  function setServerUrlHistory(list) {
    const value = JSON.stringify(list.slice(0, SERVER_URL_HISTORY_MAX));
    localStorage.setItem(SERVER_URL_HISTORY_KEY, value);
    if (nativePreferencesAvailable()) {
      window.Capacitor.nativePromise(PREFERENCES_PLUGIN, 'set', { key: SERVER_URL_HISTORY_KEY, value })
        .catch(() => { /* localStorage still has it */ });
    }
  }

  /** Puts `url` (normalized, non-default) at the top of the Private Server URL drop-down. */
  function rememberServerUrl(url) {
    if (!url || isDefaultServerUrl(url)) return;
    setServerUrlHistory([url, ...serverUrlHistory().filter(u => u !== url)]);
  }

  function forgetServerUrl(url) {
    setServerUrlHistory(serverUrlHistory().filter(u => u !== url));
  }

  /**
   * Restores the device settings from native Preferences at startup (native app only). Returns
   * true when the restored Private Server URL differs from the one this page started with, in
   * which case the caller reloads so API_BASE picks it up.
   */
  async function restoreSettingsFromNative() {
    if (!nativePreferencesAvailable()) return false;
    try {
      const result = await window.Capacitor.nativePromise(PREFERENCES_PLUGIN, 'get',
        { key: CONFIRM_PURCHASE_KEY });
      if (result && result.value != null) localStorage.setItem(CONFIRM_PURCHASE_KEY, result.value);
      else if (localStorage.getItem(CONFIRM_PURCHASE_KEY) != null) setConfirmPurchase(confirmPurchaseEnabled());
    } catch { /* keep localStorage's value */ }
    try {
      const result = await window.Capacitor.nativePromise(PREFERENCES_PLUGIN, 'get',
        { key: CONFIRM_RESULTS_KEY });
      if (result && result.value != null) localStorage.setItem(CONFIRM_RESULTS_KEY, result.value);
      else if (localStorage.getItem(CONFIRM_RESULTS_KEY) != null) setConfirmResults(confirmResultsEnabled());
    } catch { /* keep localStorage's value */ }
    try {
      const result = await window.Capacitor.nativePromise(PREFERENCES_PLUGIN, 'get',
        { key: SERVER_URL_HISTORY_KEY });
      if (result && result.value) localStorage.setItem(SERVER_URL_HISTORY_KEY, result.value);
      else if (localStorage.getItem(SERVER_URL_HISTORY_KEY)) setServerUrlHistory(serverUrlHistory());
    } catch { /* keep localStorage's value */ }
    try {
      const result = await window.Capacitor.nativePromise(PREFERENCES_PLUGIN, 'get',
        { key: STREAM_TO_DEVICE_KEY });
      if (result && result.value != null) localStorage.setItem(STREAM_TO_DEVICE_KEY, result.value);
      else if (localStorage.getItem(STREAM_TO_DEVICE_KEY) != null) setStreamToDevice(streamToDeviceEnabled());
    } catch { /* keep localStorage's value */ }
    try {
      const result = await window.Capacitor.nativePromise(PREFERENCES_PLUGIN, 'get',
        { key: BIOMETRIC_LOGIN_KEY });
      if (result && result.value) localStorage.setItem(BIOMETRIC_LOGIN_KEY, result.value);
      else if (biometricLoginEmail()) setBiometricLoginEmail(biometricLoginEmail());
    } catch { /* keep localStorage's value */ }
    try {
      const result = await window.Capacitor.nativePromise(PREFERENCES_PLUGIN, 'get',
        { key: SERVER_URL_KEY });
      if (result && result.value) {
        if (result.value !== savedServerUrl()) {
          localStorage.setItem(SERVER_URL_KEY, result.value);
          return true;
        }
      } else if (savedServerUrl()) {
        setServerUrl(savedServerUrl()); // first launch since this setting existed: seed it
      }
    } catch { /* keep localStorage's value */ }
    return false;
  }

  /**
   * Every action that spends credits (playing songs, and any change to the song queue that is
   * charged) asks this first. Resolves to true straight away when Confirm Purchase is off.
   */
  function confirmSpend({ title = 'Confirm Purchase', message = '', confirmLabel = 'Confirm' } = {}) {
    if (freePlay() || !confirmPurchaseEnabled()) return Promise.resolve(true);
    return showAppConfirm({ title, message, confirmLabel });
  }

  /**
   * The counterpart of confirmSpend, after credits were spent: summarizes what they bought.
   * Resolves straight away when Confirm Results is off.
   */
  function showSpendResult({ title, message }) {
    if (freePlay() || !confirmResultsEnabled()) return Promise.resolve();
    return showAppAlert({ title, message });
  }

  /** True when `token` (a JWT) expires within the next minute, or cannot be read. */
  function jwtExpiringSoon(token) {
    try {
      const part = token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
      const exp = JSON.parse(atob(part)).exp;
      return typeof exp !== 'number' || exp * 1000 <= Date.now() + 60000;
    } catch {
      return true;
    }
  }

  // One refresh at a time: concurrent 401s all wait on the same request, since each refresh
  // token can be used only once.
  let refreshInFlight = null;

  // True until the init block below draws the first screen: a sign-in found invalid before then
  // is dropped quietly, so the app opens signed out instead of on the sign-in screen.
  let starting = true;

  /**
   * Exchanges the refresh token for a new sign-in. Resolves true on success; false otherwise. A
   * refused token is dropped, but one that merely could not be sent (offline, server down) is kept
   * for the next attempt.
   */
  function refreshSession() {
    if (!state.refreshToken) return Promise.resolve(false);
    if (!refreshInFlight) {
      const presented = state.refreshToken;
      refreshInFlight = (async () => {
        try {
          const res = await fetch(`${API_BASE}/api/users/refresh`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ refreshToken: presented }),
            signal: timeoutSignal(API_TIMEOUT_MS),
          });
          if (res.ok) {
            setAuth(await res.json());
            return true;
          }
          if ((res.status === 401 || res.status === 403) && state.refreshToken === presented) {
            state.refreshToken = null;
            localStorage.removeItem(REFRESH_TOKEN_KEY);
            mirrorAuthToNative();
          }
          return false;
        } catch {
          return false;
        } finally {
          refreshInFlight = null;
        }
      })();
    }
    return refreshInFlight;
  }

  function setAuth(auth) {
    state.token = auth.token;
    state.role = auth.role;
    state.emailAddress = auth.emailAddress;
    // Every login/register/refresh response says whether this device stays signed in.
    state.refreshToken = auth.refreshToken || null;
    localStorage.setItem('jwt', auth.token);
    localStorage.setItem('role', auth.role);
    localStorage.setItem('emailAddress', auth.emailAddress);
    localStorage.setItem(LAST_LOGIN_EMAIL_KEY, auth.emailAddress);
    if (state.refreshToken) localStorage.setItem(REFRESH_TOKEN_KEY, state.refreshToken);
    else localStorage.removeItem(REFRESH_TOKEN_KEY);
    mirrorAuthToNative();
    // So /user/queue/... now reaches this user. Not before the startup connect (a refresh at
    // startup), which would otherwise open a second connection.
    if (stompClient) reconnectWebSocket();
    updateStreamToDevice(); // Stream to Device needs a sign-in
  }

  function clearAuth() {
    const wasSignedIn = state.token != null;
    state.token = null;
    state.role = null;
    state.emailAddress = null;
    state.refreshToken = null;
    localStorage.removeItem('jwt');
    localStorage.removeItem('role');
    localStorage.removeItem('emailAddress');
    localStorage.removeItem(REFRESH_TOKEN_KEY);
    mirrorAuthToNative();
    // Stop receiving the previous user's updates. Not before the startup connect, which would
    // otherwise open a second connection (the same rule as in setAuth).
    if (wasSignedIn && stompClient) reconnectWebSocket();
    updateStreamToDevice(); // signed out: stops streaming
  }

  /** Explicit sign-out: also revokes this device's refresh token on the server. */
  function signOut() {
    const refreshToken = state.refreshToken;
    clearAuth();
    if (refreshToken) {
      fetch(`${API_BASE}/api/users/logout`, {
        method: 'POST',
        keepalive: true, // still sent when the app reloads right away (see switchServer)
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ refreshToken }),
      }).catch(() => { /* it expires on its own */ });
    }
  }

  // ── API helper ──────────────────────────────────────────────────────────
  // song-library/song-player/song-queue endpoints are scoped by locationId
  // server-side (/api/locations/{locationId}/...); rewrite bare calls to those
  // three so every caller can keep writing the short, unscoped path.
  // Throws (rather than requesting /api/locations/null/...) if the location
  // has not been resolved yet; api() callers already handle rejected calls.
  function locationScopedPath(path) {
    const m = /^\/api\/(song-library|song-player|song-queue)(\/.*|$)/.exec(path);
    if (!m) return path;
    if (state.locationId == null) {
      throw new Error(`Cannot call ${path}: location has not been resolved yet`);
    }
    return `/api/locations/${state.locationId}/${m[1]}${m[2]}`;
  }

  // Refusals whose message is written for the patron and shown as-is: a geo-fence refusal, an
  // unaffordable queue operation (the balance changed since this page last saw it, e.g. spent on
  // another device), a queue attempt on a jukebox's own web page, a failed Add Funds purchase, a
  // song the queue's rules refuse right now, and the account forms' routine mistakes.
  const PATRON_FACING_ERRORS = new Set([
    'GeoFenceViolationException', 'InsufficientCreditsException', 'QueueAccessDeniedException',
    'PaymentException', 'SongNotEligibleException', 'EmailAlreadyRegisteredException',
    'IncorrectPasswordException',
  ]);

  /** `?locationId=…` for endpoints that answer for a location (e.g. Hot Here), or '' if unknown. */
  function locationQuery() {
    return state.locationId != null ? `?locationId=${encodeURIComponent(state.locationId)}` : '';
  }

  /**
   * `path` with the selected location appended: a patron's credits, recent plays and playlists
   * belong to one location (JukeANator has no central library), so these calls always say which.
   */
  function withLocation(path) {
    if (state.locationId == null) return path;
    return path + (path.includes('?') ? '&' : '?')
      + `locationId=${encodeURIComponent(state.locationId)}`;
  }

  /** The patron's credit balance at `locationId`, from a /api/users/me profile (0 if none). */
  function balanceAt(profile, locationId) {
    const balance = (profile?.balances || []).find(b => b.locationId === locationId);
    return balance ? balance.numCredits : 0;
  }

  // Remembered so a reload (or the next visit) reopens the location whose credits the patron has.
  const SELECTED_LOCATION_KEY = 'selectedLocationId';

  async function api(path, options = {}, isRetry = false) {
    const sentToken = state.token;
    const res = await fetch(API_BASE + locationScopedPath(path), {
      signal: timeoutSignal(API_TIMEOUT_MS),
      ...options,
      headers: { 'Content-Type': 'application/json', ...authHeaders(), ...(options.headers || {}) },
    });
    if (res.status === 401 && sentToken && !isRetry) {
      // Expired JWT: a remembered patron gets a new one silently and the call is retried once.
      // (Another call may already have refreshed it while this one was in flight.)
      if (state.token && state.token !== sentToken) return api(path, options, true);
      if (state.refreshToken) {
        if (await refreshSession()) return api(path, options, true);
        if (state.refreshToken) {
          // The refresh could not be sent (offline, server down): stay signed in and try again
          // on the next call rather than signing the patron out.
          const err = new Error(`${options.method || 'GET'} ${path} failed: 401`);
          err.status = 401;
          throw err;
        }
      }
    }
    if (res.status === 401 && state.token) {
      // Stale/invalid token (e.g. left over from before the user store was reset, or a refresh
      // token that was refused) - treat this the same as "not logged in" instead of surfacing a
      // raw failure.
      clearAuth();
      // At startup the first screen is not drawn yet: it then opens signed out (Home) instead.
      if (!starting) renderLogin();
    }
    if (!res.ok) {
      const body = await res.json().catch(() => null);
      if (body && PATRON_FACING_ERRORS.has(body.error)) {
        if (body.error === 'InsufficientCreditsException') {
          loadCredits(document.getElementById('creditsValue'));
        }
        throw geoFenceError(body.message);
      }
      // Anything else keeps its status and the server's message, for screens that can show it
      // (e.g. a 400 from the account forms' validation, whose messages are written for the patron).
      const err = new Error(`${options.method || 'GET'} ${path} failed: ${res.status}`);
      err.status = res.status;
      err.serverMessage = body && body.message;
      err.reason = body && body.reason; // e.g. why Stream to Device was refused
      throw err;
    }
    const text = await res.text();
    return text ? JSON.parse(text) : null;
  }

  // ── Geo-fencing ─────────────────────────────────────────────────────────
  // At a geo-fenced location (master only), queue operations must carry the device's position in
  // X-Geo-* headers, which the server checks against the location's coordinates. When
  // allowSimulatedPosition is on (QA only), a hand-entered position from the account menu's
  // "Simulate My Location" can stand in for the device, e.g. on a phone using a plain-http LAN
  // address, where browsers block the Geolocation API.

  /**
   * An Error whose message is meant for the patron, shown without any "Could not..." prefix --
   * geo-fence refusals, and the server's other patron-facing queue refusals (see api()).
   */
  function geoFenceError(message) {
    const err = new Error(message);
    err.geoFence = true;
    return err;
  }

  /** The message to show for a failed queue operation. */
  function queueErrorMessage(err, prefix) {
    return err && err.geoFence ? err.message : prefix + ((err && err.message) || err);
  }

  async function loadGeoFenceStatus() {
    state.geoFence = null;
    if (state.locationId == null) return;
    try {
      state.geoFence = await api(`/api/locations/${state.locationId}/geo-fence`);
    } catch {
      state.geoFence = null;
    }
  }

  function simulatedPositionKey() {
    return `simulatedPosition_${state.locationId}`;
  }

  function loadSimulatedPosition() {
    try {
      const saved = JSON.parse(localStorage.getItem(simulatedPositionKey()) || 'null');
      return saved && Number.isFinite(saved.latitude) && Number.isFinite(saved.longitude)
        && Number.isFinite(saved.accuracy) ? saved : null;
    } catch {
      return null;
    }
  }

  function saveSimulatedPosition(position) {
    try {
      if (position) localStorage.setItem(simulatedPositionKey(), JSON.stringify(position));
      else localStorage.removeItem(simulatedPositionKey());
    } catch {
      // Storage unavailable (e.g. private mode); the simulated position just isn't kept.
    }
  }

  /** Resolves to {latitude, longitude, accuracy, timestamp, simulated} or rejects with a geoFenceError. */
  function getGeoPosition() {
    const simulated = state.geoFence?.allowSimulatedPosition ? loadSimulatedPosition() : null;
    if (simulated) {
      return Promise.resolve({ ...simulated, timestamp: Date.now(), simulated: true });
    }
    if (!window.isSecureContext || !navigator.geolocation) {
      return Promise.reject(geoFenceError(
        'This location only accepts songs from patrons who are there, but your device location '
        + 'cannot be read over this connection. Please use the secure (https) site.'));
    }
    return new Promise((resolve, reject) => {
      navigator.geolocation.getCurrentPosition(
        (pos) => resolve({
          latitude: pos.coords.latitude,
          longitude: pos.coords.longitude,
          accuracy: pos.coords.accuracy,
          timestamp: pos.timestamp || Date.now(),
          simulated: false,
        }),
        (err) => reject(geoFenceError(err.code === err.PERMISSION_DENIED
          ? 'This location only accepts songs from patrons who are there. Please allow location '
            + (IN_NATIVE_APP
              ? 'access for JukeANator in your phone\'s Settings app, then try again.'
              : 'access for this site in your browser settings, then try again.')
          : 'Your device location could not be determined. Please try again.')),
        { enableHighAccuracy: true, timeout: 10000, maximumAge: 30000 });
    });
  }

  /** api() for queue operations: adds the X-Geo-* headers when the location is geo-fenced. */
  async function geoApi(path, options = {}) {
    if (!state.geoFence?.enforced) return api(path, options);
    const pos = await getGeoPosition();
    const geoHeaders = {
      'X-Geo-Latitude': String(pos.latitude),
      'X-Geo-Longitude': String(pos.longitude),
      'X-Geo-Accuracy': String(pos.accuracy),
      'X-Geo-Timestamp': String(Math.round(pos.timestamp)),
    };
    if (pos.simulated) geoHeaders['X-Geo-Simulated'] = 'true';
    return api(path, { ...options, headers: { ...(options.headers || {}), ...geoHeaders } });
  }

  /** QA only: lets a tester enter the position to send in place of the device's own. */
  function showSimulateLocationDialog() {
    const fence = state.geoFence || {};
    const current = loadSimulatedPosition();
    const close = () => dialog.remove();
    const dialog = openAppDialog(`
      ${appDialogHeadHtml('Simulate My Location',
        'QA only. This position is sent with queue operations instead of the device location.')}
      <input class="app-dialog-input" id="simLatitude" type="number" step="any" placeholder="Latitude">
      <input class="app-dialog-input" id="simLongitude" type="number" step="any" placeholder="Longitude">
      <input class="app-dialog-input" id="simAccuracy" type="number" step="any" min="0" placeholder="Accuracy (m)">
      <div class="app-dialog-actions">
        <button class="app-dialog-btn cancel" id="simUseLocation">Use Location's Coordinates</button>
        <button class="app-dialog-btn cancel" id="simOffset">Offset 250 m North</button>
      </div>
      <div class="app-dialog-error"></div>
      <div class="app-dialog-actions">
        <button class="app-dialog-btn cancel" id="simClear">Clear</button>
        <button class="app-dialog-btn cancel" id="simCancel">Cancel</button>
        <button class="app-dialog-btn primary" id="simSave">Save</button>
      </div>`, close);

    const lat = dialog.querySelector('#simLatitude');
    const lon = dialog.querySelector('#simLongitude');
    const acc = dialog.querySelector('#simAccuracy');
    const error = dialog.querySelector('.app-dialog-error');
    lat.value = current ? current.latitude : '';
    lon.value = current ? current.longitude : '';
    acc.value = current ? current.accuracy : 10;

    dialog.querySelector('#simUseLocation').addEventListener('click', () => {
      if (fence.latitude == null || fence.longitude == null) {
        error.textContent = 'This location has no coordinates.';
        return;
      }
      lat.value = fence.latitude;
      lon.value = fence.longitude;
      acc.value = 10;
    });
    dialog.querySelector('#simOffset').addEventListener('click', () => {
      const base = parseFloat(lat.value);
      if (!Number.isFinite(base)) {
        error.textContent = 'Enter a latitude first.';
        return;
      }
      // One degree of latitude is about 111,320 m everywhere.
      lat.value = (base + 250 / 111320).toFixed(7);
      acc.value = 10;
    });
    dialog.querySelector('#simClear').addEventListener('click', () => {
      saveSimulatedPosition(null);
      close();
    });
    dialog.querySelector('#simCancel').addEventListener('click', close);
    dialog.querySelector('#simSave').addEventListener('click', () => {
      const position = {
        latitude: parseFloat(lat.value),
        longitude: parseFloat(lon.value),
        accuracy: parseFloat(acc.value),
      };
      if (!Number.isFinite(position.latitude) || !Number.isFinite(position.longitude)
          || !Number.isFinite(position.accuracy) || position.accuracy < 0) {
        error.textContent = 'Enter a latitude, longitude and accuracy.';
        return;
      }
      saveSimulatedPosition(position);
      close();
    });
    lat.focus();
  }

  // ── Navigation ──────────────────────────────────────────────────────────
  function navigateSub(screen, params = {}) {
    currentAuthView = null;
    state.navStack.push({ screen, params });
    recordHistory();
    renderSubScreen(screen, params);
  }

  function goBack() {
    // When the browser's current history entry is this very screen, step the browser back: the
    // popstate handler then shows the previous screen, so the on-screen back arrow and the
    // browser/phone Back button walk the same path and Forward still works afterwards.
    const entry = history.state;
    if (entry && entry.jk && !entry.auth && entry.idx > 0 && state.navStack.length > 0
        && sameView(entry, historySnapshot())) {
      history.back();
      return;
    }
    state.navStack.pop(); // current screen
    const prev = state.navStack[state.navStack.length - 1];
    withHistory('replace', () => {
      if (!prev) {
        renderMain(state.currentMainTab);
      } else {
        renderSubScreen(prev.screen, prev.params);
        recordHistory();
      }
    });
  }

  // ── Browser history (Back / Forward buttons) ────────────────────────────
  // Every screen the patron moves to gets its own browser history entry, holding a snapshot of
  // where they are: the main tab, the sub-screen stack (navStack) and, on the sign-in screens,
  // which one. The browser's Back/Forward buttons (and Android's system Back) then fire
  // popstate, which shows the screen in that snapshot instead of leaving the app. history.state
  // also survives a page reload, so a reload reopens the same screen where that is safe.
  // The address bar itself never changes.

  // Screens that hold an in-progress edit; history never reopens them from a snapshot (only
  // when they are still live in navStack), so Forward or a reload lands on their parent.
  const NON_RESTORABLE_SCREENS = new Set(['playlist-edit-order', 'playlist-multi-select', 'album-multi-select']);
  // Screens that need a signed-in patron; dropped from a restored stack after signing out.
  const SIGNED_IN_SCREENS = new Set([
    'my-account', 'manage-account', 'user-profile', 'change-password', 'delete-account',
    'transaction-history', 'my-playlists-all', 'playlist-detail', 'playlist-edit-order',
    'playlist-multi-select', 'album-multi-select',
  ]);

  // { kind: 'login' | 'register' | 'check-email' | 'recover' | 'reset', email } or null
  let currentAuthView = null;
  let historyIdx = 0;           // this app's position in the browser history (0 = first entry)
  let historyOverride = null;   // 'replace' or 'skip' while a render must not push an entry
  let suppressedPops = 0;       // popstate events caused by our own history.go(), to ignore
  // Where to return the patron after a credits-shortfall detour (tapping an "Add N Credits"
  // warning) to Add Funds or, when signed out, to Login:
  //   { kind: 'popup', song, opts } -- reopen the song popup over the same song
  //   { kind: 'queue', selectedKey } -- the Song Queue screen, with the same song selected
  // Consumed by one Back step out of the detour (showHistoryEntry) or by a successful login
  // (afterLogin). Cleared defensively in renderMain() for any non-addfunds tab, so leaving the
  // detour any other way can't leave a stale value for a later Back or login to pick up.
  let pendingCreditsReturn = null;

  /**
   * Sends a patron who tapped a credits-shortfall warning to Add Funds, or to Login if signed out
   * (also used when a signed-out patron tries to queue or change the queue at no cost, e.g. in
   * free play).
   */
  function handleCreditsShortfall(returnTo) {
    pendingCreditsReturn = returnTo;
    if (!state.token) {
      state.pendingScreen = null;
      renderLogin();
    } else {
      renderMain('addfunds');
    }
  }

  function historySnapshot() {
    return {
      jk: 1,
      idx: historyIdx,
      tab: state.currentMainTab,
      stack: state.navStack.map(e => ({ screen: e.screen, params: e.params })),
      auth: currentAuthView ? { ...currentAuthView } : null,
    };
  }

  /** Same screen, ignoring parameters: a re-render of it replaces its entry instead of adding one. */
  function sameView(a, b) {
    return a.tab === b.tab
      && (a.auth ? a.auth.kind : null) === (b.auth ? b.auth.kind : null)
      && a.stack.length === b.stack.length
      && a.stack.every((e, i) => e.screen === b.stack[i].screen);
  }

  /** Runs a render whose own recordHistory() call must replace the current entry, or add none. */
  function withHistory(mode, render) {
    const previous = historyOverride;
    historyOverride = mode;
    try {
      render();
    } finally {
      historyOverride = previous;
    }
  }

  /** Records the screen just shown: a new history entry, or a replacement of the current one. */
  function recordHistory() {
    if (historyOverride === 'skip') return;
    const current = history.state;
    const snapshot = historySnapshot();
    let replace = !current || !current.jk || historyOverride === 'replace' || sameView(current, snapshot);
    // Signing in, cancelling sign-in, or moving on to "Check Your Email" takes the sign-in
    // screen's place, so Back never returns to a sign-in form that no longer applies.
    // Create Account and Recover Password are the exceptions: Back from them returns to sign-in.
    if (!replace && current.auth
        && (!snapshot.auth || (snapshot.auth.kind !== 'register' && snapshot.auth.kind !== 'recover'))) {
      replace = true;
    }
    snapshot.idx = replace ? (current && current.jk ? current.idx : 0) : historyIdx + 1;
    writeHistory(snapshot, replace);
    historyIdx = snapshot.idx;
  }

  function writeHistory(snapshot, replace) {
    try {
      if (replace) history.replaceState(snapshot, '');
      else history.pushState(snapshot, '');
    } catch {
      // A screen parameter the browser cannot store (DataCloneError): keep the screen names
      // only. Such an entry is still reachable while it is live in navStack.
      snapshot.stack = snapshot.stack.map(e => ({ screen: e.screen, params: null, lost: true }));
      if (replace) history.replaceState(snapshot, '');
      else history.pushState(snapshot, '');
    }
  }

  /** Closes the topmost dialog, menu or bottom sheet, if one is open. True when one was. */
  function closeTopOverlay() {
    const dialogs = document.querySelectorAll('.app-dialog-backdrop');
    if (dialogs.length) {
      // openAppDialog dismisses on a click whose target is the backdrop itself.
      dialogs[dialogs.length - 1].dispatchEvent(new MouseEvent('click', { bubbles: true }));
      return true;
    }
    if (streamPictureCard && !streamPictureCard.hidden) {
      hideStreamPicture();
      return true;
    }
    if (document.getElementById('accountMenu')) {
      closeAccountMenu();
      return true;
    }
    if (document.getElementById('playlistEditMenu')) {
      // The playlist Edit menu closes on any click outside it.
      document.body.dispatchEvent(new MouseEvent('click', { bubbles: true }));
      document.getElementById('playlistEditMenu')?.remove();
      return true;
    }
    const sheets = document.querySelectorAll('.song-popup-overlay.song-popup-visible');
    if (!sheets.length) return false;
    const sheet = sheets[sheets.length - 1];
    switch (sheet.id) {
      case 'songPopupOverlay':      dismissSongPopup();            break;
      case 'locationPickerOverlay': dismissLocationPickerSheet();  break;
      case 'selectPlaylistOverlay': dismissSelectPlaylistSheet();  break;
      case 'paymentMethodOverlay':
        // Never pull the sheet out from under a payment that is being processed.
        if (!document.getElementById('payNowBtn')?.disabled) dismissPaymentMethodSheet();
        break;
      default: sheet.remove();
    }
    return true;
  }

  /**
   * Shows the screen in a history snapshot. direction is -1 (Back), +1 (Forward) or 0 (reload).
   * Screens still live in navStack keep their current parameters (which may have been updated,
   * e.g. a renamed playlist); the rest come from the snapshot.
   */
  function showHistoryEntry(entry, direction) {
    if (entry.auth) {
      if (state.token) {
        // Already signed in: a sign-in screen no longer applies, so step past it.
        if (direction < 0) history.back();
        else if (direction > 0) history.forward();
        else withHistory('replace', () => renderMain(entry.tab === 'addfunds' ? 'addfunds' : 'music'));
        return;
      }
      withHistory('skip', () => {
        if (entry.auth.kind === 'register') renderRegister();
        else if (entry.auth.kind === 'recover') renderRecoverPassword();
        else if (entry.auth.kind === 'check-email' && entry.auth.email) renderCheckYourEmail(entry.auth.email);
        else renderLogin();
      });
      return;
    }

    const tab = entry.tab === 'addfunds' && !state.token ? 'music' : (entry.tab || 'music');
    const live = tab === state.currentMainTab ? state.navStack : [];
    const stack = [];
    let livePrefix = true;
    for (let i = 0; i < entry.stack.length; i++) {
      const e = entry.stack[i];
      if (livePrefix && i < live.length && live[i].screen === e.screen) {
        stack.push(live[i]);
        continue;
      }
      livePrefix = false;
      if (e.lost || NON_RESTORABLE_SCREENS.has(e.screen)
          || (!state.token && SIGNED_IN_SCREENS.has(e.screen))) {
        break;
      }
      stack.push({ screen: e.screen, params: e.params || {} });
    }
    const trimmed = tab !== entry.tab || stack.length !== entry.stack.length;

    // An actual Back (not Forward, not reload) landing anywhere but Add Funds, while a return is
    // pending, means this is the one Back step out of the credits-shortfall detour. Capture into
    // a local and null out the module-level slot right now -- before the render below (and
    // renderMain's own defensive clear) gets a chance to run -- so there's no race between
    // "clear on other navigation" and "consume for reopen". A Song Queue return needs nothing
    // more: its history entry already carries the selected song (see renderSongQueue).
    let reopen = null;
    if (direction < 0 && tab !== 'addfunds' && pendingCreditsReturn) {
      if (pendingCreditsReturn.kind === 'popup') reopen = pendingCreditsReturn;
      pendingCreditsReturn = null;
    }

    currentAuthView = null;
    let mainRender = null;
    withHistory(trimmed ? 'replace' : 'skip', () => {
      if (stack.length === 0) {
        mainRender = renderMain(tab);
      } else {
        state.currentMainTab = tab;
        state.navStack = stack;
        recordHistory();
        renderSubScreen(stack[stack.length - 1].screen, stack[stack.length - 1].params);
      }
    });

    if (reopen) {
      // renderMain awaits a fresh credits fetch before resolving, so a reopened sheet already
      // reflects any funds the patron just added.
      Promise.resolve(mainRender).then(() => showSongPopup(reopen.song, reopen.opts));
    }
  }

  window.addEventListener('popstate', (e) => {
    if (serverUnreachable) {
      // No screens to go back to while the server cannot be reached.
      renderServerUnreachable();
      return;
    }
    const entry = e.state;
    if (suppressedPops > 0) {
      suppressedPops--;
      if (entry && entry.jk) historyIdx = entry.idx;
      return;
    }
    const targetIdx = entry && entry.jk ? entry.idx : 0;
    const delta = targetIdx - historyIdx;
    if (closeTopOverlay()) {
      // Back (or Forward) only closed the open dialog or sheet: return to the entry we were on.
      if (delta !== 0) {
        suppressedPops++;
        history.go(-delta);
      }
      return;
    }
    if (!entry || !entry.jk) return; // not an entry this app made
    historyIdx = entry.idx;
    showHistoryEntry(entry, Math.sign(delta));
  });

  /** On page load: reopens the screen this history entry was on before a reload. */
  function restoreHistoryOnLoad() {
    const entry = history.state;
    if (!entry || !entry.jk) return false;
    historyIdx = entry.idx;
    showHistoryEntry(entry, 0);
    return true;
  }

  // ── Sub-screen shell ────────────────────────────────────────────────────
  // footerHtml (optional) is pinned just above the bottom tabs, e.g. a Cancel/Save bar.
  // titleArtHtml (optional) is an image shown between the back arrow and the title, e.g. genre art.
  function subScreenShell(title, bodyHtml, footerHtml = '', titleArtHtml = '') {
    return `
      <div class="sub-screen">
        <header class="sub-header">
          <button class="back-btn" id="backBtn">&#8592;</button>
          ${titleArtHtml}
          <h1 class="sub-title">${title}</h1>
        </header>
        <div class="sub-content">${bodyHtml}</div>
        ${footerHtml ? `<div class="sub-footer">${footerHtml}` : ''}
        ${bottomTabsHtml(state.currentMainTab)}
        ${footerHtml ? '</div>' : ''}
      </div>`;
  }

  /**
   * The Music / Add Funds tab bar at the bottom of the main and most sub screens. None in free
   * play: with Add Funds gone, Music would be its only tab (Back still leaves sub screens).
   */
  function bottomTabsHtml(activeTab) {
    if (freePlay()) return '';
    return `
        <nav class="bottom-tabs">
          <button class="bottom-tab ${activeTab === 'music' ? 'active' : ''}" id="tabMusic">
            <span class="tab-icon">&#9835;</span><span>Music</span>
          </button>
          <button class="bottom-tab ${activeTab === 'addfunds' ? 'active' : ''}" id="tabAddFunds">
            <span class="tab-icon">&#128176;</span><span>Add Funds</span>
          </button>
        </nav>`;
  }

  function renderSubScreen(screen, params = {}) {
    activeContentPanelScrollHandler = null;
    cancelActiveVoiceSearch();
    switch (screen) {
      case 'my-account':        renderMyAccount(params);        break;
      case 'manage-account':    renderManageAccount(params);    break;
      case 'user-profile':      renderUserProfile(params);      break;
      case 'change-password':   renderChangePassword(params);   break;
      case 'delete-account':    renderDeleteAccount(params);    break;
      case 'transaction-history': renderTransactionHistory(); break;
      case 'help':              renderHelp();                    break;
      case 'settings':          renderSettings();                break;
      case 'terms':             renderLegal('Terms and Conditions', TERMS_HTML); break;
      case 'privacy':           renderLegal('Privacy Policy', PRIVACY_HTML);     break;
      case 'recent-plays-all':       renderRecentPlaysAll();          break;
      case 'artists-hot-here-all':   renderArtistsHotHereAll();       break;
      case 'albums-hot-here-all':    renderAlbumsHotHereAll();        break;
      case 'songs-hot-here-all':     renderSongsHotHereAll();         break;
      case 'genres-hot-here-all':    renderGenresHotHereAll();        break;
      case 'genre-detail':           renderGenreDetail(params);       break;
      case 'browse-music':           renderBrowseMusic(params);       break;
      case 'my-playlists-all':       renderMyPlaylistsAll();          break;
      case 'playlist-detail':        renderPlaylistDetail(params);    break;
      case 'playlist-edit-order':    renderPlaylistEditOrder(params); break;
      case 'playlist-multi-select':  renderPlaylistMultiSelect(params); break;
      case 'album-multi-select':     renderAlbumMultiSelect(params); break;
      case 'search-entry':           renderSearchEntry(params);       break;
      case 'search-results':    renderSearchResults(params); break;
      case 'artist-detail':     renderArtistDetail(params);      break;
      case 'album-detail':      renderAlbumDetail(params);       break;
      case 'song-queue':        renderSongQueue(params);          break;
      default:                  renderMain(state.currentMainTab);
    }
  }

  function wireBackBtn() {
    const btn = document.getElementById('backBtn');
    if (btn) btn.addEventListener('click', goBack);

    document.getElementById('tabMusic')?.addEventListener('click', () => renderMain('music'));
    document.getElementById('tabAddFunds')?.addEventListener('click', () => {
      if (!state.token) {
        state.pendingScreen = { screen: 'addfunds' };
        renderLogin();
      } else {
        renderMain('addfunds');
      }
    });
  }

  // ── Account menu (the account icon on the home screen) ──────────────────
  // Login or My Account, plus Settings, which belong to this app on this device and are
  // reachable whether or not anyone is signed in; Log Out too when signed in.

  function closeAccountMenu() {
    document.getElementById('accountMenu')?.remove();
    document.getElementById('accountBtn')?.setAttribute('aria-expanded', 'false');
    document.removeEventListener('click', onAccountMenuOutsideClick, true);
    document.removeEventListener('keydown', onAccountMenuKeydown, true);
  }

  function onAccountMenuKeydown(e) {
    if (e.key === 'Escape') closeAccountMenu();
  }

  function onAccountMenuOutsideClick(e) {
    const menu = document.getElementById('accountMenu');
    const btn = document.getElementById('accountBtn');
    if (!menu || (!menu.contains(e.target) && !(btn && btn.contains(e.target)))) closeAccountMenu();
  }

  function wireAccountMenu() {
    const btn = document.getElementById('accountBtn');
    btn.addEventListener('click', () => {
      if (document.getElementById('accountMenu')) { closeAccountMenu(); return; }
      const items = state.token
        ? [{ id: 'account', label: 'My Account' }, { id: 'settings', label: 'Settings' },
           { id: 'logout', label: 'Log Out' }]
        : [{ id: 'login', label: 'Login' }, { id: 'settings', label: 'Settings' }];
      const menu = document.createElement('div');
      menu.id = 'accountMenu';
      menu.className = 'playlist-edit-menu account-menu';
      menu.setAttribute('role', 'menu');
      menu.innerHTML = items.map(item =>
        `<button class="playlist-edit-menu-item" role="menuitem" data-action="${item.id}">${item.label}</button>`).join('');
      document.getElementById('accountMenuAnchor').appendChild(menu);
      btn.setAttribute('aria-expanded', 'true');
      document.addEventListener('click', onAccountMenuOutsideClick, true);
      document.addEventListener('keydown', onAccountMenuKeydown, true);

      menu.querySelectorAll('.playlist-edit-menu-item').forEach(item => {
        item.addEventListener('click', async () => {
          closeAccountMenu();
          switch (item.dataset.action) {
            case 'account':
              navigateSub('my-account');
              break;
            case 'login':
              state.pendingScreen = { screen: 'my-account' };
              renderLogin();
              break;
            case 'settings':
              navigateSub('settings');
              break;
            case 'logout':
              signOut();
              await refreshLocations();
              renderMain('music');
              break;
          }
        });
      });
    });
  }

  // ── Main frame ──────────────────────────────────────────────────────────
  async function renderMain(tab = 'music') {
    if (tab === 'addfunds' && freePlay()) tab = 'music'; // nothing to buy in free play
    closeAccountMenu();
    activeContentPanelScrollHandler = null;
    cancelActiveVoiceSearch();
    if (tab !== 'addfunds') pendingCreditsReturn = null;
    state.currentMainTab = tab;
    state.navStack = [];
    currentAuthView = null;
    recordHistory();

    contentPanel.innerHTML = `
      <div class="app-frame">
        <header class="top-bar">
          <div class="account-panel">
            <div class="account-left">
              <button class="location-btn${locationPickable() ? ' location-btn--pickable' : ''}" id="locationBtn">
                ${locationButtonInnerHtml()}
              </button>
              ${freePlay() ? '' : `<span class="credits-value" id="creditsValue">${creditsWidgetText(0)}</span>`}
            </div>
            <div class="account-menu-anchor" id="accountMenuAnchor">
              <button class="account-logo-btn" id="accountBtn" aria-haspopup="menu" aria-expanded="false">
                <img src="images/AccountLogo.png" alt="Account">
              </button>
            </div>
          </div>
          <div class="now-playing-bar" id="nowPlayingWidget"></div>
        </header>
        <div class="search-bar-wrap">
          <div class="search-bar">
            <span class="search-icon">&#128269;</span>
            <input type="text" placeholder="Search for music" id="searchInput">
            ${voiceButtonHtml('homeVoiceBtn')}
          </div>
        </div>

        <main class="home-content" id="homeContent"></main>

        ${bottomTabsHtml(tab)}
      </div>`;

    document.getElementById('tabMusic')?.addEventListener('click', () => renderMain('music'));
    document.getElementById('tabAddFunds')?.addEventListener('click', () => {
      if (!state.token) {
        state.pendingScreen = { screen: 'addfunds' };
        renderLogin();
      } else {
        renderMain('addfunds');
      }
    });

    document.getElementById('locationBtn').addEventListener('click', () => {
      if (locationPickable()) showLocationPickerSheet();
    });

    wireAccountMenu();

    document.getElementById('searchInput').addEventListener('focus', (e) => {
      if (state.locationId == null && state.locations.length) {
        // Searching needs a location's library: choose one first.
        e.target.blur();
        showLocationPickerSheet();
        return;
      }
      navigateSub('search-entry');
    });

    // The microphone opens the search screen already listening.
    document.getElementById('homeVoiceBtn')?.addEventListener('click', (e) => {
      e.preventDefault();
      if (state.locationId == null && state.locations.length) {
        showLocationPickerSheet();
        return;
      }
      state.voiceSearchOnEntry = true;
      navigateSub('search-entry');
    });

    await Promise.all([
      loadCredits(document.getElementById('creditsValue')),
      loadNowPlaying(document.getElementById('nowPlayingWidget')),
    ]);

    const homeContent = document.getElementById('homeContent');
    if (tab === 'music' && state.locationId == null && state.locations.length) {
      renderChooseLocationPrompt(homeContent);
    } else if (tab === 'music') {
      loadHomePage(homeContent);
    } else if (tab === 'addfunds') {
      loadAddFunds(homeContent);
    }
  }

  async function loadHomePage(container) {
    if (!container) return;

    // Genres load alongside the rest; a library without genres gets the Browse Music row instead.
    const genresPromise = api('/api/song-library/genres').catch(() => []);

    try {
      if (state.token) {
        const [homePage, playlists, favIds] = await Promise.all([
          api(`/api/users/home${locationQuery()}`),
          api(withLocation('/api/users/playlists')).catch(() => []),
          api(withLocation('/api/users/playlists/favorites/songs')).catch(() => []),
        ]);
        state.searchHistory    = homePage.searchHistory    || [];
        state.recentPlays      = homePage.myRecentPlays    || [];
        state.hotHereArtists   = homePage.artistsHotHere   || [];
        state.hotHereAlbums    = homePage.albumsHotHere    || [];
        state.hotHereSongs     = homePage.songsHotHere     || [];
        state.myPlaylists      = playlists || [];
        state.favoriteSongIds  = new Set((favIds || []).map(si => `${si.albumId}_${si.songId}`));
      } else {
        const publicPage = await api(`/api/users/home-public${locationQuery()}`);
        state.hotHereArtists   = publicPage.artistsHotHere || [];
        state.hotHereAlbums    = publicPage.albumsHotHere  || [];
        state.hotHereSongs     = publicPage.songsHotHere   || [];
        state.myPlaylists      = [];
        state.favoriteSongIds  = new Set();
      }
      state.hotHereGenres = (await genresPromise) || [];
      state.browseAlbums = state.hotHereGenres.length
        ? []
        : (await api('/api/song-library/albums/browse?sort=album&page=0').catch(() => [])) || [];
    } catch {
      container.innerHTML = '<div class="stub-placeholder">Could not load home page.</div>';
      return;
    }

    if (state.token) {
      container.innerHTML = `
        <div class="home-sections">
          <section class="home-section">
            <div class="home-section-header">
              <h2 class="home-section-title">My Recent Plays</h2>
              <button class="home-section-view-all" id="recentPlaysViewAll">View All</button>
            </div>
            <div class="home-section-body" id="recentPlaysBody">${renderSwipeableSongThumbs(state.recentPlays, 'rp')}</div>
          </section>
          <section class="home-section">
            <div class="home-section-header">
              <h2 class="home-section-title">My Playlists</h2>
              <button class="home-section-view-all" id="myPlaylistsViewAll">View All</button>
            </div>
            <div class="home-section-body" id="myPlaylistsBody">${renderPlaylistTileRow(state.myPlaylists)}</div>
          </section>
          ${hotHereSectionsHtml()}
        </div>`;

      document.getElementById('recentPlaysViewAll')
        ?.addEventListener('click', () => navigateSub('recent-plays-all'));
      document.getElementById('myPlaylistsViewAll')
        ?.addEventListener('click', () => navigateSub('my-playlists-all'));
      wireSwipeableClicks('recentPlaysBody', state.recentPlays, s => showSongPopup(s));
      wirePlaylistTileClicks('myPlaylistsBody', state.myPlaylists);
    } else {
      container.innerHTML = `<div class="home-sections">${hotHereSectionsHtml()}</div>`;
    }

    wireHotHereButtons();
  }

  function hotHereSectionsHtml() {
    return `
      <section class="home-section">
        <div class="home-section-header">
          <h2 class="home-section-title">Artists Hot Here</h2>
          <button class="home-section-view-all" id="artistsHotHereViewAll">View All</button>
        </div>
        <div class="home-section-body" id="artistsHotHereBody">${renderSwipeableArtistThumbs(state.hotHereArtists)}</div>
      </section>
      <section class="home-section">
        <div class="home-section-header">
          <h2 class="home-section-title">Albums Hot Here</h2>
          <button class="home-section-view-all" id="albumsHotHereViewAll">View All</button>
        </div>
        <div class="home-section-body" id="albumsHotHereBody">${renderSwipeableAlbumThumbs(state.hotHereAlbums)}</div>
      </section>
      <section class="home-section">
        <div class="home-section-header">
          <h2 class="home-section-title">Songs Hot Here</h2>
          <button class="home-section-view-all" id="songsHotHereViewAll">View All</button>
        </div>
        <div class="home-section-body" id="songsHotHereBody">${renderSwipeableSongThumbs(state.hotHereSongs, 'hot')}</div>
      </section>
      ${state.hotHereGenres.length ? `
      <section class="home-section">
        <div class="home-section-header">
          <h2 class="home-section-title">Genres Hot Here</h2>
          <button class="home-section-view-all" id="genresHotHereViewAll">View All</button>
        </div>
        <div class="home-section-body" id="genresHotHereBody">${renderSwipeableGenreThumbs(state.hotHereGenres)}</div>
      </section>` : `
      <section class="home-section">
        <div class="home-section-header">
          <h2 class="home-section-title">Browse Music</h2>
          <button class="home-section-view-all" id="browseMusicViewAll">View All</button>
        </div>
        <div class="home-section-body" id="browseMusicBody">${renderSwipeableAlbumThumbs(state.browseAlbums)}</div>
      </section>`}`;
  }

  function wireHotHereButtons() {
    document.getElementById('artistsHotHereViewAll')
      ?.addEventListener('click', () => navigateSub('artists-hot-here-all'));
    document.getElementById('albumsHotHereViewAll')
      ?.addEventListener('click', () => navigateSub('albums-hot-here-all'));
    document.getElementById('songsHotHereViewAll')
      ?.addEventListener('click', () => navigateSub('songs-hot-here-all'));
    wireSwipeableClicks('artistsHotHereBody', state.hotHereArtists,
      a => navigateSub('artist-detail', { artistId: a.artistId }));
    wireSwipeableClicks('albumsHotHereBody', state.hotHereAlbums,
      a => navigateSub('album-detail', { albumId: a.albumId }));
    wireSwipeableClicks('songsHotHereBody', state.hotHereSongs, s => showSongPopup(s));
    document.getElementById('genresHotHereViewAll')
      ?.addEventListener('click', () => navigateSub('genres-hot-here-all'));
    wireSwipeableClicks('genresHotHereBody', state.hotHereGenres,
      g => navigateSub('genre-detail', { genreId: g.genreId, genreName: g.genreName }));
    document.getElementById('browseMusicViewAll')
      ?.addEventListener('click', () => navigateSub('browse-music'));
    wireSwipeableClicks('browseMusicBody', state.browseAlbums,
      a => navigateSub('album-detail', { albumId: a.albumId }));
  }

  function genreArtUrl(g) {
    // v= changes whenever the server's rendering of genre images changes, so browsers that cached
    // the previous rendering (cached for a day) fetch the new one.
    return `${API_BASE}/api/locations/${state.locationId}/song-library/genres/${g.genreId}/coverArt?v=2`;
  }

  function genreThumbHtml(g) {
    return `<div class="rp-thumb-card">
      <div class="rp-thumb-img rp-thumb-img--genre"><img class="genre-art" src="${genreArtUrl(g)}" alt=""
            onerror="if(jukeRetryImg(this))return;this.outerHTML='<div class=\\'rp-thumb-placeholder\\'>&#127926;</div>'"></div>
      <div class="rp-thumb-song">${escHtml(g.genreName || '')}</div>
    </div>`;
  }

  function renderSwipeableGenreThumbs(genres) {
    if (!genres || genres.length === 0) return '<div class="stub-placeholder">Nothing to show yet</div>';
    return `<div class="rp-thumb-row">${genres.map(genreThumbHtml).join('')}</div>`;
  }

  function genreListRowHtml(g) {
    return `<div class="result-row">
      <img class="result-thumb genre-art" src="${genreArtUrl(g)}" alt=""
           onerror="if(jukeRetryImg(this))return;this.outerHTML='<div class=\\'result-thumb-placeholder\\'>&#127926;</div>'">
      <div class="result-info">
        <div class="result-title">${escHtml(g.genreName || '')}</div>
      </div>
    </div>`;
  }

  function songThumbHtml(s) {
    const art = s.albumId != null
      ? `<img src="${API_BASE}/api/locations/${state.locationId}/song-library/albums/${s.albumId}/coverArt" alt=""
              onerror="if(jukeRetryImg(this))return;this.outerHTML='<div class=\\'rp-thumb-placeholder\\'>&#127925;</div>'">`
      : `<div class="rp-thumb-placeholder">&#127925;</div>`;
    return `<div class="rp-thumb-card">
      <div class="rp-thumb-img">${art}</div>
      <div class="rp-thumb-song">${escHtml(s.songName || '')}</div>
      <div class="rp-thumb-artist">${escHtml(s.artistName || '')}</div>
    </div>`;
  }

  // Second line of every artist row/tile, matching the JFC/Swing UI's results columns: in genre
  // mode, the comma-separated genres of the artist's albums (including albums it is only credited
  // on, e.g. a Pop compilation for a Classic Rock artist), sorted alphabetically; otherwise "N
  // albums, N songs". Albums outside any genre folder (song-library.use-genre=false) carry no
  // genreId, so a library without genres always falls back to the counts.
  function artistSubText(a) {
    const genres = new Map();
    for (const album of (a.albums || [])) {
      const name = (album.genreName || '').trim();
      if (album.genreId != null && name) genres.set(name.toLowerCase(), name);
    }
    if (genres.size) {
      return [...genres.values()]
        .sort((x, y) => x.localeCompare(y, undefined, { sensitivity: 'base' }))
        .join(', ');
    }
    const albumCount = a.albumCount ?? (a.albums || []).length;
    const songCount = a.songCount ?? 0;
    return `${albumCount} ${albumCount === 1 ? 'album' : 'albums'}, `
      + `${songCount} ${songCount === 1 ? 'song' : 'songs'}`;
  }

  function artistThumbHtml(a) {
    const art = (a.albums && a.albums.length && a.albums[0].albumId != null)
      ? `<img src="${API_BASE}/api/locations/${state.locationId}/song-library/albums/${a.albums[0].albumId}/coverArt" alt=""
              onerror="if(jukeRetryImg(this))return;this.outerHTML='<div class=\\'rp-thumb-placeholder\\'>&#127911;</div>'">`
      : `<div class="rp-thumb-placeholder">&#127911;</div>`;
    return `<div class="rp-thumb-card">
      <div class="rp-thumb-img">${art}</div>
      <div class="rp-thumb-song">${escHtml(a.artistName || '')}</div>
      <div class="rp-thumb-artist">${escHtml(artistSubText(a))}</div>
    </div>`;
  }

  function albumThumbHtml(a) {
    const art = a.albumId != null
      ? `<img src="${API_BASE}/api/locations/${state.locationId}/song-library/albums/${a.albumId}/coverArt" alt=""
              onerror="if(jukeRetryImg(this))return;this.outerHTML='<div class=\\'rp-thumb-placeholder\\'>&#128191;</div>'">`
      : `<div class="rp-thumb-placeholder">&#128191;</div>`;
    return `<div class="rp-thumb-card">
      <div class="rp-thumb-img">${art}</div>
      <div class="rp-thumb-song">${escHtml(a.albumName || '')}</div>
      <div class="rp-thumb-artist">${escHtml(a.artistName || '')}</div>
    </div>`;
  }

  function renderSwipeableSongThumbs(songs, _prefix) {
    if (!songs || songs.length === 0) return '<div class="stub-placeholder">Nothing to show yet</div>';
    return `<div class="rp-thumb-row">${songs.map(songThumbHtml).join('')}</div>`;
  }

  function renderSwipeableArtistThumbs(artists) {
    if (!artists || artists.length === 0) return '<div class="stub-placeholder">Nothing to show yet</div>';
    return `<div class="rp-thumb-row">${artists.map(artistThumbHtml).join('')}</div>`;
  }

  function renderSwipeableAlbumThumbs(albums) {
    if (!albums || albums.length === 0) return '<div class="stub-placeholder">Nothing to show yet</div>';
    return `<div class="rp-thumb-row">${albums.map(albumThumbHtml).join('')}</div>`;
  }

  function wireSwipeableClicks(containerId, items, onClick) {
    const body = document.getElementById(containerId);
    if (!body) return;
    body.querySelectorAll('.rp-thumb-card').forEach((card, i) => {
      card.style.cursor = 'pointer';
      card.addEventListener('click', () => onClick(items[i]));
    });
  }

  function renderRecentPlaysAll() {
    const songs = state.recentPlays || [];
    const rows = songs.length === 0
      ? '<div class="stub-placeholder">No plays yet</div>'
      : songs.map(s => songListRowHtml(s)).join('');

    contentPanel.innerHTML = subScreenShell('My Recent Plays', `<div class="recent-plays-all">${rows}</div>`);
    wireBackBtn();
    contentPanel.querySelectorAll('.result-row').forEach((row, i) => {
      row.style.cursor = 'pointer';
      row.addEventListener('click', () => showSongPopup(songs[i]));
    });
  }

  // Hot Here View All page size: about twice the rows a phone shows at once, so the first screen
  // fills quickly and the next page is already there when the patron starts scrolling.
  const HOT_HERE_ALL_PAGE_SIZE = 24;
  const HOT_HERE_ALL_RESTORE_PAGES = 4; // pages per request when restoring a long list on Back (96 <= server max of 100)

  /**
   * Shared infinite-scroll "View All" screen for one Hot Here category. Unlike the home screen's
   * teaser row (state.hotHereArtists/hotHereAlbums/hotHereSongs, capped at 10 items), this fetches
   * from the paginated /popular/{type} endpoint (that category only, artists and albums without
   * their songs) so the user can keep scrolling arbitrarily deep -- fetching the next page and
   * appending whenever the scroll position nears the bottom, and stopping at the last page.
   *
   * @param title screen title
   * @param type 'artists', 'albums' or 'songs'
   * @param rowFn row-HTML renderer for one item
   * @param onRowClick called with the clicked item
   */
  async function renderHotHereAll(title, type, rowFn, onRowClick) {
    contentPanel.innerHTML = subScreenShell(title, '<div class="stub-placeholder">Loading…</div>');
    wireBackBtn();

    const ownEntry = state.navStack[state.navStack.length - 1];
    // Where the patron was when they last left this screen (see the click handler): coming Back
    // reloads that many items and returns to that scroll position.
    const savedParams = (ownEntry && ownEntry.params) || {};
    const restoreCount = savedParams.loaded > 0 ? savedParams.loaded : 0;
    const restoreScroll = restoreCount ? (savedParams.scrollTop || 0) : 0;

    let items = [];
    let nextPage = 0;
    let exhausted = false;
    let loading = false;
    let failed = false;
    let inFlight = null;

    // While a page is loading, callers wait for that same page rather than returning at once
    // (so the restore loop below never spins).
    // pagesAtOnce > 1 fetches that many pages in one request (used only to restore a long list
    // from the top, so nextPage stays a multiple of it and the page numbers stay aligned).
    function loadPage(pagesAtOnce = 1) {
      if (loading) return inFlight;
      if (exhausted) return Promise.resolve();
      inFlight = fetchPage(pagesAtOnce);
      return inFlight;
    }

    async function fetchPage(pagesAtOnce) {
      loading = true;
      try {
        const size = HOT_HERE_ALL_PAGE_SIZE * pagesAtOnce;
        const page = Math.floor(nextPage / pagesAtOnce);
        const newItems = (await api(`/api/song-library/popular/${type}?page=${page}&pageSize=${size}`)) || [];
        if (newItems.length < size) exhausted = true; // a short (or empty) page is the last one
        if (newItems.length === 0) {
          if (items.length === 0) {
            container.innerHTML = '<div class="stub-placeholder">Nothing to show yet</div>';
          }
        } else {
          items = items.concat(newItems);
          nextPage += pagesAtOnce;
          container.insertAdjacentHTML('beforeend', newItems.map(rowFn).join(''));
        }
      } catch {
        // Transient failure -- leave state as-is, allow the next scroll to retry.
        failed = true;
      } finally {
        loading = false;
      }
    }

    const subContent = contentPanel.querySelector('.sub-content');
    subContent.innerHTML = '<div class="recent-plays-all"></div>';
    const container = subContent.querySelector('.recent-plays-all');

    // Delegated click handling so rows appended by later pages don't need their own listeners.
    container.addEventListener('click', (e) => {
      const row = e.target.closest('.result-row');
      if (!row) return;
      const rows = Array.from(container.querySelectorAll('.result-row'));
      const idx = rows.indexOf(row);
      if (idx < 0 || idx >= items.length) return;
      // Remember how far down the list the patron is, in this screen's stack entry and its
      // history entry, so the on-screen back arrow, the browser/phone Back button and a reload
      // all return to the same spot instead of the top of the list.
      if (ownEntry && state.navStack[state.navStack.length - 1] === ownEntry) {
        ownEntry.params = { ...ownEntry.params, loaded: items.length, scrollTop: contentPanel.scrollTop };
        recordHistory(); // same view: replaces this screen's history entry
      }
      onRowClick(items[idx]);
    });

    // .sub-content has no bounded height of its own here -- it just grows to fit all its
    // content (see subScreenShell/.sub-content in style.css), so #contentPanel is the element
    // that actually scrolls. Register against that instead of subContent, which would never
    // fire a 'scroll' event at all.
    setContentPanelScrollHandler(() => {
      if (contentPanel.scrollTop + contentPanel.clientHeight >= contentPanel.scrollHeight - 150) {
        loadPage();
      }
    });

    // Coming Back: load the items shown before again (four pages per request, to keep it quick),
    // then return to the same scroll position.
    await loadPage(restoreCount > HOT_HERE_ALL_PAGE_SIZE ? HOT_HERE_ALL_RESTORE_PAGES : 1);
    while (restoreCount && items.length < restoreCount && !exhausted && !failed && container.isConnected) {
      await loadPage(nextPage % HOT_HERE_ALL_RESTORE_PAGES === 0 ? HOT_HERE_ALL_RESTORE_PAGES : 1);
    }
    if (restoreScroll && container.isConnected) {
      contentPanel.scrollTop = restoreScroll;
    }
  }

  function renderArtistsHotHereAll() {
    renderHotHereAll('Artists Hot Here', 'artists', artistListRowHtml,
      a => navigateSub('artist-detail', { artistId: a.artistId }));
  }

  function renderAlbumsHotHereAll() {
    renderHotHereAll('Albums Hot Here', 'albums', albumListRowHtml,
      a => navigateSub('album-detail', { albumId: a.albumId }));
  }

  function renderSongsHotHereAll() {
    renderHotHereAll('Songs Hot Here', 'songs', songListRowHtml,
      s => showSongPopup(s));
  }

  async function renderGenresHotHereAll() {
    contentPanel.innerHTML = subScreenShell('Genres Hot Here', '<div class="stub-placeholder">Loading…</div>');
    wireBackBtn();

    if (!state.hotHereGenres.length) {
      // Opened straight from history (e.g. after a reload), before the home screen loaded them.
      state.hotHereGenres = (await api('/api/song-library/genres').catch(() => [])) || [];
    }
    const genres = state.hotHereGenres;
    const subContent = contentPanel.querySelector('.sub-content');
    if (!subContent) return; // the patron already moved on
    subContent.innerHTML = `<div class="recent-plays-all">${genres.length
      ? genres.map(genreListRowHtml).join('')
      : '<div class="stub-placeholder">Nothing to show yet</div>'}</div>`;
    subContent.querySelectorAll('.result-row').forEach((row, i) => {
      row.style.cursor = 'pointer';
      row.addEventListener('click', () =>
        navigateSub('genre-detail', { genreId: genres[i].genreId, genreName: genres[i].genreName }));
    });
  }

  /**
   * Shared sort-button bar plus infinite-scroll album list for the Genre Details and Browse Music
   * screens, paged from /albums/browse (albums without their songs, sorted on the server).
   * The chosen sort is saved into this screen's navStack params (replacing its history entry), so
   * returning from an album or reloading keeps it.
   *
   * @param title screen title
   * @param params this screen's navStack params ({ genreId?, sort? })
   * @param sorts [{ key, label }] sort buttons, in display order; the first is the default
   */
  function renderAlbumBrowseScreen(title, params, sorts) {
    const genreId = params.genreId;
    let sort = sorts.some(s => s.key === params.sort) ? params.sort : sorts[0].key;

    // Genre Details shows the genre's art beside its name; dropped silently if it fails to load.
    const titleArtHtml = genreId != null
      ? `<img class="sub-title-art genre-art" src="${genreArtUrl({ genreId })}" alt=""
              onerror="if(jukeRetryImg(this))return;this.remove()">`
      : '';

    contentPanel.innerHTML = subScreenShell(escHtml(title), `
      <div class="sort-by-label">Sort By:</div>
      <div class="artist-tabs-bar">
        ${sorts.map(s => `<button class="artist-tab${s.key === sort ? ' active' : ''}" data-sort="${s.key}">${s.label}</button>`).join('')}
      </div>
      <div class="artist-tab-panels"><div class="album-browse-grid"></div></div>`, '', titleArtHtml);
    wireBackBtn();

    const list = contentPanel.querySelector('.album-browse-grid');
    const ownEntry = state.navStack[state.navStack.length - 1];
    // Where the patron was when they last left this screen for an album (see the click handler):
    // coming Back reloads that many albums and returns to that scroll position.
    // Used once, by the first load only.
    let restoreCount = params.sort === sort && params.loaded > 0 ? params.loaded : 0;
    let restoreScroll = restoreCount ? (params.scrollTop || 0) : 0;
    let items = [];
    let nextPage = 0;
    let exhausted = false;
    let loading = false;
    let failed = false;
    let inFlight = null;
    let generation = 0; // bumped on every sort change, so a late page of the old sort is dropped

    // While a page is loading, callers wait for that same page rather than returning at once
    // (so loadInitial's loop never spins).
    function loadPage() {
      if (loading) return inFlight;
      if (exhausted) return Promise.resolve();
      inFlight = fetchPage();
      return inFlight;
    }

    async function fetchPage() {
      loading = true;
      const myGeneration = generation;
      try {
        const query = new URLSearchParams({ sort, page: String(nextPage) });
        if (genreId != null) query.set('genreId', String(genreId));
        const page = await api(`/api/song-library/albums/browse?${query.toString()}`);
        if (myGeneration !== generation) return;
        if (!page || page.length === 0) {
          exhausted = true;
          if (items.length === 0) list.innerHTML = '<div class="search-empty">No albums found</div>';
        } else {
          items = items.concat(page);
          nextPage += 1;
          list.insertAdjacentHTML('beforeend', page.map(albumThumbHtml).join(''));
        }
      } catch {
        // Transient failure -- the next scroll retries.
        if (myGeneration === generation) failed = true;
      } finally {
        if (myGeneration === generation) loading = false;
      }
    }

    /**
     * Loads the first page, then further pages until the screen is full (a wide screen shows many
     * tiles at once) and, when coming Back, until the albums shown before are loaded again.
     */
    async function loadInitial() {
      const myGeneration = generation;
      const targetCount = restoreCount;
      const targetScroll = restoreScroll;
      restoreCount = 0;
      restoreScroll = 0;
      failed = false;
      await loadPage();
      while (myGeneration === generation && !exhausted && !failed && list.isConnected
             && (items.length < targetCount
                 || contentPanel.scrollHeight <= contentPanel.clientHeight + 150)) {
        await loadPage();
      }
      if (targetScroll && myGeneration === generation && list.isConnected) {
        contentPanel.scrollTop = targetScroll;
      }
    }

    list.addEventListener('click', (e) => {
      const tile = e.target.closest('.rp-thumb-card');
      if (!tile) return;
      const idx = Array.from(list.querySelectorAll('.rp-thumb-card')).indexOf(tile);
      if (idx < 0 || idx >= items.length) return;
      // Remember how far down the list the patron is, in this screen's stack entry and its
      // history entry, so the on-screen back arrow, the browser/phone Back button and a reload
      // all return to the same spot instead of the top of the list.
      if (ownEntry && state.navStack[state.navStack.length - 1] === ownEntry) {
        ownEntry.params = { ...ownEntry.params, sort, loaded: items.length, scrollTop: contentPanel.scrollTop };
        recordHistory(); // same view: replaces this screen's history entry
      }
      navigateSub('album-detail', { albumId: items[idx].albumId });
    });

    contentPanel.querySelectorAll('.artist-tab[data-sort]').forEach(btn => {
      btn.addEventListener('click', () => {
        if (btn.dataset.sort === sort) return;
        sort = btn.dataset.sort;
        contentPanel.querySelectorAll('.artist-tab[data-sort]')
          .forEach(b => b.classList.toggle('active', b === btn));
        if (ownEntry && state.navStack[state.navStack.length - 1] === ownEntry) {
          // A new sort starts at the top: drop any saved position from the previous sort.
          const { loaded, scrollTop, ...rest } = ownEntry.params;
          ownEntry.params = { ...rest, sort };
          recordHistory(); // same view: replaces this screen's history entry
        }
        generation += 1;
        items = [];
        nextPage = 0;
        exhausted = false;
        loading = false;
        list.innerHTML = '';
        contentPanel.scrollTop = 0;
        loadInitial();
      });
    });

    setContentPanelScrollHandler(() => {
      if (contentPanel.scrollTop + contentPanel.clientHeight >= contentPanel.scrollHeight - 150) {
        loadPage();
      }
    });

    loadInitial();
  }

  function renderGenreDetail(params = {}) {
    renderAlbumBrowseScreen(params.genreName || 'Genre', params, [
      { key: 'popularity', label: 'Popularity' },
      { key: 'artist', label: 'Artist' },
      { key: 'album', label: 'Album' },
    ]);
  }

  function renderBrowseMusic(params = {}) {
    renderAlbumBrowseScreen('Browse Music', params, [
      { key: 'album', label: 'Album' },
      { key: 'artist', label: 'Artist' },
    ]);
  }

  function songListRowHtml(s) {
    const art = s.albumId != null
      ? `<img class="result-thumb" src="${API_BASE}/api/locations/${state.locationId}/song-library/albums/${s.albumId}/coverArt" alt=""
              onerror="if(jukeRetryImg(this))return;this.outerHTML='<div class=\\'result-thumb-placeholder\\'>&#127925;</div>'">`
      : `<div class="result-thumb-placeholder">&#127925;</div>`;
    return `<div class="result-row">
      ${art}
      <div class="result-info">
        <div class="result-title">${escHtml(s.songName || '')}</div>
        <div class="result-sub">${escHtml(artistWithGenreText(s))}</div>
      </div>
    </div>`;
  }

  // Second line of the Albums/Songs Hot Here lists, matching the JFC/Swing UI's results columns:
  // the artist, followed in genre mode by the (song's) album genre in parentheses, e.g.
  // "Compilations (Hip Hop)" or "Queen (Classic Rock)". Albums outside any genre folder
  // (song-library.use-genre=false) carry no genreId, so only the artist is shown.
  function artistWithGenreText(item) {
    const genreName = item.genreId != null ? (item.genreName || '').trim() : '';
    return (item.artistName || '') + (genreName ? ` (${genreName})` : '');
  }

  function artistListRowHtml(a) {
    const art = (a.albums && a.albums.length && a.albums[0].albumId != null)
      ? `<img class="result-thumb" src="${API_BASE}/api/locations/${state.locationId}/song-library/albums/${a.albums[0].albumId}/coverArt" alt=""
              onerror="if(jukeRetryImg(this))return;this.outerHTML='<div class=\\'result-thumb-placeholder\\'>&#127911;</div>'">`
      : `<div class="result-thumb-placeholder">&#127911;</div>`;
    return `<div class="result-row">
      ${art}
      <div class="result-info">
        <div class="result-title">${escHtml(a.artistName || '')}</div>
        <div class="result-sub">${escHtml(artistSubText(a))}</div>
      </div>
    </div>`;
  }

  function albumListRowHtml(a) {
    const art = a.albumId != null
      ? `<img class="result-thumb" src="${API_BASE}/api/locations/${state.locationId}/song-library/albums/${a.albumId}/coverArt" alt=""
              onerror="if(jukeRetryImg(this))return;this.outerHTML='<div class=\\'result-thumb-placeholder\\'>&#128191;</div>'">`
      : `<div class="result-thumb-placeholder">&#128191;</div>`;
    return `<div class="result-row">
      ${art}
      <div class="result-info">
        <div class="result-title">${escHtml(a.albumName || '')}</div>
        <div class="result-sub">${escHtml(artistWithGenreText(a))}</div>
      </div>
    </div>`;
  }

  // ── Header data loaders ─────────────────────────────────────────────────
  async function loadCredits(widget) {
    if (!state.token) {
      state.numCredits = 0;
      if (widget) widget.textContent = creditsWidgetText(0);
      return;
    }
    try {
      const profile = await api('/api/users/me');
      state.numCredits = balanceAt(profile, state.locationId);
      if (widget) widget.textContent = creditsWidgetText(state.numCredits);
    } catch {
      state.numCredits = 0;
      if (widget) widget.textContent = creditsWidgetText(0);
    }
  }

  async function loadNowPlaying(widget) {
    if (!widget) return;
    try {
      const song = await api('/api/song-player/nowPlayingSong');
      // Initial "View Queue" visibility, before any /topic/queue push arrives:
      // hidden unless something is actually playing right now.
      state.queueHasSongs = !!song;
      setNowPlayingWidget(widget, song);
    } catch {
      state.queueHasSongs = false;
      setNowPlayingWidget(widget, null);
    }
  }

  // Toggles the "View Queue" button per state.queueHasSongs without touching the
  // rest of the now-playing widget markup (used by the live /topic/queue handler).
  function updateViewQueueVisibility() {
    const btn = document.getElementById('viewQueueBtn');
    if (btn) btn.hidden = !state.queueHasSongs;
  }

  function setNowPlayingWidget(widget, song) {
    const viewQueueBtnHtml =
      `<button class="now-playing-view-queue" id="viewQueueBtn" ${state.queueHasSongs ? '' : 'hidden'}>View Queue</button>`;
    if (!song) {
      widget.innerHTML = `
        <div class="now-playing-idle">
          <div class="now-playing-title-row">
            <div class="idle-title">No music playing</div>
            ${viewQueueBtnHtml}
          </div>
          <div class="idle-sub">Let's play some music!</div>
        </div>`;
    } else {
      const crawlText = `${escHtml(song.artistName || '')}${song.albumName ? ' &middot; ' + escHtml(song.albumName) : ''}`;
      widget.innerHTML = `
        <img class="now-playing-album-link" src="${API_BASE}/api/locations/${state.locationId}/song-library/albums/${song.albumId}/coverArt" alt="${escHtml(song.albumName || '')}"
             onerror="if(jukeRetryImg(this))return;this.remove()">
        <div class="now-playing-text">
          <div class="now-playing-title-row">
            <div class="song-name now-playing-album-link">${escHtml(song.songName || '')}</div>
            ${viewQueueBtnHtml}
          </div>
          <div class="now-playing-crawl-wrap now-playing-album-link">
            <div class="now-playing-crawl">${crawlText}&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;${crawlText}</div>
          </div>
        </div>`;
      wireNowPlayingAlbumLinks(widget, song);
    }
    document.getElementById('viewQueueBtn')?.addEventListener('click', () => navigateSub('song-queue'));
  }

  // Tapping the currently playing song (its art or text) opens that song's album.
  function wireNowPlayingAlbumLinks(container, song) {
    if (song?.albumId == null) return;
    container.querySelectorAll('.now-playing-album-link').forEach(el => {
      el.addEventListener('click', () => navigateSub('album-detail', { albumId: song.albumId }));
    });
  }

  // ── Add Funds tab content ───────────────────────────────────────────────
  async function loadAddFunds(container) {
    // Credits are bought for one location and can be used only there, so a location must be
    // selected first.
    if (state.locationId == null) {
      container.innerHTML = '<div class="stub-placeholder">Select a location to add funds. '
        + 'Credits are bought for one location and can be used only there.</div>';
      return;
    }
    // Card payments need a secure connection to the server: a private server without HTTPS gets
    // none. (Not applied to the default server, so a local http://localhost dev server still works.)
    if (savedServerUrl() && API_BASE.startsWith('http:')) {
      container.innerHTML = '<div class="stub-placeholder">Add Funds is not available, because this '
        + 'server does not use HTTPS. To change servers, tap the account icon and choose Settings.</div>';
      return;
    }
    container.innerHTML = '<div class="stub-placeholder">Loading packages…</div>';
    try {
      const packages = await api(`/api/users/credit-packages${locationQuery()}`);
      renderAddFundsContent(container, packages);
    } catch {
      container.innerHTML = '<div class="stub-placeholder">Could not load packages.</div>';
    }
  }

  function renderAddFundsContent(container, packages) {
    let selectedId = packages[0]?.id || '';

    // Each package is labelled with its total credits (credits + bonus). Not songs or a price per
    // song: priority plays and queue changes cost more than a normal play, so a song count would
    // overstate what the credits buy.
    function packageCardHtml(pkg) {
      const selected = pkg.id === selectedId;
      const totalCredits = pkg.credits + pkg.bonusCredits;
      return `
        <div class="package-card ${selected ? 'selected' : ''}" data-id="${pkg.id}">
          <input type="radio" class="package-radio" name="package" value="${pkg.id}"
                 ${selected ? 'checked' : ''}>
          <span class="package-coin-icon">&#129689;</span>
          <div class="package-details">
            <div class="package-credits-amount"><strong>${totalCredits}</strong> Credits</div>
            ${pkg.bonusCredits > 0
              ? `<span class="package-bonus-tag">+${pkg.bonusCredits} BONUS CREDIT${pkg.bonusCredits === 1 ? '' : 'S'}</span>`
              : ''}
          </div>
          <div class="package-price-box">
            ${pkg.badge ? `<div class="package-badge-label">&#11088; ${pkg.badge}</div>` : ''}
            <div class="package-price-amount">$${Number(pkg.priceUsd).toFixed(0)}</div>
          </div>
        </div>`;
    }

    const locationName = state.currentLocation?.name || 'this location';
    container.innerHTML = `
      <div class="add-funds-content">
        <div class="add-funds-location-notice">
          Credits for <strong>${escHtml(locationName)}</strong>. They can be used only at this location.
        </div>
        <div id="packagesContainer">
          ${packages.map(packageCardHtml).join('')}
        </div>

        <button class="add-funds-action-btn" id="addFundsBtn">Select Payment Method</button>
      </div>`;

    container.querySelectorAll('.package-card').forEach((card) => {
      card.addEventListener('click', () => {
        selectedId = card.dataset.id;
        container.querySelectorAll('.package-card').forEach((c) => {
          c.classList.toggle('selected', c.dataset.id === selectedId);
          c.querySelector('.package-radio').checked = c.dataset.id === selectedId;
        });
      });
    });

    document.getElementById('addFundsBtn').addEventListener('click', () => {
      const pkg = packages.find(p => p.id === selectedId);
      if (pkg) showPaymentMethodSheet(pkg, (response) => renderTransactionSuccess(response));
    });
  }

  // ── Sub-screen: My Account ──────────────────────────────────────────────

  // The version text in the Settings header and on the Help screen. On the web: the UI version
  // (js/version.js), e.g. "1.0.0.38". In the native app only the store version, from the
  // @capacitor/app plugin -- e.g. "1.0.10" (versionName on Android, CFBundleShortVersionString on
  // iOS).
  const APP_PLUGIN = 'App';
  let nativeAppInfoPromise = null;

  function nativeAppInfo() {
    if (!nativePluginAvailable(APP_PLUGIN)) return Promise.resolve(null);
    if (!nativeAppInfoPromise) {
      nativeAppInfoPromise = window.Capacitor.nativePromise(APP_PLUGIN, 'getInfo', {})
        .catch(() => null);
    }
    return nativeAppInfoPromise;
  }

  function versionText(appInfo) {
    const version = appInfo && appInfo.version ? appInfo.version : window.JUKEANATOR_UI_VERSION;
    return version ? ` (${version})` : '';
  }

  async function renderMyAccount(_params = {}) {
    contentPanel.innerHTML = subScreenShell('My Account', '<div class="stub-placeholder">Loading…</div>');
    wireBackBtn();

    let profile;
    try {
      profile = await api('/api/users/me');
    } catch {
      contentPanel.querySelector('.sub-content').innerHTML = '<div class="stub-placeholder">Could not load account.</div>';
      return;
    }

    const numCredits = balanceAt(profile, state.locationId);
    const currentName = state.currentLocation?.name;
    const balance = `${numCredits} Credits${currentName ? ` at ${escHtml(currentName)}` : ''}`;
    // Credits at the patron's other locations, so they know where their balances are.
    const otherBalances = (profile.balances || [])
      .filter(b => b.locationId !== state.locationId && b.numCredits > 0)
      .map(b => `<div class="funds-other">${b.numCredits} Credits at ${escHtml(b.locationName || ('location ' + b.locationId))}</div>`)
      .join('');

    // Free play: no funds to show and no purchases or spending to list.
    contentPanel.querySelector('.sub-content').innerHTML = `
      ${freePlay() ? '' : `
      <div class="account-funds-box">
        <div class="funds-icon">&#128176;</div>
        <div>
          <div class="funds-label">Current Funds:</div>
          <div class="funds-amount">${balance}</div>
          ${otherBalances}
        </div>
      </div>`}

      <div class="menu-section-label">Personal</div>
      <div class="menu-list">
        <button class="menu-row" id="manageAccountBtn">
          <span class="menu-row-icon">&#128100;</span>
          <span class="menu-row-label">Manage Account</span>
          <span class="menu-row-arrow">&#8250;</span>
        </button>
        ${freePlay() ? '' : `
        <button class="menu-row" id="transactionHistoryBtn">
          <span class="menu-row-icon">&#128203;</span>
          <span class="menu-row-label">Transaction History</span>
          <span class="menu-row-arrow">&#8250;</span>
        </button>`}
      </div>

      <div class="menu-section-label">General</div>
      <div class="menu-list">
        <button class="menu-row" id="helpBtn">
          <span class="menu-row-icon">&#10067;</span>
          <span class="menu-row-label">Help</span>
          <span class="menu-row-arrow">&#8250;</span>
        </button>
        <button class="menu-row" id="termsBtn">
          <span class="menu-row-icon">&#128196;</span>
          <span class="menu-row-label">Terms and Conditions</span>
          <span class="menu-row-arrow">&#8250;</span>
        </button>
        <button class="menu-row" id="privacyBtn">
          <span class="menu-row-icon">&#128274;</span>
          <span class="menu-row-label">Privacy Policy</span>
          <span class="menu-row-arrow">&#8250;</span>
        </button>
        ${state.geoFence?.allowSimulatedPosition ? `
        <button class="menu-row" id="simulateLocationBtn">
          <span class="menu-row-icon">&#128205;</span>
          <span class="menu-row-label">Simulate My Location (QA)</span>
          <span class="menu-row-arrow">&#8250;</span>
        </button>` : ''}
      </div>

      <button class="menu-list logout-row" id="logoutBtn">Log Out</button>`;

    document.getElementById('manageAccountBtn').addEventListener('click', () => navigateSub('manage-account', { profile }));
    document.getElementById('transactionHistoryBtn')?.addEventListener('click', () => navigateSub('transaction-history'));
    document.getElementById('helpBtn').addEventListener('click', () => navigateSub('help'));
    document.getElementById('termsBtn').addEventListener('click', () => navigateSub('terms'));
    document.getElementById('privacyBtn').addEventListener('click', () => navigateSub('privacy'));
    document.getElementById('simulateLocationBtn')?.addEventListener('click', showSimulateLocationDialog);
    document.getElementById('logoutBtn').addEventListener('click', async () => {
      signOut();
      await refreshLocations();
      renderMain('music');
    });
  }

  // ── Sub-screen: Manage Account ──────────────────────────────────────────
  function renderManageAccount(params = {}) {
    contentPanel.innerHTML = subScreenShell('Manage Account', `
      <div class="menu-list">
        <button class="menu-row" id="userProfileBtn">
          <span class="menu-row-icon">&#128100;</span>
          <span class="menu-row-label">User Profile</span>
          <span class="menu-row-arrow">&#8250;</span>
        </button>
        <button class="menu-row" id="changePasswordBtn">
          <span class="menu-row-icon">&#128272;</span>
          <span class="menu-row-label">Password</span>
          <span class="menu-row-arrow">&#8250;</span>
        </button>
        <button class="menu-row danger" id="deleteAccountBtn">
          <span class="menu-row-icon danger-icon">&#128465;</span>
          <span class="menu-row-label">Delete Account</span>
          <span class="menu-row-arrow">&#8250;</span>
        </button>
      </div>`);

    wireBackBtn();
    document.getElementById('userProfileBtn').addEventListener('click', () => navigateSub('user-profile', params));
    document.getElementById('changePasswordBtn').addEventListener('click', () => navigateSub('change-password'));
    document.getElementById('deleteAccountBtn').addEventListener('click', () => navigateSub('delete-account'));
  }

  // ── Sub-screen: User Profile ────────────────────────────────────────────
  async function renderUserProfile(params = {}) {
    let profile = params.profile;
    if (!profile) {
      try { profile = await api('/api/users/me'); } catch { profile = {}; }
    }

    contentPanel.innerHTML = subScreenShell('User Profile', `
      <div class="form-group">
        <label class="form-label">Email Address</label>
        <input class="form-input" type="email" id="profileEmail" value="${profile.emailAddress || ''}" readonly>
      </div>
      <div class="form-group">
        <label class="form-label">First Name</label>
        <input class="form-input" type="text" id="profileFirstName" value="${profile.firstName || ''}">
      </div>
      <div class="form-group">
        <label class="form-label">Last Name</label>
        <input class="form-input" type="text" id="profileLastName" value="${profile.lastName || ''}">
      </div>
      <div class="form-spacer"></div>
      <div class="form-actions">
        <button class="form-btn cancel" id="cancelProfileBtn">Cancel</button>
        <button class="form-btn save" id="saveProfileBtn">Save</button>
      </div>`);

    wireBackBtn();
    document.getElementById('cancelProfileBtn').addEventListener('click', goBack);
    document.getElementById('saveProfileBtn').addEventListener('click', async () => {
      const btn = document.getElementById('saveProfileBtn');
      btn.disabled = true;
      btn.textContent = 'Saving…';
      try {
        await api('/api/users/me', {
          method: 'PUT',
          body: JSON.stringify({
            firstName: document.getElementById('profileFirstName').value,
            lastName: document.getElementById('profileLastName').value,
          }),
        });
        goBack();
      } catch (err) {
        btn.textContent = 'Save';
        btn.disabled = false;
        showAppAlert({ title: 'Edit Profile', message: err.status === 400 && err.serverMessage
          ? err.serverMessage : 'Could not save your profile. Please try again.' });
      }
    });
  }

  // ── Sub-screen: Change Password ─────────────────────────────────────────
  function renderChangePassword() {
    contentPanel.innerHTML = subScreenShell('Password', `
      <div class="form-group">
        <label class="form-label" for="currentPassword">Current Password</label>
        ${peekablePassword('currentPassword', { className: 'form-input',
          placeholder: 'Enter current password', autocomplete: 'current-password' })}
      </div>
      <div class="form-group">
        <label class="form-label" for="newPassword">New Password</label>
        ${peekablePassword('newPassword', { className: 'form-input', placeholder: 'Enter new password' })}
      </div>
      <div class="form-group">
        <label class="form-label" for="confirmPassword">Confirm New Password</label>
        ${peekablePassword('confirmPassword', { className: 'form-input', placeholder: 'Confirm new password' })}
      </div>
      <div class="password-hint">${PASSWORD_POLICY_TEXT}</div>
      <div id="pwError" class="form-error"></div>
      <div class="form-spacer"></div>
      <div class="form-actions">
        <button class="form-btn cancel" id="cancelPwBtn">Cancel</button>
        <button class="form-btn save" id="savePwBtn">Save</button>
      </div>`);

    wireBackBtn();
    wirePasswordPeeks(contentPanel);
    wirePasswordValidity(document.getElementById('newPassword'),
      document.getElementById('confirmPassword'));
    document.getElementById('cancelPwBtn').addEventListener('click', goBack);
    document.getElementById('savePwBtn').addEventListener('click', async () => {
      const current = document.getElementById('currentPassword').value;
      const newPw = document.getElementById('newPassword').value;
      const confirm = document.getElementById('confirmPassword').value;
      const errEl = document.getElementById('pwError');
      errEl.textContent = '';
      const problem = passwordProblem(newPw);
      if (problem) { errEl.textContent = problem; return; }
      if (newPw !== confirm) { errEl.textContent = 'New passwords do not match.'; return; }
      const btn = document.getElementById('savePwBtn');
      btn.disabled = true; btn.textContent = 'Saving…';
      try {
        await api('/api/users/change-password', {
          method: 'POST',
          // Signs out every other device; this one stays signed in.
          body: JSON.stringify({
            currentPassword: current, newPassword: newPw, currentRefreshToken: state.refreshToken,
          }),
        });
        updateBiometricPassword(state.emailAddress, newPw); // Biometric Login keeps working
        goBack();
      } catch (err) {
        // A wrong current password (400) and the server's password rules both explain themselves.
        errEl.textContent = err.geoFence || err.status === 400
          ? (err.serverMessage || err.message) : 'Could not change your password. Please try again.';
        btn.disabled = false; btn.textContent = 'Save';
      }
    });
  }

  // ── Sub-screen: Delete Account ──────────────────────────────────────────
  function renderDeleteAccount() {
    contentPanel.innerHTML = subScreenShell('Delete Account', `
      <div class="delete-confirm-box">
        <div class="delete-warning-icon">&#9888;&#65039;</div>
        <p class="delete-warning-text">
          Are you sure you want to delete your account?<br>
          This action <strong>cannot be undone</strong>.
        </p>
      </div>
      <div id="deleteError" class="form-error"></div>
      <div class="form-actions">
        <button class="form-btn cancel" id="cancelDeleteBtn">Cancel</button>
        <button class="form-btn delete-btn" id="confirmDeleteBtn">Delete Account</button>
      </div>`);

    wireBackBtn();
    document.getElementById('cancelDeleteBtn').addEventListener('click', goBack);
    document.getElementById('confirmDeleteBtn').addEventListener('click', async () => {
      const btn = document.getElementById('confirmDeleteBtn');
      btn.disabled = true; btn.textContent = 'Deleting…';
      try {
        await api('/api/users/me', { method: 'DELETE' });
        localStorage.removeItem(LAST_LOGIN_EMAIL_KEY); // the account is gone: nothing to prefill
        if (biometricLoginEmail() === state.emailAddress) disableBiometricLogin();
        clearAuth();
        renderMain('music');
      } catch {
        document.getElementById('deleteError').textContent = 'Delete account not yet available.';
        btn.disabled = false; btn.textContent = 'Delete Account';
      }
    });
  }

  // ── Sub-screens: Terms and Conditions / Privacy Policy ──────────────────
  // The wording matches the website's /terms_and_conditions.html and /privacy_policy.html (only
  // the sections that apply to the Mobile App); keep the two in step when either changes.
  // Links to the other legal screen carry data-nav and are wired by renderLegal().

  const TERMS_HTML = `
    <p><i>Effective December 4, 2026</i></p>
    <p>These Terms and Conditions apply to the JukeANator Mobile App (on iPhone and Android, or in a web browser at www.jukeanator.com) provided by Digital Jukebox Technologies, LLC
    (&quot;DJT&quot;, &quot;we&quot;).</p>

    <h5>Mobile App Accounts</h5>
    <p>You must provide accurate information when you create an account and verify your email address before signing in. You are
    responsible for keeping your password confidential and for all activity under your account.</p>

    <h5>Credits</h5>
    <p>Credits are purchased in the Mobile App for one jukebox location, the location selected in the app at the time of purchase,
    and can be used only to queue songs on that location's JukeANator jukebox. They cannot be used at any other location. Credits
    have no cash value, cannot be transferred to another account and are non-refundable, except as required by law or where a charge was
    made in error. The jukebox owner sets the songs available, the credit cost of each play and whether requests are accepted, and a
    request may be declined (for example, when the queue is full or you are not at the location). If you believe you were charged in error,
    email support (at) jukeanator.com.</p>

    <h5>Acceptable Use</h5>
    <p>You may not misuse the website, the Mobile App or the jukeboxes, including by attempting to bypass location checks or credit
    charges, interfering with their operation, or accessing another person's account.</p>

    <h5>Payments</h5>
    <p>Credit card, PayPal, Venmo, Google Pay and Apple Pay payments are processed by PayPal, including Braintree (a PayPal service). See our
    <a href="#" data-nav="privacy">Privacy Policy</a>.</p>

    <h5>Copyright and Trademark Notice</h5>
    <p>Unless otherwise specified, all materials appearing on this website and in the Mobile App, including the text, design, logos,
    graphics, icons and images, as well as the selection, assembly and arrangement thereof, are the sole property of Digital Jukebox
    Technologies, LLC, Copyright &copy;2004-2026, ALL RIGHTS RESERVED. No materials may be copied, reproduced, modified, republished,
    uploaded, posted, transmitted or distributed in any form or by any means without our prior written permission. All rights not expressly
    granted herein are reserved. Album cover art and song information remain the property of their respective owners.</p>

    <h5>Other Conditions</h5>
    <p>We may change this website, the Mobile App and these Terms and Conditions at any time; the effective date above shows when they
    were last changed. These Terms and Conditions are governed by the laws of the State of Michigan, United States. Questions may be sent to
    support (at) jukeanator.com.</p>`;

  const PRIVACY_HTML = `
    <p><i>Effective December 4, 2026</i></p>
    <p>This Privacy Policy describes how Digital Jukebox Technologies, LLC (&quot;DJT&quot;, &quot;we&quot;) collects, uses and protects
    personal information when you use the www.jukeanator.com website, the JukeANator Mobile App (on iPhone and Android, or in a web browser at www.jukeanator.com) and JukeANator jukeboxes.</p>

    <h5>Information We Collect</h5>
    <ul>
      <li><b>Account information (Mobile App):</b> first name, last name, email address and password. Passwords are stored only in
      encrypted (hashed) form.</li>
      <li><b>App activity:</b> your credit balance and credit purchases at each jukebox location, the songs you queue, your play and
      search history and your playlists, so the app can show them back to you.</li>
      <li><b>Location:</b> at jukeboxes that accept song requests only from people on the premises, the app asks your device for its
      location when you queue a song and sends it with that request so the jukebox can confirm that you are nearby. Your location is
      checked and is not stored. If you deny location access, you will not be able to queue songs at those jukeboxes.</li>
      <li><b>Voice search:</b> if you tap the microphone in the search bar, the app uses your device's speech
      recognition to turn what you say into search words. The recognized words are used as your search, the same as a typed search.
      Depending on your device and browser, the speech recognition service (for example Apple on an iPhone, or Google on Android and
      in Chrome) may process the audio on its own servers under its own privacy policy. DJT does not receive or store recordings of
      your voice. The microphone is used only while voice search is listening, and you can always type your search instead.</li>
      <li><b>Technical information:</b> as with most websites, our servers record information such as your IP address, browser type
      and operating system.</li>
    </ul>

    <h5>How We Use Information</h5>
    <p>We use this information to create and operate your account, to verify your email address, to add purchased credits to your
    account and play the songs you request, to respond to customer service requests, and to keep our services secure. We do not sell or
    rent your personal information.</p>

    <h5>Payments</h5>
    <p>Payments are processed by PayPal, including Braintree (a PayPal service) for credit and debit card, PayPal, Venmo, Google Pay and
    Apple Pay payments in the Mobile App. You provide your payment details directly to the payment processor; DJT does not receive or
    store your full card number. The payment processor's privacy policy applies to the information you provide to it.
    If you choose to save a card for your next purchase, Braintree stores it for you: the app shows only its type, last four digits
    and expiry date, you can remove it at any time from the Payment Methods screen, and closing your account deletes your saved cards.</p>

    <h5>Cookies and Local Storage</h5>
    <p>The Mobile App stores your sign-in token, email address and recent searches on your device so that you stay signed in. We do
    not use advertising or tracking cookies.</p>

    <h5>Access, Correction and Deletion</h5>
    <p>You can view and update your account information in the Mobile App under <b>Manage Account</b>, and you can delete your account
    there with <b>Delete Account</b>. For any other request, or for questions about this policy, email support (at) jukeanator.com. See
    also the <a href="#" data-nav="terms">Terms and Conditions</a>.</p>

    <h5>Changes to This Policy</h5>
    <p>We may update this policy from time to time. The effective date above shows when it was last changed.</p>`;

  function renderLegal(title, bodyHtml) {
    contentPanel.innerHTML = subScreenShell(title, `<div class="legal-content">${bodyHtml}</div>`);
    contentPanel.querySelectorAll('.legal-content a[data-nav]').forEach((link) => {
      link.addEventListener('click', (e) => {
        e.preventDefault();
        navigateSub(link.dataset.nav);
      });
    });
    wireBackBtn();
  }

  // ── Sub-screen: Settings ────────────────────────────────────────────────
  // These are settings of this app on this device, not of a user: reachable from the account icon
  // menu whether or not anyone is signed in.
  function renderSettings() {
    const currentServer = displayedServerUrl(savedServerUrl());
    const publicServer = displayedServerUrl('');
    const usingPrivate = !isDefaultServerUrl(savedServerUrl());
    // The Private Server URL field shows the private server in use, or else the one used most
    // recently, so choosing Private Server URL is enough to switch back to it.
    const privateServer = usingPrivate ? currentServer : (serverUrlHistory()[0] || '');
    // Free play: nothing is ever spent, so there is nothing to confirm.
    // The version is in the header so anyone can see it, without having to sign in.
    contentPanel.innerHTML = subScreenShell(`Settings<span id="settingsVersion">${escHtml(versionText(null))}</span>`, `
      ${freePlay() ? '' : `
      <div class="menu-list settings-list">
        <label class="settings-row" for="confirmPurchaseToggle">
          <span class="settings-row-label">Confirm Purchase</span>
          <span class="toggle-switch">
            <input type="checkbox" role="switch" id="confirmPurchaseToggle" ${confirmPurchaseEnabled() ? 'checked' : ''}>
            <span class="toggle-track"><span class="toggle-thumb"></span></span>
          </span>
        </label>
        <div class="settings-desc">Present a confirmation screen before funds are used to play music or to change the song queue.</div>
      </div>

      <div class="menu-list settings-list">
        <label class="settings-row" for="confirmResultsToggle">
          <span class="settings-row-label">Confirm Results</span>
          <span class="toggle-switch">
            <input type="checkbox" role="switch" id="confirmResultsToggle" ${confirmResultsEnabled() ? 'checked' : ''}>
            <span class="toggle-track"><span class="toggle-thumb"></span></span>
          </span>
        </label>
        <div class="settings-desc">Present a summary after funds are used to play music or to change the song queue.</div>
      </div>`}

      <div id="biometricSettingSlot" hidden></div>

      <div class="menu-list settings-list settings-server-card" role="radiogroup" aria-label="Server">
        <div class="settings-server-option">
          <label class="settings-radio-row" for="serverPublicRadio">
            <input type="radio" name="serverChoice" id="serverPublicRadio" value="public" ${usingPrivate ? '' : 'checked'}>
            <span class="settings-row-label">Public Server URL</span>
          </label>
          <div class="settings-server-value">
            <span class="settings-public-url">${escHtml(publicServer)}</span>
            <button type="button" class="settings-btn primary small" id="serverResetBtn">Reset</button>
          </div>
        </div>
        <div class="settings-server-option">
          <label class="settings-radio-row" for="serverPrivateRadio">
            <input type="radio" name="serverChoice" id="serverPrivateRadio" value="private" ${usingPrivate ? 'checked' : ''}>
            <span class="settings-row-label">Private Server URL</span>
          </label>
          <div class="settings-server-value">
            <div class="settings-combo" id="serverCombo">
              <input class="settings-input" type="url" id="serverUrlInput" inputmode="url"
                autocapitalize="off" autocomplete="off" autocorrect="off" spellcheck="false"
                placeholder="https://jukebox.example.com" aria-label="Private Server URL"
                value="${escHtml(privateServer)}">
              <button type="button" class="settings-combo-toggle" id="serverHistoryBtn"
                aria-label="Previously used private servers" aria-haspopup="listbox" aria-expanded="false">&#9662;</button>
              <div class="settings-combo-list" id="serverHistoryList" role="listbox" hidden></div>
            </div>
            <button type="button" class="settings-btn primary small" id="serverTestBtn"
              aria-label="Test the connection to the Private Server URL">Test</button>
          </div>
        </div>
        <div class="settings-field">
          <div class="settings-status" id="serverConnStatus" role="status" aria-live="polite"></div>
          <div class="settings-status" id="serverUrlStatus" role="status" aria-live="polite"></div>
          <div class="settings-warning" id="serverUrlWarning"></div>
          <div class="settings-btn-row">
            <button class="settings-btn primary" id="serverSaveBtn" disabled>Save</button>
            <button class="settings-btn primary" id="serverCancelBtn" disabled>Cancel</button>
          </div>
        </div>
        <div class="settings-desc">The JukeANator server this app communicates with. Choose a
          Private Server URL to control your own jukebox, e.g. one with a Professional license.</div>
      </div>

      <div id="streamToDeviceSlot">${streamToDeviceSettingHtml()}</div>

      <button class="menu-list logout-row" id="restoreDefaultsBtn">Restore Defaults</button>
      <div class="settings-desc" id="serverBuildDate"></div>`);

    document.getElementById('streamToDeviceSlot').dataset.html = streamToDeviceSettingHtml();
    wireStreamToDeviceSetting();
    // The server this app is talking to right now, not cached -- so a just-rebuilt server shows up
    // here without the page needing anything more than a reload of this screen.
    api('/api/build-info').then(info => {
      const el = document.getElementById('serverBuildDate');
      if (el && info && info.buildDate) el.textContent = `Server build: ${info.buildDate}`;
    }).catch(() => { /* older server without this endpoint */ });
    // Ask the server again: the answer loaded with the page may be out of date (e.g. the page
    // loaded while the server was still starting, before its license check finished).
    loadServerInfo().then(() => {
      const slot = document.getElementById('streamToDeviceSlot');
      if (!slot) return; // left Settings meanwhile
      const html = streamToDeviceSettingHtml();
      if (slot.dataset.html === html) return;
      slot.dataset.html = html;
      slot.innerHTML = html;
      wireStreamToDeviceSetting();
      updateStreamToDevice();
    });

    document.getElementById('confirmPurchaseToggle')?.addEventListener('change', (e) => {
      setConfirmPurchase(e.target.checked);
    });
    document.getElementById('confirmResultsToggle')?.addEventListener('change', (e) => {
      setConfirmResults(e.target.checked);
    });
    wireBiometricSetting();

    function wireStreamToDeviceSetting() {
      document.getElementById('streamToDeviceToggle')?.addEventListener('change', async (e) => {
        if (e.target.checked && !state.token) {
          e.target.checked = false;
          await showAppAlert({
            title: 'Stream to Device',
            message: 'Sign in to this server to use Stream to Device.',
          });
          return;
        }
        setStreamToDevice(e.target.checked);
        streamLog(e.target.checked ? 'Stream to Device turned on' : 'Stream to Device turned off');
        if (e.target.checked) startStreamWebAudio(); // WEB-AUDIO EXPERIMENT (a tap)
        streamPictureLastTouch = 0; // a video playing now is shown at once
        // The toggle is a tap, so the browser lets the stream start playing right away.
        updateStreamToDevice();
      });
      refreshStreamLogView(); // adds the native player's log, in the phone app
      document.getElementById('streamLogClearBtn')?.addEventListener('click', () => {
        localStorage.removeItem(STREAM_LOG_KEY);
        if (nativeStreamPlayerAvailable()) {
          nativeStreamCall('clearLog').catch(() => { /* nothing to clear */ });
        }
        const view = document.getElementById('streamLogView');
        if (view) view.textContent = '';
        const logStatus = document.getElementById('streamLogStatus');
        if (logStatus) logStatus.textContent = '';
      });
      document.getElementById('streamLogSendBtn')?.addEventListener('click', async (e) => {
        const btn = e.currentTarget;
        const logStatus = document.getElementById('streamLogStatus');
        const show = (text, kind) => {
          logStatus.textContent = text;
          logStatus.className = 'settings-status' + (kind ? ' ' + kind : '');
        };
        if (!state.token) { show('Sign in to send the log.', 'error'); return; }
        const entries = await allStreamLogEntries();
        if (!entries.length) { show('The log is empty.', 'error'); return; }
        btn.disabled = true;
        show('Sending…');
        try {
          const res = await api(`/api/locations/${state.locationId}/song-player/streamLog`, {
            method: 'POST',
            body: JSON.stringify({ log: entries.join('\n') }),
          });
          show(`Sent (${res.fileName}).`, 'ok');
        } catch (err) {
          show(`Could not send the log${err && err.status ? ` (error ${err.status})` : ''}.`, 'error');
        } finally {
          btn.disabled = false;
        }
      });
    }

    const input = document.getElementById('serverUrlInput');
    const publicRadio = document.getElementById('serverPublicRadio');
    const privateRadio = document.getElementById('serverPrivateRadio');
    const historyBtn = document.getElementById('serverHistoryBtn');
    const historyList = document.getElementById('serverHistoryList');
    const status = document.getElementById('serverUrlStatus');
    const warning = document.getElementById('serverUrlWarning');
    const testBtn = document.getElementById('serverTestBtn');
    const saveBtn = document.getElementById('serverSaveBtn');
    const cancelBtn = document.getElementById('serverCancelBtn');
    const resetBtn = document.getElementById('serverResetBtn');
    const initialInput = input.value;
    let busy = false;

    function setStatus(text, kind = '') {
      status.textContent = text;
      status.className = 'settings-status' + (kind ? ' ' + kind : '');
    }

    /** The server the chosen option names: { url } ('' for the public server) or { error }. */
    function chosenServer() {
      if (publicRadio.checked) return { url: '' };
      return normalizeServerUrl(input.value);
    }

    function refreshForm() {
      const typed = input.value.trim();
      // Anything different from what is saved: Cancel puts it back. Save also needs an address
      // when Private Server URL is chosen.
      const changed = privateRadio.checked !== usingPrivate
        || (privateRadio.checked && typed !== initialInput);
      saveBtn.disabled = busy || !changed || (privateRadio.checked && !typed);
      cancelBtn.disabled = busy || !changed;
      // Test checks the Private Server URL, so it needs one; Reset has nothing to do when the
      // Public Server URL is already chosen and the private address is as it was.
      testBtn.disabled = busy || !typed;
      resetBtn.disabled = busy || (!privateRadio.checked && typed === initialInput);
      refreshWarning();
    }

    // The HTTPS warning depends on whether the typed server charges (see serverUrlWarning): ask
    // it once typing pauses, then show the warning if it does.
    let warningLookupTimer = null;
    function refreshWarning() {
      const { url } = privateRadio.checked ? normalizeServerUrl(input.value) : {};
      warning.textContent = url ? serverUrlWarning(url) : '';
      clearTimeout(warningLookupTimer);
      if (!url || !serverFreePlayUnknown(url)) return;
      warningLookupTimer = setTimeout(async () => {
        await lookUpServerFreePlay(url);
        if (warning.isConnected) refreshWarning();
      }, 600);
    }

    function choose(isPrivate) {
      (isPrivate ? privateRadio : publicRadio).checked = true;
      setStatus('');
      refreshForm();
    }

    // ── Private Server URL drop-down of the private servers saved before ──
    function closeHistory() {
      historyList.hidden = true;
      historyBtn.setAttribute('aria-expanded', 'false');
      document.removeEventListener('click', onOutsideHistoryClick, true);
    }

    function onOutsideHistoryClick(e) {
      if (!document.getElementById('serverCombo')?.contains(e.target)) closeHistory();
    }

    function renderHistory() {
      const urls = serverUrlHistory();
      historyList.innerHTML = urls.length
        ? urls.map((u, i) => `
          <div class="settings-combo-item" role="option" data-index="${i}">
            <span class="settings-combo-url">${escHtml(u)}</span>
            <button type="button" class="settings-combo-remove" data-index="${i}"
              aria-label="Forget ${escHtml(u)}">&times;</button>
          </div>`).join('')
        : '<div class="settings-combo-empty">No private servers saved yet.</div>';
      historyList.querySelectorAll('.settings-combo-item').forEach((item) => {
        item.addEventListener('click', (e) => {
          const url = urls[parseInt(item.dataset.index, 10)];
          if (e.target.closest('.settings-combo-remove')) {
            forgetServerUrl(url);
            renderHistory();
            return;
          }
          input.value = url;
          closeHistory();
          choose(true);
        });
      });
    }

    historyBtn.addEventListener('click', () => {
      if (!historyList.hidden) { closeHistory(); return; }
      renderHistory();
      historyList.hidden = false;
      historyBtn.setAttribute('aria-expanded', 'true');
      document.addEventListener('click', onOutsideHistoryClick, true);
    });

    publicRadio.addEventListener('change', () => choose(false));
    privateRadio.addEventListener('change', () => { choose(true); input.focus(); });
    input.addEventListener('focus', () => { if (!privateRadio.checked) choose(true); });
    input.addEventListener('input', () => { privateRadio.checked = true; setStatus(''); refreshForm(); });
    input.addEventListener('keydown', (e) => { if (e.key === 'Enter' && !saveBtn.disabled) saveBtn.click(); });

    // Reset: back to the public server, undoing any edit of the private address (Save applies it).
    resetBtn.addEventListener('click', () => {
      input.value = initialInput;
      closeHistory();
      choose(false);
    });

    async function withBusy(work) {
      busy = true;
      refreshForm();
      try {
        return await work();
      } finally {
        busy = false;
        refreshForm();
      }
    }

    testBtn.addEventListener('click', () => withBusy(async () => {
      const { url, error } = normalizeServerUrl(input.value);
      if (error) { setStatus(error, 'error'); return; }
      setStatus('Testing connection…');
      const result = await testServerConnection(url);
      setStatus(result.message, result.ok ? 'ok' : 'error');
      // Ask again whether it charges: it may not have been reachable before.
      serverFreePlayByUrl.delete(url);
      refreshWarning();
    }));

    cancelBtn.addEventListener('click', () => {
      input.value = initialInput;
      closeHistory();
      choose(usingPrivate);
    });

    saveBtn.addEventListener('click', () => withBusy(async () => {
      const { url, error } = chosenServer();
      if (error) { setStatus(error, 'error'); return; }
      if (url) input.value = url;
      const target = url || publicServer;
      if (url ? url === currentServer : !usingPrivate) { setStatus(''); return; }
      setStatus('Testing connection…');
      const result = await testServerConnection(target);
      setStatus(result.message, result.ok ? 'ok' : 'error');
      if (!result.ok && !await showAppConfirm({
        title: 'Save Anyway?',
        message: `${result.message} Save ${target} anyway?`,
        confirmLabel: 'Save',
      })) return;
      if (!await confirmServerSwitch()) return;
      if (url) rememberServerUrl(url);
      switchServer(url || null);
    }));

    document.getElementById('restoreDefaultsBtn').addEventListener('click', async () => {
      const serverChanges = !!savedServerUrl();
      if (!await showAppConfirm({
        title: 'Restore Defaults',
        message: `${freePlay() ? 'Stream to Device' : 'Confirm Purchase, Confirm Results and Stream to Device'}`
          + ` will be turned off and the server set back to the Public Server URL (${publicServer}).`,
        confirmLabel: 'Restore',
      })) return;
      if (serverChanges && !await confirmServerSwitch()) return;
      setConfirmPurchase(false);
      setConfirmResults(false);
      setStreamToDevice(false);
      updateStreamToDevice();
      if (serverChanges) switchServer(null);
      else renderSettings();
    });

    refreshForm();
    updateServerConnStatus();
    // Native app: show the store version once the plugin answers (the header may be gone by then).
    nativeAppInfo().then((appInfo) => {
      const el = document.getElementById('settingsVersion');
      if (appInfo && el) el.textContent = versionText(appInfo);
    });
    if (serverUnreachable) {
      // Opened from the "Can't reach" screen: the app has nothing else to go back to yet.
      document.querySelector('.bottom-tabs')?.remove();
      document.getElementById('backBtn').addEventListener('click', renderServerUnreachable);
    } else {
      wireBackBtn();
    }
  }

  /** Settings' live "Connected to" / "Not connected to" line under the Private Server URL. */
  function updateServerConnStatus() {
    const el = document.getElementById('serverConnStatus');
    if (!el) return;
    const connected = serverUnreachable ? false : serverConnected;
    el.textContent = connected == null ? ''
      : `${connected ? 'Connected to' : 'Not connected to'} ${serverHostLabel()}`;
    el.className = `settings-status${connected == null ? '' : connected ? ' ok' : ' error'}`;
  }

  /** The server's host (and port) for messages, e.g. "192.168.1.20:8080". */
  function serverHostLabel() {
    const url = displayedServerUrl(savedServerUrl());
    try { return new URL(url).host; } catch { return url; }
  }

  /**
   * Settings > Biometric Login (native app with the plugin only). Turning it on asks for the
   * signed-in account's password, which is checked with the server before it is stored.
   */
  async function wireBiometricSetting() {
    const info = await biometricInfo();
    const slot = document.getElementById('biometricSettingSlot');
    if (!info.available || !slot) return; // or Settings was left meanwhile
    slot.className = 'menu-list settings-list';
    slot.innerHTML = `
      <label class="settings-row" for="biometricSettingToggle">
        <span class="settings-row-label">Biometric Login</span>
        <span class="toggle-switch">
          <input type="checkbox" role="switch" id="biometricSettingToggle" ${biometricLoginEmail() ? 'checked' : ''}>
          <span class="toggle-track"><span class="toggle-thumb"></span></span>
        </span>
      </label>
      <div class="settings-desc">After you sign out, sign back in with ${escHtml(info.label)} instead
        of your password.${biometricLoginEmail() ? ` Set up for ${escHtml(biometricLoginEmail())}.` : ''}</div>`;
    slot.hidden = false;
    document.getElementById('biometricSettingToggle').addEventListener('change', async (e) => {
      const toggle = e.target;
      if (!toggle.checked) {
        await disableBiometricLogin();
        renderSettingsInPlace();
        return;
      }
      toggle.checked = false; // until the password is confirmed
      if (!state.token || !state.emailAddress) {
        await showAppAlert({
          title: 'Biometric Login',
          message: 'Sign in with your password, with Enable Biometric Login turned on, to set it up.',
        });
        return;
      }
      const emailAddress = state.emailAddress;
      const saved = await showAppPrompt({
        title: `Enter the password for ${emailAddress}`,
        inputType: 'password',
        trim: false,
        maxLength: 72,
        saveLabel: 'Turn On',
        onSave: async (password) => {
          // fetch, not api(): a wrong password's 401 must not sign this device out.
          let res;
          try {
            res = await fetch(`${API_BASE}/api/users/login`, {
              method: 'POST',
              headers: { 'Content-Type': 'application/json' },
              body: JSON.stringify({ emailAddress, password, rememberMe: false, clientType: CLIENT_TYPE }),
            });
          } catch {
            return 'Could not reach the server. Please try again.';
          }
          if (res.status === 429) {
            const body = await res.json().catch(() => null);
            return (body && body.message)
              || 'Too many failed sign-in attempts. Please try again later.';
          }
          if (!res.ok) return 'That password is not correct.';
          return await enableBiometricLogin(emailAddress, password)
            ? null : `Could not set up ${info.label} on this device.`;
        },
      });
      if (saved != null) renderSettingsInPlace();
    });
  }

  /** Redraws Settings if it is still showing (as Restore Defaults does). */
  function renderSettingsInPlace() {
    if (document.getElementById('biometricSettingSlot')) renderSettings();
  }

  /** On the sign-in screens: which private server the account is on, or '' for the default. */
  function privateServerNoteHtml() {
    if (!savedServerUrl()) return '';
    return `<div class="auth-server-note">Private server: ${escHtml(new URL(API_BASE).host)}</div>`;
  }

  /** The warning shown under the Private Server URL for `url`, or ''. */
  function serverUrlWarning(url) {
    if (!url.startsWith('http:') || isDefaultServerUrl(url)) return '';
    if (serverUrlBlockedAsMixedContent(url)) {
      return 'Your browser blocks connections to a server without HTTPS from this secure page. '
        + `Open ${url}/app/ in your browser instead.`;
    }
    // Only a server known to charge has Add Funds at all: none for a free play server (e.g. a
    // Professional license), nor while it is unknown (not asked yet, or not reachable).
    return serverFreePlayByUrl.get(url) === false
      ? 'Add Funds will not work with a server that does not use HTTPS.' : '';
  }

  /**
   * Private Server URL -> whether that server is in free play (true), charges (false), or could not
   * be asked (null). Filled in by lookUpServerFreePlay for Settings' HTTPS warning.
   */
  const serverFreePlayByUrl = new Map();

  /** True when Settings still has to ask `url` whether it is in free play (see serverUrlWarning). */
  function serverFreePlayUnknown(url) {
    return url.startsWith('http:') && !isDefaultServerUrl(url)
      && !serverUrlBlockedAsMixedContent(url) && !serverFreePlayByUrl.has(url);
  }

  /** Asks the server at `url` whether it is in free play, recording the answer by URL. */
  async function lookUpServerFreePlay(url) {
    let free = null;
    try {
      // No locationId: a standalone server prices its own location.
      const res = await fetch(`${url}/api/users/pricing-config`,
        { cache: 'no-store', signal: timeoutSignal(PROBE_TIMEOUT_MS) });
      if (res.ok) free = !!(await res.json()).freePlay; // an older server never says: it charges
    } catch { /* unreachable: leave it unknown */ }
    serverFreePlayByUrl.set(url, free);
  }

  /**
   * True when this page (served over HTTPS, in a browser) may not call `url` at all: browsers
   * block http:// requests from https:// pages, except to this computer itself. The native app is
   * built to allow them (see mobile/capacitor.config.json).
   */
  function serverUrlBlockedAsMixedContent(url) {
    if (IN_NATIVE_APP || window.location.protocol !== 'https:' || !url.startsWith('http:')) return false;
    const host = new URL(url).hostname;
    return !(host === 'localhost' || host === '127.0.0.1' || host === '[::1]'
      || host.endsWith('.localhost'));
  }

  /**
   * Checks that `url` answers like a JukeANator server. Resolves to { ok, message }; message is
   * written for the user.
   */
  async function testServerConnection(url) {
    if (serverUrlBlockedAsMixedContent(url)) {
      return { ok: false, message: 'Your browser blocks this connection because the server does not use HTTPS.' };
    }
    let res;
    try {
      res = await fetch(`${url}/api/users/own-location`, {
        cache: 'no-store',
        signal: AbortSignal.timeout ? AbortSignal.timeout(8000) : undefined,
      });
    } catch (err) {
      if (err && err.name === 'TimeoutError') {
        return { ok: false, message: 'Connection failed: the server did not answer in time.' };
      }
      return {
        ok: false,
        message: 'Connection failed: the server could not be reached, or it does not accept '
          + 'connections from this app. Check the address and that the jukebox is running.',
      };
    }
    if (!res.ok) {
      return { ok: false, message: `Connection failed: the server answered with error ${res.status}.` };
    }
    let location = null;
    try {
      const text = await res.text();
      location = text ? JSON.parse(text) : null;
    } catch {
      return { ok: false, message: 'Connection failed: that address is not a JukeANator server.' };
    }
    // The license type, from servers new enough to say (older ones answer 404).
    let license = '';
    let streamNote = '';
    try {
      const infoRes = await fetch(`${url}/api/server-info`, { cache: 'no-store' });
      const info = infoRes.ok ? await infoRes.json() : null;
      if (info && info.licenseType) license = ` (${info.licenseType} license)`;
      if (info && info.streamToDeviceLicensed && !info.streamToDevice && !info.sameMachine) {
        streamNote = ` ${STREAM_NOT_ENABLED_TEXT}`;
      }
    } catch { /* leave it out */ }
    return {
      ok: true,
      message: (location && location.name
        ? `Connection successful: ${location.name}${license}.`
        : `Connection successful${license}.`) + streamNote,
    };
  }

  /**
   * Settings > Stream to Device: only for a customer's own jukebox with a Professional license
   * (never master, see loadServerInfo), and never on the jukebox computer itself (it is already
   * playing the song). '' otherwise.
   */
  function streamToDeviceSettingHtml() {
    const info = state.serverInfo;
    if (!info || !(info.streamToDevice || info.streamToDeviceLicensed)) return '';
    if (!info.streamToDevice && !info.sameMachine) {
      return `
      <div class="menu-list settings-list">
        <div class="settings-row"><span class="settings-row-label">Stream to Device</span></div>
        <div class="settings-desc">${escHtml(STREAM_NOT_ENABLED_TEXT)}</div>
      </div>`;
    }
    if (!info.streamToDevice) return '';
    if (info.sameMachine) {
      return `
      <div class="menu-list settings-list">
        <div class="settings-row"><span class="settings-row-label">Stream to Device</span></div>
        <div class="settings-desc">Not available here: this is the jukebox computer itself, which
          already plays the music.</div>
      </div>`;
    }
    return `
      <div class="menu-list settings-list">
        <label class="settings-row" for="streamToDeviceToggle">
          <span class="settings-row-label">Stream to Device</span>
          <span class="toggle-switch">
            <input type="checkbox" role="switch" id="streamToDeviceToggle" ${streamToDeviceEnabled() && state.token ? 'checked' : ''}>
            <span class="toggle-track"><span class="toggle-thumb"></span></span>
          </span>
        </label>
        <div class="settings-desc">Play the song your jukebox is playing on this ${IN_NATIVE_APP ? 'phone' : 'device'}
          too, in step with the jukebox. Requires signing in.</div>
        ${nativeStreamPlayerAvailable() ? '' : `<div class="settings-desc">${IN_NATIVE_APP
          ? 'This version of the app may stop the music when it is in the background. Update the JukeANator app for background listening.'
          : 'In a browser, music may stop when the page is in the background. Use the JukeANator app for background listening.'}</div>`}
        <details class="stream-log">
          <summary>Stream log</summary>
          <pre id="streamLogView">${escHtml(streamLogEntries().slice().reverse().join('\n'))}</pre>
          <div class="settings-btn-row">
            <button class="settings-btn primary" id="streamLogSendBtn">Send Log to Server</button>
            <button class="settings-btn" id="streamLogClearBtn">Clear Log</button>
          </div>
          <div class="settings-status" id="streamLogStatus" role="status" aria-live="polite"></div>
        </details>
      </div>`;
  }

  /** Confirms signing out when changing servers; true straight away when no one is signed in. */
  function confirmServerSwitch() {
    if (!state.token) return Promise.resolve(true);
    return showAppConfirm({
      title: 'Change Server',
      message: 'Accounts belong to each server, so you will be signed out. '
        + 'You can sign in again on the new server.',
      confirmLabel: 'Continue',
    });
  }

  /** Saves the Private Server URL (null for the default) and restarts the app against it. */
  function switchServer(url) {
    if (state.token) signOut();
    localStorage.removeItem(SELECTED_LOCATION_KEY); // locations belong to the old server
    setServerUrl(url);
    // Start fresh on the home screen: the screens in this tab's history belong to the old server.
    try { history.replaceState(null, ''); } catch { /* reload anyway */ }
    window.location.reload();
  }

  // ── Sub-screen: Help ────────────────────────────────────────────────────
  // One inline document. The table of contents and "Back to top" links scroll within the screen
  // (data-section / data-help-top) instead of using #hash links, which would add browser history
  // entries of their own. Links to Terms and Privacy carry data-nav, as in renderLegal().
  // Free play (see freePlay()): a section whose 4th element is 'paid' is left out, and the
  // style sheet hides .help-paid text (about funds, costs and credits) and shows .help-free text.

  const HELP_SECTIONS = [
    ['help-getting-started', 'Getting Started', `
      <h6>Creating an account</h6>
      <p>Open <b>My Account</b> (the icon at the top right) and choose to register. Enter your first name, last name,
      email address and a password. We email you a link to verify your email address; open it, then sign in.</p>
      <h6>Signing in</h6>
      <p>Sign in with your email address and password. In the iPhone and Android app you stay signed in. In a web
      browser, tick <b>Keep me signed in</b> to stay signed in on that browser.</p>
      <h6>Forgot your password?</h6>
      <p>On the sign-in screen, choose <b>Recover Password</b> and enter your email address. We email you a link
      that is good for one hour. Open it, choose a new password, and you are signed in on that page. Use the new
      password to sign in to the app on your other devices.</p>
      <h6>Biometric login</h6>
      <p>In the iPhone and Android app, turn on <b>Enable Biometric Login</b> when you sign in, or turn on
      <b>Biometric Login</b> in Settings. After you sign out, you can sign back in with your fingerprint or face
      instead of typing your password.</p>
      <h6>Browsing without an account</h6>
      <p>You can browse and search a jukebox's music without signing in. You need an account to
      <span class="help-paid">add funds, play songs, and</span><span class="help-free">play songs and</span>
      keep playlists and favorites.</p>`],

    ['help-location', 'Choosing a Location', `
      <p>Every JukeANator jukebox is a separate location. The location button at the top left of the home screen shows
      the jukebox you are using; tap it to choose another one. The music<span class="help-paid">, the song queue, the
      price of a play and your credits are all</span><span class="help-free"> and the song queue are</span> specific to
      the selected location.</p>
      <p>Some jukeboxes accept songs only from people on the premises. At those locations the app asks for your device's
      location when you play a song, and the song can be played only when you are there. If you deny location access,
      you will not be able to play songs at those jukeboxes.</p>`],

    ['help-adding-funds', 'Adding Funds', `
      <h6>How funds are used</h6>
      <p>Purchased funds are added to your account as credits for the location selected at the time of purchase, and
      can be used only to play music on that location's jukebox. The number of credits you receive and the number of
      credits each play costs are set by each location, so they can vary between venues. Credits have no cash value,
      cannot be transferred to another account or location, and are non-refundable, except as required by law or where
      a charge was made in error.</p>
      <h6>How to add funds</h6>
      <p>First make sure the location you want to play music at is selected. Tap <b>Add Funds</b> at the bottom of the
      screen. You will see the packages offered at that location; select the one you want, then tap <b>Select Payment
      Method</b>. Choose how you want to pay and complete the payment. Your credits are added as soon as the payment is
      approved, and your new balance appears at the top of the screen.</p>
      <p><i>Note: credits bought at one location cannot be used at any other location.</i></p>
      <h6>Payment methods</h6>
      <p>You can pay with a credit or debit card, PayPal, Venmo, Google Pay or Apple Pay (where your device supports
      them). Payments are processed by PayPal, including Braintree (a PayPal service); we never receive your full card
      number. When paying by card you can choose <b>Save this card for my next purchase</b>; a saved card shows only its
      type, last four digits and expiry date, and you can remove it at any time from the payment method screen.</p>
      <h6>Receipts</h6>
      <p>A receipt is emailed to you after each purchase. Every purchase is also listed in
      <b>My Account &gt; Transaction History</b>.</p>`, 'paid'],

    ['help-playing-music', 'Playing Music', `
      <h6>Play Song</h6>
      <p>Tap any song to open its menu, then tap <b>Play Song</b>. The song is added to the end of the location's song
      queue<span class="help-paid"> and its cost in credits is taken from your balance at that location</span>.</p>
      <h6>Play Priority Song</h6>
      <p>When other people's songs are waiting in the queue, <b>Play Priority Song</b> moves your song ahead of
      them<span class="help-paid"> for a higher number of credits, shown next to the option</span>. It is not offered
      when the queue is empty or holds only your own songs.</p>
      <h6>Playing several songs at once</h6>
      <p>On an album's page or in one of your playlists, tap <b>Select Multiple</b>, choose the songs and tap
      <b>Play</b>.<span class="help-paid"> The total cost is shown before you play them.</span> A note at the top lists the jukebox's rules: how
      long before a song can be played again, and how many songs by the same artist can play in a row. On an album
      with more songs than that, <b>Select all songs</b> is not offered.</p>
      <h6>Why a song cannot be played</h6>
      <p>A song may be unavailable for a while, for example when it is already in the queue or was played recently, or
      the jukebox owner may limit requests. The app tells you why when you tap it.<span class="help-paid"> If you do
      not have enough credits, the cost is marked with &#9888; and you can add funds.</span></p>
      <div class="help-paid">
      <h6>Confirming purchases</h6>
      <p>To be asked before any credits are spent, turn on <b>Confirm Purchase</b> in
      <b>Settings</b> (tap the account icon at the top of the home screen). To see a summary after credits are
      spent, turn on <b>Confirm Results</b>.</p>
      </div>`],

    ['help-song-queue', 'The Song Queue', `
      <p>The bar at the top of the home screen shows the song now playing. Tap <b>View Queue</b> to see the songs waiting
      to play, in order. Your own songs are marked so you can find them.</p>`],

    ['help-search', 'Searching for Music', `
      <p>Type an artist, album or song name in <b>Search for music</b> at the top of the home screen. Tap the microphone
      to search by voice instead; your device's speech recognition turns what you say into search words. Your recent
      searches are listed so you can repeat them with one tap.</p>
      <p>You can also browse the <b>Hot Here</b> lists of the most played artists, albums, songs and genres at the
      selected location.</p>`],

    ['help-playlists', 'Playlists and Favorites', `
      <p>Tap <b>Add to My Favorites</b> in a song's menu to keep it in your <b>My Favorites</b> playlist, or
      <b>Add to a Playlist</b> to add it to a playlist of your own (you can create one there). Your playlists are listed
      on the home screen under <b>My Playlists</b>, where you can rename them, reorder or remove their songs, and play
      several songs at once. Playlists are kept for each location.</p>
      <p>The songs you have played are listed under <b>My Recent Plays</b>.</p>`],

    ['help-transaction-history', 'Transaction History', `
      <p><b>My Account &gt; Transaction History</b> lists, newest first, every purchase of funds (the amount, the
      credits received and the payment method) and every use of credits (the location, the song and the credits used),
      at every location you have used. A song's status shows whether it is still <b>Queued</b>, <b>Now Playing</b> or
      <b>Played</b>. Tap a song at the selected location to open its menu.</p>`, 'paid'],

    ['help-settings', 'Settings', `
      <p>Tap the account icon at the top of the home screen and choose <b>Settings</b>. Settings belong to this app on
      this device, not to your account, so they are available whether or not you are signed in.</p>
      <p class="help-paid"><b>Confirm Purchase</b>: when on, the app shows a confirmation screen before funds are used to play music or
      to change the song queue. It is off unless you turn it on.</p>
      <p class="help-paid"><b>Confirm Results</b>: when on, the app shows a summary after funds are used to play music or to change
      the song queue. It is off unless you turn it on.</p>
      <p><b>Public Server URL</b> or <b>Private Server URL</b>: the JukeANator server this app communicates with. The
      Public Server URL is the default; <b>Reset</b> chooses it again. Choose Private Server URL to control your own
      jukebox, e.g. one with a Professional license: type its address, or tap &#9662; to pick one you saved before
      (tap &times; to remove one from that list); <b>Test</b> checks that address. <b>Save</b> and <b>Cancel</b> are
      available once you have changed something. Accounts belong to each server, so changing servers signs you out.<span class="help-paid"> Add Funds is not available on a
      server that does not use HTTPS.</span></p>
      <p><b>Stream to Device</b>: shown when this app is connected to your own jukebox with a Professional license.
      The jukebox's administrator must first turn it on in the jukebox's settings, and may limit how many devices
      stream at the same time; if too many are streaming, try again later.
      When on (and you are signed in), the song the jukebox is playing also plays on this device, in step with the
      jukebox. It is not offered on the jukebox computer itself. In the JukeANator app the music keeps playing with
      the screen off or while you use other apps, with play and pause on the lock screen; pausing there silences
      only this phone. In a web browser the music may stop when the page is in the background. Another app playing
      sound, or a phone call, pauses it. Some file types, such as WMA, cannot be played by every browser or
      phone.</p>
      <p><b>Restore Defaults</b> turns <span class="help-paid">Confirm Purchase, Confirm Results and </span>Stream to Device off and sets the server
      back to the Public Server URL. Saved private servers stay in the list.</p>`],

    ['help-account', 'Managing Your Account', `
      <p>Under <b>My Account &gt; Manage Account</b> you can change your name in <b>User Profile</b>, change your
      <b>Password</b>, or <b>Delete Account</b>. Deleting your account permanently removes it<span class="help-paid">, along with any credits
      remaining on it and your saved cards</span>.</p>
      <p class="help-paid"><b>My Account</b> also shows your credits at the selected location and at any other location where you have
      credits.</p>`],

    ['help-support', 'Contact Support', `
      <p>For help<span class="help-paid"> with a purchase, a charge you believe was made in error, or anything
      else</span>, email support (at) jukeanator.com.<span class="help-paid"> Please include your Player ID, shown in
      Transaction History.</span></p>
      <p>See also the <a href="#" data-nav="terms">Terms and Conditions</a> and the
      <a href="#" data-nav="privacy">Privacy Policy</a>.</p>`],
  ];

  function renderHelp() {
    const helpSections = HELP_SECTIONS.filter(([, , , paid]) => !(paid && freePlay()));
    const toc = helpSections.map(([id, title]) =>
      `<li><a href="#" data-section="${id}">${title}</a></li>`).join('');
    const sections = helpSections.map(([id, title, body]) => `
      <section class="help-section" id="${id}">
        <h5>${title}</h5>
        ${body}
        <a href="#" class="help-back-to-top" data-help-top>Back to top</a>
      </section>`).join('');

    contentPanel.innerHTML = subScreenShell(`Help`, `
      <div class="legal-content help-content">
        <nav class="help-toc" id="helpToc">
          <h5>Contents</h5>
          <ol>${toc}</ol>
        </nav>
        ${sections}
        <div class="help-version" id="helpVersion">JukeANator${escHtml(versionText(null))}</div>
        <button class="help-top-btn" id="helpTopBtn" aria-label="Back to top" hidden>&#8593;</button>
      </div>`);
    wireBackBtn();

    const scrollToTop = () => document.getElementById('helpToc')?.scrollIntoView({ behavior: 'smooth', block: 'start' });
    contentPanel.querySelectorAll('.help-toc a[data-section]').forEach((link) => {
      link.addEventListener('click', (e) => {
        e.preventDefault();
        document.getElementById(link.dataset.section)?.scrollIntoView({ behavior: 'smooth', block: 'start' });
      });
    });
    contentPanel.querySelectorAll('[data-help-top]').forEach((link) => {
      link.addEventListener('click', (e) => { e.preventDefault(); scrollToTop(); });
    });
    contentPanel.querySelectorAll('.help-content a[data-nav]').forEach((link) => {
      link.addEventListener('click', (e) => { e.preventDefault(); navigateSub(link.dataset.nav); });
    });

    // The floating up-arrow appears once the table of contents has scrolled out of view. It is
    // position: sticky, so .sub-content (overflow-y: auto, but never scrolled itself: #contentPanel
    // is) must not be its scroll container.
    contentPanel.querySelector('.sub-content')?.classList.add('sub-content--no-clip');
    const topBtn = document.getElementById('helpTopBtn');
    topBtn.addEventListener('click', scrollToTop);
    const updateTopBtn = () => {
      const tocEl = document.getElementById('helpToc');
      if (!tocEl || !topBtn.isConnected) return;
      topBtn.hidden = tocEl.getBoundingClientRect().bottom > contentPanel.getBoundingClientRect().top;
    };
    setContentPanelScrollHandler(updateTopBtn);
    contentPanel.querySelector('.sub-content')?.addEventListener('scroll', updateTopBtn);

    nativeAppInfo().then((appInfo) => {
      const el = document.getElementById('helpVersion');
      if (appInfo && el) el.textContent = 'JukeANator' + versionText(appInfo);
    });
  }

  // ── Sub-screen: Transaction History ─────────────────────────────────────
  const TXN_PAGE_SIZE = 50;

  function formatTxnTime(date) {
    let h = date.getHours();
    const ampm = h < 12 ? 'am' : 'pm';
    h = h % 12 || 12;
    return `${String(h).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')} ${ampm}`;
  }

  function formatTxnDate(date) {
    return `${String(date.getMonth() + 1).padStart(2, '0')}/${String(date.getDate()).padStart(2, '0')}/`
      + String(date.getFullYear() % 100).padStart(2, '0');
  }

  function formatUsd(amount) {
    const n = Number(amount);
    return Number.isFinite(n) ? `$${n.toFixed(2)}` : '';
  }

  async function renderTransactionHistory() {
    contentPanel.innerHTML = subScreenShell('Transaction History', `
      <div class="txn-player-id" id="txnPlayerId"></div>
      <div class="txn-list" id="txnList"><div class="stub-placeholder">Loading…</div></div>`);
    wireBackBtn();

    const listEl = document.getElementById('txnList');
    let page = 0;
    let loading = false;
    let done = false;
    let loadedAny = false;
    // Played/Queued/Now Playing status for the selected location's songs (see songStatusFor).
    let queueCounts = new Map(); // "albumId_songId" -> this patron's entries still in the queue
    let nowPlayingKey = null;
    let nowPlayingClaimed = false;
    const seenQueued = new Map(); // "albumId_songId" -> spends already shown as Queued

    const songKey = (albumId, songId) => `${albumId}_${songId}`;

    // Rows arrive newest first, so the N newest spends on a song this patron still has N times in
    // the queue are the ones waiting; the newest remaining spend on the song now playing (if
    // recent) is the one playing; everything else has played. Only the selected location's queue
    // is known here, so songs at other locations always show Played.
    function songStatusFor(entry) {
      if (entry.locationId !== state.locationId || entry.albumId == null) return 'Played';
      const key = songKey(entry.albumId, entry.songId);
      const used = seenQueued.get(key) || 0;
      if (used < (queueCounts.get(key) || 0)) {
        seenQueued.set(key, used + 1);
        return 'Queued';
      }
      if (!nowPlayingClaimed && key === nowPlayingKey
          && Date.now() - new Date(entry.timestamp).getTime() < 3 * 60 * 60 * 1000) {
        nowPlayingClaimed = true;
        return 'Now Playing';
      }
      return 'Played';
    }

    function locationNameFor(entry) {
      if (entry.locationName) return entry.locationName;
      if (entry.locationId != null && entry.locationId === state.locationId && state.currentLocation?.name) {
        return state.currentLocation.name;
      }
      const known = (state.locations || []).find(l => (l.id ?? l.persistentIdentity) === entry.locationId);
      return known?.name || (entry.locationId != null ? `Location ${entry.locationId}` : 'JukeANator');
    }

    function rowHtml(entry, index) {
      const when = new Date(entry.timestamp);
      const timeHtml = `<div class="txn-time">${formatTxnTime(when)}</div><div class="txn-date">${formatTxnDate(when)}</div>`;
      const location = escHtml(locationNameFor(entry));

      if (entry.type === 'FUNDS_ADDED') {
        const bonus = entry.bonusCredits > 0 ? ` (incl. ${entry.bonusCredits} bonus)` : '';
        return `
          <div class="txn-row">
            <div class="txn-left">
              <div class="txn-amount">${escHtml(formatUsd(entry.amountUsd))} added</div>
              ${timeHtml}
            </div>
            <div class="txn-right">
              <div class="txn-head">
                <div class="txn-head-text">
                  <div class="txn-title">Funds Added</div>
                  <div class="txn-status">Status: Completed</div>
                </div>
                <span class="txn-icon">&#128091;</span>
              </div>
              <div class="txn-detail">
                <div class="txn-line">${location}</div>
                <div class="txn-line">${escHtml(formatCredits(entry.credits, 'Credits'))}${escHtml(bonus)}</div>
                ${entry.paymentSource ? `<div class="txn-line txn-muted">${escHtml(entry.paymentSource)}</div>` : ''}
              </div>
            </div>
          </div>`;
      }

      const credits = formatCredits(Math.abs(entry.credits), 'Credits');
      let status;
      let line1;
      let line2;
      if (entry.type === 'SONG_PLAY') {
        status = songStatusFor(entry);
        line1 = entry.songName || 'Song no longer available';
        line2 = entry.artistName || '';
      } else if (entry.type === 'QUEUE_CHANGE') {
        status = 'Completed';
        line1 = 'Queue Change';
        line2 = '';
      } else {
        status = 'Completed';
        line1 = 'Credit Adjustment';
        line2 = '';
      }
      const tappable = entry.type === 'SONG_PLAY' && entry.songName
        && entry.locationId === state.locationId && entry.albumId != null;
      return `
        <div class="txn-row${tappable ? ' txn-row--tappable' : ''}" data-index="${index}">
          <div class="txn-left">
            <div class="txn-amount">${escHtml(credits)}</div>
            ${timeHtml}
          </div>
          <div class="txn-right">
            <div class="txn-head">
              <div class="txn-head-text">
                <div class="txn-title">${location}</div>
                <div class="txn-status">Status: ${escHtml(status)}</div>
              </div>
              <span class="txn-icon">${entry.type === 'SONG_PLAY' ? '&#9835;' : '&#8645;'}</span>
            </div>
            <div class="txn-detail">
              <div class="txn-line">${escHtml(line1)}</div>
              ${line2 ? `<div class="txn-line">${escHtml(line2)}</div>` : ''}
            </div>
            ${tappable ? '<span class="txn-more" aria-hidden="true">&#8943;</span>' : ''}
          </div>
        </div>`;
    }

    const entries = [];

    async function loadPage() {
      if (loading || done) return;
      loading = true;
      let rows;
      try {
        rows = await api(`/api/users/transaction-history?page=${page}&size=${TXN_PAGE_SIZE}`) || [];
      } catch {
        loading = false;
        if (!listEl.isConnected) return;
        if (!loadedAny) listEl.innerHTML = '<div class="stub-placeholder">Could not load your transaction history.</div>';
        return;
      }
      if (!listEl.isConnected) return;
      if (!loadedAny) listEl.innerHTML = '';
      loadedAny = true;
      page++;
      if (rows.length < TXN_PAGE_SIZE) done = true;

      const html = rows.map((entry) => {
        entries.push(entry);
        return rowHtml(entry, entries.length - 1);
      }).join('');
      listEl.insertAdjacentHTML('beforeend', html);
      if (!entries.length) {
        listEl.innerHTML = '<div class="stub-placeholder">No transactions yet</div>';
      }
      loading = false;
      // A short first page may not fill the screen, leaving nothing to scroll.
      maybeLoadMore();
    }

    function maybeLoadMore() {
      if (done || loading || !listEl.isConnected) return;
      if (contentPanel.scrollTop + contentPanel.clientHeight >= contentPanel.scrollHeight - 300) loadPage();
    }

    listEl.addEventListener('click', (e) => {
      const row = e.target.closest('.txn-row--tappable');
      if (!row) return;
      const entry = entries[Number(row.dataset.index)];
      if (!entry) return;
      showSongPopup({
        albumId: entry.albumId, songId: entry.songId, songName: entry.songName,
        artistName: entry.artistName, albumName: entry.albumName, artistId: entry.artistId,
      });
    });
    setContentPanelScrollHandler(maybeLoadMore);

    // Player ID and the selected location's queue, then the first page.
    const [profile, queuedSongs, nowPlaying] = await Promise.all([
      api('/api/users/me').catch(() => null),
      state.locationId != null ? api('/api/song-queue/queuedSongs').catch(() => []) : Promise.resolve([]),
      state.locationId != null ? api('/api/song-player/nowPlayingSong').catch(() => null) : Promise.resolve(null),
    ]);
    if (!listEl.isConnected) return;
    const idEl = document.getElementById('txnPlayerId');
    if (idEl && profile?.id != null) idEl.textContent = `Player ID: ${profile.id}`;
    else idEl?.remove();

    const myEmail = (state.emailAddress || '').toLowerCase();
    queueCounts = new Map();
    (Array.isArray(queuedSongs) ? queuedSongs : []).forEach((q) => {
      if ((q.username || '').toLowerCase() !== myEmail || !q.song) return;
      const key = songKey(q.song.albumId, q.song.songId);
      queueCounts.set(key, (queueCounts.get(key) || 0) + 1);
    });
    nowPlayingKey = nowPlaying && nowPlaying.albumId != null ? songKey(nowPlaying.albumId, nowPlaying.songId) : null;

    await loadPage();
  }

  // ── Auth screens ────────────────────────────────────────────────────────
  /**
   * @param errorMessage shown in red above the form
   * @param options.notice shown in green above the form (e.g. "Your email is verified")
   * @param options.resendEmail an unverified account's address: adds a "Resend verification
   *        email" button and pre-fills the email field
   */
  function renderLogin(errorMessage, options = {}) {
    const { notice, resendEmail } = options;
    currentAuthView = { kind: 'login' };
    recordHistory();
    contentPanel.innerHTML = `
      <div class="centered-view">
        <div class="auth-box">
          <div class="auth-logo"><img src="${API_BASE}/images/JukeANatorLogoOutlined.png" alt="JukeANator"></div>
          ${privateServerNoteHtml()}
          <h1>Login</h1>
          <form id="loginForm">
            ${notice ? `<div class="notice-msg" id="loginNotice">${escHtml(notice)}</div>` : ''}
            ${errorMessage ? `<div class="error-msg">${escHtml(errorMessage)}</div>` : ''}
            ${resendEmail ? '<button type="button" id="loginResendBtn" class="auth-btn">Resend Verification Email</button>' : ''}
            <label>Email <input type="email" id="loginEmail" autocomplete="username" required></label>
            <label>Password ${peekablePassword('loginPassword', { autocomplete: 'current-password' })}</label>
            ${IN_NATIVE_APP
              // The app always stays signed in; in its place it offers Biometric Login, once
              // wireBiometricLogin() knows the device supports it.
              ? '<div id="biometricToggleSlot" hidden></div>'
              : authToggleHtml('loginRememberMe', 'Keep me signed in')}
            <button type="submit" class="auth-btn">Login</button>
            <div id="biometricSignInSlot" hidden></div>
            <button type="button" id="recoverPasswordBtn" class="auth-btn">Recover Password</button>
            <button type="button" id="showRegisterBtn" class="auth-btn">Create Account</button>
            <button type="button" id="loginCancelBtn" class="auth-btn">Cancel</button>
          </form>
        </div>
      </div>`;

    document.getElementById('recoverPasswordBtn').addEventListener('click', () => {
      renderRecoverPassword(document.getElementById('loginEmail').value.trim());
    });
    wireBiometricLogin();
    document.getElementById('loginCancelBtn').addEventListener('click', () => {
      state.pendingScreen = null;
      renderMain(state.currentMainTab);
    });
    wirePasswordPeeks(contentPanel);
    const lastLoginEmail = localStorage.getItem(LAST_LOGIN_EMAIL_KEY);
    if (!resendEmail && lastLoginEmail) {
      document.getElementById('loginEmail').value = lastLoginEmail;
    }
    if (resendEmail) {
      document.getElementById('loginEmail').value = resendEmail;
      document.getElementById('loginResendBtn').addEventListener('click', async () => {
        const sent = await resendVerificationEmail(resendEmail);
        renderLogin(sent ? null : 'Could not send the email. Please try again.', sent
          ? { notice: `We sent a new verification link to ${resendEmail}.` }
          : { resendEmail });
      });
    }
    document.getElementById('showRegisterBtn').addEventListener('click', () => renderRegister());
    document.getElementById('loginForm').addEventListener('submit', async (e) => {
      e.preventDefault();
      const emailAddress = document.getElementById('loginEmail').value;
      const password = document.getElementById('loginPassword').value;
      // Read now: the form is gone once the next screen renders.
      const biometricToggle = document.getElementById('biometricLoginToggle');
      const biometricWanted = biometricToggle ? biometricToggle.checked : null;
      try {
        const auth = await api('/api/users/login', {
          method: 'POST',
          body: JSON.stringify({
            emailAddress,
            password,
            // The app always stays signed in; the website only when the patron asks.
            rememberMe: IN_NATIVE_APP || !!document.getElementById('loginRememberMe')?.checked,
            clientType: CLIENT_TYPE,
          }),
        });
        if (biometricWanted === true) await enableBiometricLogin(auth.emailAddress, password);
        else if (biometricWanted === false) await disableBiometricLogin();
        await completeLogin(auth);
      } catch (err) {
        if (err.status === 403) {
          // Right password, but the account has not been verified yet.
          renderLogin(err.serverMessage || 'Please verify your email address before signing in.',
            { resendEmail: emailAddress });
          return;
        }
        // 429: too many failed sign-ins; the server's message says how long to wait.
        renderLogin((err.status === 429 && err.serverMessage)
          || 'Login failed. Check your email and password.');
      }
    });
  }

  /**
   * An on/off switch row on the sign-in forms: "Keep me signed in" on the website, "Enable
   * Biometric Login" in the app -- the same switch in the same place, only the label differs.
   */
  function authToggleHtml(id, label, checked = false) {
    return `
      <label class="auth-toggle-row" for="${id}">
        <span>${escHtml(label)}</span>
        <span class="toggle-switch">
          <input type="checkbox" role="switch" id="${id}" ${checked ? 'checked' : ''}>
          <span class="toggle-track"><span class="toggle-thumb"></span></span>
        </span>
      </label>`;
  }

  /** A successful sign-in from any screen (password, biometrics or a password reset). */
  async function completeLogin(auth) {
    setAuth(auth);
    await refreshLocations();
    afterLogin();
  }

  /**
   * The login screen's Biometric Login parts (native app with the plugin only): the "Enable
   * Biometric Login" switch, and "Sign in with Face ID / Fingerprint" once it has been set up.
   */
  async function wireBiometricLogin() {
    const info = await biometricInfo();
    const toggleSlot = document.getElementById('biometricToggleSlot');
    const signInSlot = document.getElementById('biometricSignInSlot');
    if (!info.available || !toggleSlot || !signInSlot) return; // or the login screen is gone
    const label = info.label;
    toggleSlot.outerHTML = authToggleHtml('biometricLoginToggle', 'Enable Biometric Login',
      biometricLoginEmail() != null);
    const storedEmail = biometricLoginEmail();
    if (storedEmail) {
      signInSlot.innerHTML = `<button type="button" id="biometricSignInBtn" class="auth-btn">
        Sign in with ${escHtml(label)}</button>`;
      signInSlot.hidden = false;
      document.getElementById('biometricSignInBtn').addEventListener('click', () => biometricSignIn(label));
    }
  }

  /** Login > Recover Password: emails a link that opens the Change Password screen. */
  function renderRecoverPassword(prefillEmail, notice) {
    currentAuthView = { kind: 'recover' };
    recordHistory();
    contentPanel.innerHTML = `
      <div class="centered-view">
        <div class="auth-box">
          <div class="auth-logo"><img src="${API_BASE}/images/JukeANatorLogoOutlined.png" alt="JukeANator"></div>
          ${privateServerNoteHtml()}
          <h1>Recover Password</h1>
          <form id="recoverForm">
            ${notice ? `<div class="notice-msg">${escHtml(notice)}</div>` : ''}
            <div class="error-msg" id="recoverError" hidden></div>
            <p class="verify-email-text">Enter your account's email address. We will email you a link
              to choose a new password.</p>
            <label>Email <input type="email" id="recoverEmail" autocomplete="username" required></label>
            <button type="submit" class="auth-btn" id="recoverSendBtn">Send Email</button>
            <button type="button" id="recoverCancelBtn" class="auth-btn">Back to Sign In</button>
          </form>
        </div>
      </div>`;

    const emailInput = document.getElementById('recoverEmail');
    emailInput.value = prefillEmail || localStorage.getItem(LAST_LOGIN_EMAIL_KEY) || '';
    document.getElementById('recoverCancelBtn').addEventListener('click', () => backToSignIn('recover'));
    document.getElementById('recoverForm').addEventListener('submit', async (e) => {
      e.preventDefault();
      const emailAddress = emailInput.value.trim();
      const errEl = document.getElementById('recoverError');
      const btn = document.getElementById('recoverSendBtn');
      errEl.hidden = true;
      btn.disabled = true; btn.textContent = 'Sending…';
      try {
        await api('/api/users/recover-password', {
          method: 'POST',
          body: JSON.stringify({ emailAddress }),
        });
        withHistory('replace', () => renderRecoverPassword(emailAddress,
          `If an account exists for ${emailAddress}, we sent it a link to choose a new password. `
          + 'The link expires in 1 hour.'));
      } catch {
        errEl.textContent = 'Could not send the email. Please try again.';
        errEl.hidden = false;
        btn.disabled = false; btn.textContent = 'Send Email';
      }
    });
  }

  /**
   * The Recover Password email's link lands on "/app/?reset=<token>": strip the token from the
   * address bar, then show only the Change Password screen (or why the link no longer works).
   * Returns true when the address carried a token.
   */
  function handlePasswordResetRedirect() {
    const params = new URLSearchParams(window.location.search);
    const token = params.get('reset');
    if (token == null) return false;
    params.delete('reset');
    const query = params.toString();
    history.replaceState(history.state, '', window.location.pathname + (query ? `?${query}` : '')
      + window.location.hash);
    if (!token) {
      renderLogin('That password reset link is not valid. Use Recover Password to get a new one.');
      return true;
    }
    contentPanel.innerHTML = '<div class="centered-view"><div class="auth-box"><h1>Change Password</h1>'
      + '<p class="verify-email-text">Checking your link…</p></div></div>';
    (async () => {
      let check = null;
      try {
        check = await api('/api/users/password-reset/check', {
          method: 'POST',
          body: JSON.stringify({ token }),
        });
      } catch {
        renderLogin('Could not check your password reset link. Please open it again.');
        return;
      }
      if (check && check.status === 'VALID') {
        renderResetPassword(token, check.emailAddress);
      } else if (check && check.status === 'EXPIRED') {
        renderLogin('That password reset link has expired. Use Recover Password to get a new one.');
      } else {
        renderLogin('That password reset link is not valid. It may have already been used. '
          + 'Use Recover Password to get a new one.');
      }
    })();
    return true;
  }

  /**
   * The only screen a Recover Password link shows: a new password for `emailAddress`. Saving uses
   * the link up, signs every other device out, and signs this one in.
   */
  function renderResetPassword(token, emailAddress) {
    currentAuthView = { kind: 'reset' };
    withHistory('replace', recordHistory);
    contentPanel.innerHTML = `
      <div class="centered-view">
        <div class="auth-box">
          <div class="auth-logo"><img src="${API_BASE}/images/JukeANatorLogoOutlined.png" alt="JukeANator"></div>
          <h1>Change Password</h1>
          <form id="resetForm" autocomplete="off">
            <p class="verify-email-text">Choose a new password for <strong>${escHtml(emailAddress)}</strong>.</p>
            <input type="email" autocomplete="username" value="${escHtml(emailAddress)}" hidden>
            <div class="error-msg" id="resetError" hidden></div>
            <label>Password ${peekablePassword('resetPassword')}</label>
            <label>Confirm ${peekablePassword('resetConfirmPassword')}</label>
            <div class="password-hint">${PASSWORD_POLICY_TEXT}</div>
            ${IN_NATIVE_APP ? '' : authToggleHtml('resetRememberMe', 'Keep me signed in')}
            <button type="submit" class="auth-btn" id="resetSaveBtn">Save</button>
          </form>
        </div>
      </div>`;

    wirePasswordPeeks(contentPanel);
    wirePasswordValidity(document.getElementById('resetPassword'),
      document.getElementById('resetConfirmPassword'));
    document.getElementById('resetForm').addEventListener('submit', async (e) => {
      e.preventDefault();
      const errEl = document.getElementById('resetError');
      const showError = (message) => { errEl.textContent = message; errEl.hidden = false; };
      errEl.hidden = true;
      const password = document.getElementById('resetPassword').value;
      const problem = passwordProblem(password);
      if (problem) { showError(problem); return; }
      if (password !== document.getElementById('resetConfirmPassword').value) {
        showError('Passwords do not match.');
        return;
      }
      const btn = document.getElementById('resetSaveBtn');
      btn.disabled = true; btn.textContent = 'Saving…';
      try {
        const auth = await api('/api/users/password-reset', {
          method: 'POST',
          body: JSON.stringify({
            token,
            newPassword: password,
            rememberMe: IN_NATIVE_APP || !!document.getElementById('resetRememberMe')?.checked,
            clientType: CLIENT_TYPE,
          }),
        });
        updateBiometricPassword(auth.emailAddress, password);
        setAuth(auth);
        await refreshLocations();
        renderPasswordChanged();
      } catch (err) {
        showError(err.status === 400 && err.serverMessage ? err.serverMessage
          : 'Could not change your password. Please try again.');
        btn.disabled = false; btn.textContent = 'Save';
      }
    });
  }

  /** After a Recover Password reset: this tab is signed in; the app needs the new password. */
  function renderPasswordChanged() {
    currentAuthView = { kind: 'reset' };
    withHistory('replace', recordHistory);
    contentPanel.innerHTML = `
      <div class="centered-view">
        <div class="auth-box">
          <div class="auth-logo"><img src="${API_BASE}/images/JukeANatorLogoOutlined.png" alt="JukeANator"></div>
          <h1>Password Changed</h1>
          <p class="verify-email-text">Your password has been changed and you are signed in. You can
            keep using this page, or sign in to the JukeANator app with your new password.</p>
          <div class="verify-email-actions">
            <button type="button" id="passwordChangedContinueBtn" class="auth-btn">Continue</button>
          </div>
        </div>
      </div>`;
    document.getElementById('passwordChangedContinueBtn').addEventListener('click', () => {
      currentAuthView = null;
      withHistory('replace', afterLogin);
    });
  }

  /** Asks the server to email a fresh verification link; true unless the request failed. */
  async function resendVerificationEmail(emailAddress) {
    try {
      await api('/api/users/resend-verification', {
        method: 'POST',
        body: JSON.stringify({ emailAddress }),
      });
      return true;
    } catch {
      return false;
    }
  }

  /** Shown after Create Account when the new account must verify its email before signing in. */
  function renderCheckYourEmail(emailAddress, notice) {
    currentAuthView = { kind: 'check-email', email: emailAddress };
    recordHistory();
    contentPanel.innerHTML = `
      <div class="centered-view">
        <div class="auth-box">
          <div class="auth-logo"><img src="${API_BASE}/images/JukeANatorLogoOutlined.png" alt="JukeANator"></div>
          <h1>Check Your Email</h1>
          ${notice ? `<div class="notice-msg">${escHtml(notice)}</div>` : ''}
          <p class="verify-email-text">We sent a verification link to
            <strong>${escHtml(emailAddress)}</strong>. Open it to activate your account, then sign in.</p>
          <div class="verify-email-actions">
            <button type="button" id="verifyResendBtn" class="auth-btn">Resend Email</button>
            <button type="button" id="verifySignInBtn" class="auth-btn">Back to Sign In</button>
          </div>
        </div>
      </div>`;

    document.getElementById('verifyResendBtn').addEventListener('click', async () => {
      const sent = await resendVerificationEmail(emailAddress);
      renderCheckYourEmail(emailAddress, sent ? 'A new link is on its way.'
        : 'Could not send the email. Please try again.');
    });
    document.getElementById('verifySignInBtn').addEventListener('click', () => backToSignIn('check-email'));
  }

  /**
   * The verification email's link lands on "/app/?verify=success|expired|invalid" (see
   * UserController.verify): strip it from the address bar and show the outcome on the login screen.
   * Returns true when it rendered that screen.
   */
  function handleVerificationRedirect() {
    const params = new URLSearchParams(window.location.search);
    const outcome = params.get('verify');
    if (!outcome) return false;
    params.delete('verify');
    const query = params.toString();
    // Keep this entry's screen snapshot (see recordHistory); only the address changes.
    history.replaceState(history.state, '', window.location.pathname + (query ? `?${query}` : '')
      + window.location.hash);

    if (outcome === 'success') {
      renderLogin(null, { notice: 'Your email address is verified. Please sign in.' });
    } else if (outcome === 'expired') {
      renderLogin('That verification link has expired. Sign in to have a new one sent.');
    } else {
      renderLogin('That verification link is not valid. It may have already been used.');
    }
    return true;
  }

  /**
   * "Cancel" on Create Account and "Back to Sign In" on Check Your Email: steps the browser back
   * to the sign-in screen they came from (so its history entry is reused, not duplicated), or
   * shows the sign-in screen directly when there is no such entry.
   */
  function backToSignIn(fromKind) {
    const entry = history.state;
    if (entry && entry.jk && entry.idx > 0 && entry.auth && entry.auth.kind === fromKind) {
      history.back();
    } else {
      renderLogin();
    }
  }

  function renderRegister(errorMessage) {
    currentAuthView = { kind: 'register' };
    recordHistory();
    contentPanel.innerHTML = `
      <div class="centered-view">
        <div class="auth-box">
          <div class="auth-logo"><img src="${API_BASE}/images/JukeANatorLogoOutlined.png" alt="JukeANator"></div>
          ${privateServerNoteHtml()}
          <h1>Create Account</h1>
          <form id="registerForm" autocomplete="off">
            <div class="error-msg" id="registerError" ${errorMessage ? '' : 'hidden'}>${escHtml(errorMessage || '')}</div>
            <label>First name <input type="text" id="registerFirstName" autocomplete="off" required></label>
            <label>Last name <input type="text" id="registerLastName" autocomplete="off" required></label>
            <label>Email <input type="email" id="registerEmail" autocomplete="off" required></label>
            <label>Password ${peekablePassword('registerPassword')}</label>
            <label>Confirm ${peekablePassword('registerConfirmPassword')}</label>
            <div class="password-hint">${PASSWORD_POLICY_TEXT}</div>
            <button type="submit" class="auth-btn">Submit</button>
            <button type="button" id="registerCancelBtn" class="auth-btn">Cancel</button>
          </form>
        </div>
      </div>`;

    wirePasswordPeeks(contentPanel);
    wirePasswordValidity(document.getElementById('registerPassword'),
      document.getElementById('registerConfirmPassword'));
    document.getElementById('registerCancelBtn').addEventListener('click', () => backToSignIn('register'));
    document.getElementById('registerForm').addEventListener('submit', async (e) => {
      e.preventDefault();
      const errEl = document.getElementById('registerError');
      const showError = (message) => { errEl.textContent = message; errEl.hidden = false; };
      errEl.hidden = true;
      const password = document.getElementById('registerPassword').value;
      const problem = passwordProblem(password);
      if (problem) { showError(problem); return; }
      if (password !== document.getElementById('registerConfirmPassword').value) {
        showError('Passwords do not match.');
        return;
      }
      try {
        const auth = await api('/api/users/register', {
          method: 'POST',
          body: JSON.stringify({
            firstName: document.getElementById('registerFirstName').value,
            lastName: document.getElementById('registerLastName').value,
            emailAddress: document.getElementById('registerEmail').value,
            password,
            // Only matters when registration signs straight in (email verification off).
            rememberMe: IN_NATIVE_APP,
            clientType: CLIENT_TYPE,
          }),
        });
        if (!auth.token) {
          // The account is PENDING until the emailed verification link is opened.
          renderCheckYourEmail(auth.emailAddress);
          return;
        }
        setAuth(auth);
        await refreshLocations();
        afterLogin();
      } catch (err) {
        // The server's own validation and duplicate-email messages are written for the patron.
        showError(err.geoFence || err.status === 400 ? (err.serverMessage || err.message)
          : 'Could not create your account. Please try again.');
      }
    });
  }

  /** A new-password input with a "peek" toggle; call wirePasswordPeeks once it is in the DOM. */
  function peekablePassword(id, { className = '', placeholder = '', autocomplete = 'new-password' } = {}) {
    return `
      <span class="password-peek-wrap">
        <input type="password" id="${id}" class="${className}" placeholder="${placeholder}"
               autocomplete="${autocomplete}" required>
        <button type="button" class="password-peek-btn" data-peek-for="${id}"
                aria-label="Show password" aria-pressed="false" title="Show password">${EYE_ICON}</button>
      </span>`;
  }

  /** Toggles each peek button's input between masked and plain text. */
  function wirePasswordPeeks(root) {
    root.querySelectorAll('.password-peek-btn').forEach((btn) => {
      btn.addEventListener('click', () => {
        const input = document.getElementById(btn.dataset.peekFor);
        const reveal = input.type === 'password';
        input.type = reveal ? 'text' : 'password';
        btn.innerHTML = reveal ? EYE_OFF_ICON : EYE_ICON;
        btn.setAttribute('aria-pressed', String(reveal));
        btn.setAttribute('aria-label', reveal ? 'Hide password' : 'Show password');
        btn.title = btn.getAttribute('aria-label');
        input.focus();
      });
    });
  }

  /**
   * Live red/green borders: the new password turns green once it meets passwordProblem's rules, and
   * the confirmation once it is non-empty and matches the new password.
   */
  function wirePasswordValidity(passwordInput, confirmInput) {
    const mark = (input, ok) => {
      input.classList.toggle('pw-valid', ok);
      input.classList.toggle('pw-invalid', !ok);
    };
    const update = () => {
      mark(passwordInput, !passwordProblem(passwordInput.value));
      mark(confirmInput, confirmInput.value !== '' && confirmInput.value === passwordInput.value);
    };
    passwordInput.addEventListener('input', update);
    confirmInput.addEventListener('input', update);
    update();
  }

  const EYE_ICON =`<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor"
      stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
      <path d="M1 12s4-7 11-7 11 7 11 7-4 7-11 7S1 12 1 12z"/><circle cx="12" cy="12" r="3"/></svg>`;
  const EYE_OFF_ICON = `<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor"
      stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
      <path d="M17.94 17.94A10.07 10.07 0 0 1 12 19c-7 0-11-7-11-7a18.45 18.45 0 0 1 5.06-5.94"/>
      <path d="M9.9 4.24A9.12 9.12 0 0 1 12 4c7 0 11 7 11 7a18.5 18.5 0 0 1-2.16 3.19"/>
      <path d="M14.12 14.12a3 3 0 1 1-4.24-4.24"/><line x1="1" y1="1" x2="23" y2="23"/></svg>`;

  const PASSWORD_POLICY_TEXT =
    'Your password must be at least 8 characters long and include at least one letter and one number.';

  /**
   * Why a new password is not allowed, or null -- mirrors the server's AccountValidator: at least
   * 8 characters, with at least one letter and one number. Keep both sides in sync.
   */
  function passwordProblem(password) {
    if (!password || password.length < 8 || !/\p{L}/u.test(password) || !/\d/.test(password)) {
      return PASSWORD_POLICY_TEXT;
    }
    if (new TextEncoder().encode(password).length > 72) {
      return 'Your password must be at most 72 characters long.';
    }
    return null;
  }

  function afterLogin() {
    state.pendingScreen = null;
    // Signing in from a credits-shortfall warning returns the patron to where they tapped it.
    // Captured before renderMain, which clears the module-level slot for the music tab.
    const returnTo = pendingCreditsReturn;
    pendingCreditsReturn = null;
    const mainRender = renderMain('music');
    if (!returnTo) return;
    // renderMain awaits a fresh credits fetch before resolving, so the reopened popup or queue
    // buttons reflect the patron's real balance.
    Promise.resolve(mainRender).then(() => {
      if (returnTo.kind === 'popup') showSongPopup(returnTo.song, returnTo.opts);
      else if (returnTo.kind === 'queue') navigateSub('song-queue', { selectedKey: returnTo.selectedKey });
    });
  }

  // ── Search ──────────────────────────────────────────────────────────────

  async function loadSearchHistory() {
    // Prefer the copy already fetched by loadHomePage to avoid a second round-trip.
    if (state.searchHistory) return state.searchHistory;
    if (state.token) {
      try { return await api('/api/users/search-history'); } catch { /* fall through */ }
    }
    try { return JSON.parse(localStorage.getItem('searchHistory') || '[]'); } catch { return []; }
  }

  async function saveSearchQuery(query) {
    state.searchHistory = null; // invalidate cache so next loadSearchHistory re-fetches
    if (state.token) {
      try { await api('/api/users/search-history', { method: 'POST', body: JSON.stringify({ query }) }); } catch { /* ignore */ }
    } else {
      try {
        let h = JSON.parse(localStorage.getItem('searchHistory') || '[]');
        h = h.filter(q => q !== query);
        h.unshift(query);
        if (h.length > 10) h = h.slice(0, 10);
        localStorage.setItem('searchHistory', JSON.stringify(h));
      } catch { /* ignore */ }
    }
  }

  async function deleteSearchHistoryItem(index) {
    state.searchHistory = null; // invalidate cache
    if (state.token) {
      try { await api(`/api/users/search-history/${index}`, { method: 'DELETE' }); } catch { /* ignore */ }
    } else {
      try {
        let h = JSON.parse(localStorage.getItem('searchHistory') || '[]');
        h.splice(index, 1);
        localStorage.setItem('searchHistory', JSON.stringify(h));
      } catch { /* ignore */ }
    }
  }

  // ── Voice search ────────────────────────────────────────────────────────
  // A microphone button inside the search bars. In the native app it uses the phone's own speech
  // recognizer (Apple's on iOS, Google's on Android) through the
  // @capacitor-community/speech-recognition plugin, called through Capacitor's native bridge
  // because this UI is plain script (no bundler, no @capacitor/core). In a browser it uses the Web
  // Speech API where the browser has one (Chrome, Edge, Safari). Anywhere else the button is not
  // shown. The phone keyboard's own dictation key works in the search field either way.
  const SPEECH_PLUGIN = 'SpeechRecognition';
  const VOICE_SILENCE_MS = 1500;   // stop this long after the last recognized word (iOS never stops on its own)
  const VOICE_NO_SPEECH_MS = 7000; // give up when nothing is said at all
  const VOICE_MAX_MS = 15000;      // a search is a few words; never listen longer than this
  const BrowserSpeechRecognition = window.SpeechRecognition || window.webkitSpeechRecognition;

  const MIC_ICON_SVG = '<svg viewBox="0 0 24 24" aria-hidden="true" focusable="false" fill="none" '
    + 'stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">'
    + '<rect x="9" y="3" width="6" height="11.5" rx="3"/>'
    + '<path d="M5.5 11.5a6.5 6.5 0 0 0 13 0"/><path d="M12 18v3"/></svg>';

  let activeVoiceSession = null;

  function nativeSpeechAvailable() {
    const cap = window.Capacitor;
    return IN_NATIVE_APP && typeof cap.nativePromise === 'function'
      && typeof cap.addListener === 'function' && Array.isArray(cap.PluginHeaders)
      && cap.PluginHeaders.some((h) => h.name === SPEECH_PLUGIN);
  }

  function voiceSearchSupported() {
    if (IN_NATIVE_APP) return nativeSpeechAvailable();
    return !!BrowserSpeechRecognition && window.isSecureContext;
  }

  function voiceButtonHtml(id) {
    if (!voiceSearchSupported()) return '';
    return `<button type="button" class="voice-search-btn" id="${id}" aria-label="Search by voice"
                     aria-pressed="false" title="Search by voice">${MIC_ICON_SVG}</button>`;
  }

  function voiceError(code) {
    const err = new Error(code);
    err.voiceCode = code;
    return err;
  }

  /** Stops any voice search still listening, e.g. when the patron leaves the search screen. */
  function cancelActiveVoiceSearch() {
    if (activeVoiceSession) activeVoiceSession.cancel();
  }

  /**
   * Starts listening. handlers.onText(text) gets the words recognized so far; handlers.onEnd({ text,
   * error, cancelled }) is called once, when listening ends. Resolves to { cancel() }, or rejects
   * with an error carrying voiceCode when listening cannot start.
   */
  function startVoiceCapture(handlers) {
    return nativeSpeechAvailable() ? startNativeVoiceCapture(handlers)
      : startBrowserVoiceCapture(handlers);
  }

  async function startNativeVoiceCapture(handlers) {
    const cap = window.Capacitor;
    const call = (method, options = {}) => cap.nativePromise(SPEECH_PLUGIN, method, options);

    const { available } = await call('available');
    if (!available) throw voiceError('unavailable');
    let { speechRecognition: permission } = await call('checkPermissions');
    if (permission !== 'granted') ({ speechRecognition: permission } = await call('requestPermissions'));
    if (permission !== 'granted') throw voiceError('not-allowed');

    let text = '';
    let ended = false;
    let cancelled = false;
    const timers = {};
    const listeners = [];
    const schedule = (name, ms, fn) => { clearTimeout(timers[name]); timers[name] = setTimeout(fn, ms); };
    const finish = (error) => {
      if (ended) return;
      ended = true;
      Object.values(timers).forEach(clearTimeout);
      listeners.forEach((listener) => listener.remove());
      call('stop').catch(() => {});
      handlers.onEnd({ text: text.trim(), error, cancelled });
    };

    listeners.push(cap.addListener(SPEECH_PLUGIN, 'partialResults', (data) => {
      const match = data && Array.isArray(data.matches) ? data.matches[0] : null;
      if (ended || !match) return;
      text = match;
      handlers.onText(text);
      clearTimeout(timers.noSpeech);
      schedule('silence', VOICE_SILENCE_MS, () => finish(null));
    }));
    // Android stops by itself at the end of speech; its final words can follow the 'stopped' state.
    listeners.push(cap.addListener(SPEECH_PLUGIN, 'listeningState', (data) => {
      if (data && data.status === 'stopped') schedule('settle', 600, () => finish(null));
    }));
    schedule('noSpeech', VOICE_NO_SPEECH_MS, () => finish(text ? null : 'no-speech'));
    schedule('max', VOICE_MAX_MS, () => finish(null));

    try {
      await call('start', {
        language: navigator.language || 'en-US', maxResults: 1, partialResults: true, popup: false,
      });
    } catch (err) {
      finish('failed');
      throw voiceError(/permission/i.test(String(err && err.message)) ? 'not-allowed' : 'failed');
    }
    return { cancel() { cancelled = true; finish(null); } };
  }

  async function startBrowserVoiceCapture(handlers) {
    const recognition = new BrowserSpeechRecognition();
    recognition.lang = navigator.language || 'en-US';
    recognition.interimResults = true;
    recognition.continuous = false; // the browser ends the session when the patron stops talking
    recognition.maxAlternatives = 1;

    let text = '';
    let error = null;
    let cancelled = false;
    const maxTimer = setTimeout(() => recognition.stop(), VOICE_MAX_MS);
    recognition.onresult = (event) => {
      if (cancelled) return; // a late result after the patron stopped listening
      text = Array.from(event.results).map((result) => result[0].transcript).join('');
      handlers.onText(text);
    };
    recognition.onerror = (event) => { error = event.error; };
    recognition.onend = () => {
      clearTimeout(maxTimer);
      handlers.onEnd({ text: text.trim(), error, cancelled });
    };
    try {
      recognition.start();
    } catch {
      clearTimeout(maxTimer);
      throw voiceError('failed');
    }
    return { cancel() { cancelled = true; recognition.abort(); } };
  }

  async function reportVoiceError(code, input, { quiet = false } = {}) {
    if (!code || code === 'no-speech' || code === 'aborted') return;
    const permission = code === 'not-allowed' || code === 'service-not-allowed';
    // A voice search started automatically in a browser may be refused only because the tap that
    // asked for it was a screen ago; there, quietly fall back to typing.
    if (quiet && !(permission && IN_NATIVE_APP)) {
      if (input.isConnected) input.focus();
      return;
    }
    let message = 'Voice search did not work. Please try again, or type your search.';
    if (permission) {
      message = IN_NATIVE_APP
        ? 'To search by voice, allow the microphone and speech recognition for JukeANator in your phone\'s Settings app.'
        : 'To search by voice, allow microphone access for this site in your browser settings.';
    } else if (code === 'unavailable' || code === 'audio-capture') {
      message = 'Voice search is not available on this device. Please type your search.';
    } else if (code === 'network') {
      message = 'Voice search needs an internet connection. Please type your search.';
    }
    await showAppAlert({ title: 'Voice Search', message });
  }

  /**
   * Wires a microphone button to a search field. While listening the button glows, the field reads
   * "Listening…", and recognized words fill in as they are heard; when the patron stops talking,
   * onSearch(text) runs. Tapping the button while listening stops without searching, keeping the
   * words heard so far. Returns { start(options) }.
   */
  function wireVoiceSearch(button, input, { onSearch, onInputChanged = () => {} }) {
    const placeholder = input.placeholder;
    let session = null;
    let busy = false;

    const setListening = (on) => {
      button.classList.toggle('listening', on);
      button.setAttribute('aria-pressed', on ? 'true' : 'false');
      button.setAttribute('aria-label', on ? 'Stop listening' : 'Search by voice');
      button.title = on ? 'Stop listening' : 'Search by voice';
      input.placeholder = on ? 'Listening…' : placeholder;
    };

    async function start({ quiet = false } = {}) {
      if (busy) return;
      busy = true;
      cancelActiveVoiceSearch();
      setListening(true);
      input.blur(); // put the keyboard away while listening
      let done = false;
      try {
        const started = await startVoiceCapture({
          onText: (text) => {
            if (!input.isConnected) { cancelActiveVoiceSearch(); return; }
            input.value = text;
            onInputChanged();
          },
          onEnd: ({ text, error, cancelled }) => {
            done = true;
            busy = false;
            if (activeVoiceSession === session) activeVoiceSession = null;
            session = null;
            if (!input.isConnected) return;
            setListening(false);
            if (cancelled) return;
            if (text) {
              input.value = text;
              onInputChanged();
              onSearch(text);
            } else {
              reportVoiceError(error, input, { quiet });
            }
          },
        });
        if (!done) {
          session = started;
          activeVoiceSession = started;
        }
      } catch (err) {
        busy = false;
        if (input.isConnected) setListening(false);
        reportVoiceError((err && err.voiceCode) || 'failed', input, { quiet });
      }
    }

    button.addEventListener('click', (e) => {
      e.preventDefault();
      e.stopPropagation();
      if (session) session.cancel();
      else start();
    });
    return { start };
  }

  /**
   * Which of 'VIDEO' and 'KARAOKE' the jukebox offers: only a Professional jukebox connected to
   * directly (Private Server) has any. An older jukebox does not know the question.
   */
  async function loadVideoKaraokeTypes() {
    try {
      return await api('/api/song-library/video-karaoke-types') || [];
    } catch {
      return [];
    }
  }

  /** The "Video/Karaoke Only" switch, named after what the jukebox has; nothing if it has none. */
  function videoKaraokeToggleHtml(types, checked) {
    if (!types.length) return '';
    const label = types.length > 1 ? 'Video/Karaoke Only'
      : types[0] === 'KARAOKE' ? 'Karaoke Only' : 'Videos Only';
    return `
      <label class="search-video-toggle" for="searchVideoToggle">
        <span>${label}</span>
        <span class="toggle-switch">
          <input type="checkbox" role="switch" id="searchVideoToggle" ${checked ? 'checked' : ''}>
          <span class="toggle-track"><span class="toggle-thumb"></span></span>
        </span>
      </label>`;
  }

  /** The first page of each result category; nothing found if the jukebox cannot be reached. */
  async function runSearch(query, videoKaraoke) {
    const params = new URLSearchParams({ searchFor: query });
    if (videoKaraoke) params.set('videoKaraoke', 'true');
    try {
      return await api(`/api/song-library/search?${params.toString()}`);
    } catch {
      return { artists: [], albums: [], songs: [] };
    }
  }

  async function renderSearchEntry(params = {}) {
    const MIN_SEARCH_CHARS = 3;
    const [history, videoKaraokeTypes] =
      await Promise.all([loadSearchHistory(), loadVideoKaraokeTypes()]);

    function historyHtml(items) {
      if (!items.length) return '<div class="search-empty">No recent searches</div>';
      return items.map((q, i) => `
        <div class="search-history-item" data-index="${i}">
          <span class="search-history-clock">&#128336;</span>
          <span class="search-history-text">${escHtml(q)}</span>
          <button class="search-history-remove" data-index="${i}" title="Remove">&#10005;</button>
        </div>`).join('');
    }

    function render() {
      contentPanel.innerHTML = `
        <div class="search-screen">
          <div class="search-top-bar">
            <button class="search-back-btn" id="searchBackBtn">&#8592;</button>
            <div class="search-input-bar">
              <span class="search-icon">&#128269;</span>
              <input type="search" class="search-input-field" id="searchEntryInput"
                     placeholder="Search for music" autocomplete="off" enterkeyhint="search">
              <button class="search-clear-btn" id="searchClearBtn" style="display:none">&#10005;</button>
              ${voiceButtonHtml('searchVoiceBtn')}
            </div>
          </div>
          ${videoKaraokeToggleHtml(videoKaraokeTypes, params.videoKaraoke)}
          <div class="search-history-list" id="searchHistoryList">
            ${historyHtml(history)}
          </div>
          ${bottomTabsHtml(state.currentMainTab)}
        </div>`;

      wireBackBtn();

      const input = document.getElementById('searchEntryInput');
      const clearBtn = document.getElementById('searchClearBtn');

      document.getElementById('searchBackBtn').addEventListener('click', () => goBack());
      // Kept in this screen's own history entry, so Back from the results keeps it and a new
      // search starts with music again.
      document.getElementById('searchVideoToggle')?.addEventListener('change', (e) => {
        params.videoKaraoke = e.target.checked;
        recordHistory();
        input.focus();
      });

      input.addEventListener('input', () => {
        clearBtn.style.display = input.value ? 'flex' : 'none';
      });
      input.addEventListener('keydown', (e) => {
        if (e.key !== 'Enter') return;
        // Without this, the rest of the Enter press reaches the minimum-length popup's
        // just-focused OK button and closes it at once (and also fires a duplicate 'search' event).
        e.preventDefault();
        if (input.value.trim()) executeSearch(input.value.trim());
      });
      input.addEventListener('search', () => {
        if (input.value.trim()) executeSearch(input.value.trim());
      });

      clearBtn.addEventListener('click', () => {
        input.value = '';
        clearBtn.style.display = 'none';
        input.focus();
      });

      // History item click — run search from history
      document.getElementById('searchHistoryList').addEventListener('click', async (e) => {
        const removeBtn = e.target.closest('.search-history-remove');
        if (removeBtn) {
          const idx = parseInt(removeBtn.dataset.index, 10);
          history.splice(idx, 1);
          await deleteSearchHistoryItem(idx);
          document.getElementById('searchHistoryList').innerHTML = historyHtml(history);
          // re-index data-index attributes
          document.querySelectorAll('.search-history-item').forEach((el, i) => {
            el.dataset.index = i;
            el.querySelector('.search-history-remove').dataset.index = i;
          });
          return;
        }
        const item = e.target.closest('.search-history-item');
        if (item) {
          await executeSearch(history[parseInt(item.dataset.index, 10)]);
        }
      });

      const voiceBtn = document.getElementById('searchVoiceBtn');
      const voice = voiceBtn
        ? wireVoiceSearch(voiceBtn, input, {
          onSearch: (text) => executeSearch(text),
          onInputChanged: () => { clearBtn.style.display = input.value ? 'flex' : 'none'; },
        })
        : null;

      const startListening = voice && state.voiceSearchOnEntry;
      state.voiceSearchOnEntry = false;
      if (startListening) {
        // Arrived from the home screen's microphone: start listening instead of typing.
        voice.start({ quiet: true });
      } else {
        // Give the search bar keyboard focus immediately — on touch devices this
        // is what triggers the browser's native on-screen keyboard.
        input.focus();
      }
    }

    async function executeSearch(query) {
      if (query.trim().length < MIN_SEARCH_CHARS) {
        await showAppAlert({
          title: 'Search',
          message: `Please enter at least ${MIN_SEARCH_CHARS} characters to search.`,
        });
        document.getElementById('searchEntryInput')?.focus();
        return;
      }
      await saveSearchQuery(query);
      const videoKaraoke = videoKaraokeTypes.length > 0 && !!params.videoKaraoke;
      const result = await runSearch(query, videoKaraoke);
      navigateSub('search-results', { query, result, videoKaraoke, videoKaraokeTypes });
    }

    render();
  }

  function escHtml(str) {
    return str.replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/"/g,'&quot;');
  }

  function coverArtHtml(albumId, fallbackEmoji) {
    if (albumId != null) {
      return `<img class="result-thumb" src="${API_BASE}/api/locations/${state.locationId}/song-library/albums/${albumId}/coverArt"
               alt="" onerror="if(jukeRetryImg(this))return;this.outerHTML=\`<div class='result-thumb-placeholder'>${fallbackEmoji}</div>\`">`;
    }
    return `<div class="result-thumb-placeholder">${fallbackEmoji}</div>`;
  }

  function artistResultRow(a) {
    const thumb = a.artistId != null
      ? `<img class="result-thumb" src="${API_BASE}/api/locations/${state.locationId}/song-library/artists/${a.artistId}/coverArt"
               alt="" onerror="if(jukeRetryImg(this))return;this.outerHTML=\`<div class='result-thumb-placeholder'>&#127911;</div>\`">`
      : `<div class="result-thumb-placeholder">&#127911;</div>`;
    return `<div class="result-row artist-result-row" data-artist-id="${a.artistId ?? ''}">
      ${thumb}
      <div class="result-info">
        <div class="result-title">${escHtml(a.artistName || '')}</div>
        <div class="result-sub">${escHtml(artistSubText(a))}</div>
      </div>
    </div>`;
  }

  function albumResultRow(a) {
    const thumb = coverArtHtml(a.albumId, '&#128191;');
    // Set only for an album pulled in solely by a song-artist match -- its detail screen then
    // lists just these matching tracks.
    const matchedSongIds = (a.matchedSongIds || []).join(',');
    return `<div class="result-row album-result-row" data-album-id="${a.albumId ?? ''}" data-matched-song-ids="${matchedSongIds}">
      ${thumb}
      <div class="result-info">
        <div class="result-title">${escHtml(a.albumName || '')}</div>
        <div class="result-sub">Album &middot; ${escHtml(a.artistName || '')}</div>
      </div>
    </div>`;
  }

  function songResultRow(s) {
    const thumb = coverArtHtml(s.albumId, '&#127925;');
    const name = s.songName || s.title || '';
    const encoded = encodeURIComponent(JSON.stringify(s));
    return `<div class="result-row song-result-row" data-song="${encoded}">
      ${thumb}
      <div class="result-info">
        <div class="result-title">${escHtml(name)}</div>
        <div class="result-sub">Song &middot; ${escHtml(s.artistName || '')} &middot; ${escHtml(s.albumName || '')}</div>
      </div>
      <button class="result-menu-btn" title="More options">&#8942;</button>
    </div>`;
  }

  // Category keys map to both the SearchResultDto field name and the REST query param that
  // advances that category's own server page -- artists/albums/songs each scroll (and thus
  // page) independently, mirroring the JFC/Swing UI's per-category paging buffers.
  const SEARCH_CATEGORY_PAGE_PARAM = { artists: 'artistPage', albums: 'albumPage', songs: 'songPage' };
  const SEARCH_CATEGORY_ROW_FN = { artists: artistResultRow, albums: albumResultRow, songs: songResultRow };

  function renderSearchResults(params) {
    const { query, result, videoKaraoke = false, videoKaraokeTypes = [] } = params;
    const artists = result.artists || [];
    const albums  = result.albums  || [];
    const songs   = result.songs   || [];

    // Per-category infinite-scroll state -- page 0 is already in hand (the lists above), so the
    // next fetch for each category starts at page 1. A category starting out empty has nothing
    // further to fetch.
    const scrollState = {
      artists: { nextPage: 1, exhausted: artists.length === 0, loading: false },
      albums:  { nextPage: 1, exhausted: albums.length === 0,  loading: false },
      songs:   { nextPage: 1, exhausted: songs.length === 0,   loading: false },
    };

    async function loadMoreCategory(category) {
      const st = scrollState[category];
      if (st.loading || st.exhausted) return;
      st.loading = true;
      try {
        const pageParams = new URLSearchParams({ searchFor: query });
        if (videoKaraoke) pageParams.set('videoKaraoke', 'true');
        pageParams.set(SEARCH_CATEGORY_PAGE_PARAM[category], st.nextPage);
        const res = await api(`/api/song-library/search?${pageParams.toString()}`);
        const newItems = res[category] || [];
        if (newItems.length === 0) {
          st.exhausted = true;
        } else {
          st.nextPage += 1;
          const panel = document.getElementById('tab-' + category);
          if (panel) {
            panel.insertAdjacentHTML('beforeend', newItems.map(SEARCH_CATEGORY_ROW_FN[category]).join(''));
          }
        }
      } catch {
        // Transient failure -- leave exhausted/nextPage untouched so the next scroll retries.
      } finally {
        st.loading = false;
      }
    }

    function wireInfiniteScroll(category) {
      const panel = document.getElementById('tab-' + category);
      if (!panel) return;
      panel.addEventListener('scroll', () => {
        if (panel.scrollTop + panel.clientHeight >= panel.scrollHeight - 150) {
          loadMoreCategory(category);
        }
      });
    }

    const TOP_N = 3;
    const topArtists = artists.slice(0, TOP_N);
    const topAlbums  = albums.slice(0,  TOP_N);
    const topSongs   = songs.slice(0,   TOP_N);

    function topPanelHtml() {
      if (!topArtists.length && !topAlbums.length && !topSongs.length) {
        return `<div class="search-empty">No results found</div>`;
      }
      let html = '';
      if (topArtists.length) {
        html += `<div class="result-section-label">Artists</div>` + topArtists.map(artistResultRow).join('');
      }
      if (topAlbums.length) {
        html += `<div class="result-section-label">Albums</div>` + topAlbums.map(albumResultRow).join('');
      }
      if (topSongs.length) {
        html += `<div class="result-section-label">Songs</div>` + topSongs.map(songResultRow).join('');
      }
      return html;
    }

    contentPanel.innerHTML = `
      <div class="search-results-screen">
        <div class="search-top-bar">
          <button class="search-back-btn" id="searchResultsBackBtn">&#8592;</button>
          <div class="search-input-bar">
            <span class="search-icon">&#128269;</span>
            <div class="search-input-display">${escHtml(query)}</div>
            <button class="search-clear-btn" id="searchResultsClearBtn">&#10005;</button>
          </div>
        </div>
        ${videoKaraokeToggleHtml(videoKaraokeTypes, videoKaraoke)}
        <div class="search-tabs-bar">
          <button class="search-tab active" data-tab="top">Top</button>
          <button class="search-tab" data-tab="artists">Artists</button>
          <button class="search-tab" data-tab="albums">Albums</button>
          <button class="search-tab" data-tab="songs">Songs</button>
        </div>
        <div class="search-tab-panels">
          <div class="search-tab-panel active" id="tab-top">${topPanelHtml()}</div>
          <div class="search-tab-panel" id="tab-artists">
            ${artists.length ? artists.map(artistResultRow).join('') : '<div class="search-empty">No artists found</div>'}
          </div>
          <div class="search-tab-panel" id="tab-albums">
            ${albums.length ? albums.map(albumResultRow).join('') : '<div class="search-empty">No albums found</div>'}
          </div>
          <div class="search-tab-panel" id="tab-songs">
            ${songs.length ? songs.map(songResultRow).join('') : '<div class="search-empty">No songs found</div>'}
          </div>
        </div>
        ${bottomTabsHtml(state.currentMainTab)}
      </div>`;

    wireBackBtn();

    document.getElementById('searchResultsBackBtn').addEventListener('click', () => goBack());
    document.getElementById('searchResultsClearBtn').addEventListener('click', () => goBack());
    document.getElementById('searchVideoToggle')?.addEventListener('change', async (e) => {
      const screen = contentPanel.querySelector('.search-results-screen');
      const wanted = e.target.checked;
      const newResult = await runSearch(query, wanted);
      // The user may have left this screen, or flipped the switch back, while it was searching.
      if (!screen.isConnected || e.target.checked !== wanted) return;
      params.videoKaraoke = wanted;
      params.result = newResult;
      recordHistory();
      renderSearchResults(params);
    });

    // Artist / song row clicks — scoped to this screen's own wrapper (not the
    // persistent contentPanel) so listeners don't accumulate across re-renders
    // (e.g. when navigating back to search results).
    contentPanel.querySelector('.search-results-screen').addEventListener('click', (e) => {
      const artistRow = e.target.closest('.artist-result-row');
      if (artistRow) {
        const artistId = artistRow.dataset.artistId;
        if (artistId) navigateSub('artist-detail', { artistId: Number(artistId) });
        return;
      }
      const albumRow = e.target.closest('.album-result-row');
      if (albumRow) {
        const albumId = albumRow.dataset.albumId;
        const matchedSongIds = (albumRow.dataset.matchedSongIds || '')
          .split(',').filter(Boolean).map(Number);
        if (albumId) navigateSub('album-detail', { albumId: Number(albumId), matchedSongIds });
        return;
      }
      const row = e.target.closest('.song-result-row');
      if (!row) return;
      try {
        const song = JSON.parse(decodeURIComponent(row.dataset.song));
        showSongPopup(song);
      } catch { /* ignore */ }
    });

    // Tab switching
    contentPanel.querySelectorAll('.search-tab').forEach(tab => {
      tab.addEventListener('click', () => {
        contentPanel.querySelectorAll('.search-tab').forEach(t => t.classList.remove('active'));
        contentPanel.querySelectorAll('.search-tab-panel').forEach(p => p.classList.remove('active'));
        tab.classList.add('active');
        document.getElementById('tab-' + tab.dataset.tab).classList.add('active');
      });
    });

    // Infinite scroll — Artists/Albums/Songs tabs only; "Top" stays a fixed 3-item preview.
    wireInfiniteScroll('artists');
    wireInfiniteScroll('albums');
    wireInfiniteScroll('songs');
  }

  // ── Artist detail screen ────────────────────────────────────────────────

  function artistSongRow(s, i) {
    const thumb = coverArtHtml(s.albumId, '&#127925;');
    // In genre mode, the album name is followed by the song's genre in parentheses, matching
    // the Songs Hot Here list's artist-plus-genre format. See artistWithGenreText.
    const genreName = s.genreId != null ? (s.genreName || '').trim() : '';
    const albumGenre = (s.albumName || '') + (genreName ? ` (${genreName})` : '');
    return `<div class="result-row" data-index="${i}">
      ${thumb}
      <div class="result-info">
        <div class="result-title">${escHtml(s.songName || '')}</div>
        <div class="result-sub">${escHtml(albumGenre)}</div>
      </div>
      ${popularityBarsHtml(s.numPlays)}
    </div>`;
  }

  // Album release year for display, or '' when absent or the library's "1950" placeholder.
  function albumYear(album) {
    const year = (album.releaseDate || '').trim().slice(0, 4);
    return year === '1950' ? '' : year;
  }

  // Album publisher (record label) for display, or '' when absent or the library's "UNKNOWN"
  // placeholder (matched case-insensitively).
  function albumPublisher(album) {
    const label = (album.recordLabel || '').trim();
    return label.toUpperCase() === 'UNKNOWN' ? '' : label;
  }

  // Year followed by publisher, e.g. "1983 · Mercury", escaped for HTML; either may be omitted.
  function albumYearPublisherHtml(album) {
    return [albumYear(album), albumPublisher(album)].filter(Boolean).map(escHtml).join(' &middot; ');
  }

  function artistAlbumRow(al) {
    const thumb = coverArtHtml(al.albumId, '&#128191;');
    // In genre mode, the album's genre leads the secondary line, ahead of its year/label. Albums
    // outside any genre folder (song-library.use-genre=false) carry no genreId, so none is shown.
    const genreName = al.genreId != null ? (al.genreName || '').trim() : '';
    const subLine = [genreName ? escHtml(genreName) : '', albumYearPublisherHtml(al)]
      .filter(Boolean).join(' &middot; ');
    // Set only for another artist's album (e.g. a compilation) this artist is credited on --
    // its detail screen then lists just this artist's tracks.
    const matchedSongIds = (al.matchedSongIds || []).join(',');
    return `<div class="result-row" data-album-id="${al.albumId ?? ''}" data-matched-song-ids="${matchedSongIds}">
      ${thumb}
      <div class="result-info">
        <div class="result-title">${escHtml(al.albumName || '')}</div>
        <div class="result-sub">${subLine}</div>
      </div>
    </div>`;
  }

  async function renderArtistDetail(params = {}) {
    const ownEntry = state.navStack[state.navStack.length - 1];
    let showingSongs = params.tab === 'songs';
    contentPanel.innerHTML = subScreenShell('Artist', '<div class="stub-placeholder">Loading…</div>');
    wireBackBtn();

    // By album first (the album's own artist folder). A Compilations album has no single artist,
    // so the server refuses that lookup: fall back to the song's own artist, by id then by name
    // (e.g. A-ha's "Take On Me" on "Totally 80s").
    const lookups = [];
    if (params.albumId != null) lookups.push(`/api/song-library/artistByAlbum/${params.albumId}`);
    if (params.artistId != null) lookups.push(`/api/song-library/artists/${params.artistId}`);
    if (params.artistName) lookups.push(`/api/song-library/artist?artistName=${encodeURIComponent(params.artistName)}`);
    let artist = null;
    for (const url of lookups) {
      try {
        artist = await api(url);
        if (artist) break;
      } catch {
        // Try the next lookup.
      }
    }
    if (!artist) {
      const subContent = contentPanel.querySelector('.sub-content');
      if (subContent) subContent.innerHTML = '<div class="stub-placeholder">Could not load artist.</div>';
      return;
    }

    const byName = field => (a, b) => (a[field] || '').localeCompare(b[field] || '', undefined, { sensitivity: 'base' });
    const albumPlays = al => (al.songs || []).reduce((sum, s) => sum + (s.numPlays || 0), 0);
    // Popularity order (most played first); the sort button re-sorts copies of these.
    const albumsByPlays = [...(artist.albums || [])]
      .sort((a, b) => albumPlays(b) - albumPlays(a) || byName('albumName')(a, b));
    // On another artist's album (e.g. a compilation), only this artist's credited tracks count.
    const songsByPlays = (artist.albums || [])
      .flatMap(al => {
        const matchedIds = new Set(al.matchedSongIds || []);
        return (al.songs || []).filter(s => !matchedIds.size || matchedIds.has(s.songId));
      })
      .sort((a, b) => (b.numPlays || 0) - (a.numPlays || 0));

    // Each tab's sort: 'popularity' or 'name'. It is kept in that tab's own stack entry (the
    // Albums entry, or the Songs entry pushed on top of it), so Back from an album or song keeps it.
    let albumsSort = !showingSongs && params.sort === 'name' ? 'name' : 'popularity';
    let songsSort = showingSongs && params.sort === 'name' ? 'name' : 'popularity';
    let albums = albumsByPlays;
    let songs = songsByPlays;

    contentPanel.querySelector('.sub-title').textContent = artist.artistName || '';
    contentPanel.querySelector('.sub-content').innerHTML = `
      <div class="artist-tabs-bar">
        <button class="artist-tab${showingSongs ? '' : ' active'}" data-tab="albums">Albums</button>
        <button class="artist-tab${showingSongs ? ' active' : ''}" data-tab="songs">Songs</button>
      </div>
      <div class="artist-sort-label">
        <span id="artistSortText"></span>
        <button type="button" class="artist-sort-btn" id="artistSortBtn" aria-label="Change sort order">&#8693;</button>
      </div>
      <div class="artist-tab-panels">
        <div class="artist-tab-panel${showingSongs ? '' : ' active'}" id="artist-tab-albums"></div>
        <div class="artist-tab-panel${showingSongs ? ' active' : ''}" id="artist-tab-songs"></div>
      </div>`;

    function renderAlbumsPanel() {
      albums = albumsSort === 'name' ? [...albumsByPlays].sort(byName('albumName')) : albumsByPlays;
      document.getElementById('artist-tab-albums').innerHTML = albums.length
        ? albums.map(artistAlbumRow).join('') : '<div class="search-empty">No albums found</div>';
    }

    function renderSongsPanel() {
      songs = songsSort === 'name' ? [...songsByPlays].sort(byName('songName')) : songsByPlays;
      document.getElementById('artist-tab-songs').innerHTML = songs.length
        ? songs.map(artistSongRow).join('') : '<div class="search-empty">No songs found</div>';
    }

    function updateSortText() {
      const sort = showingSongs ? songsSort : albumsSort;
      document.getElementById('artistSortText').textContent = sort === 'name'
        ? (showingSongs ? 'Sorted by Song Name' : 'Sorted by Album Name')
        : 'Sorted by Popularity';
    }

    renderAlbumsPanel();
    renderSongsPanel();
    updateSortText();

    function showArtistTab(name) {
      contentPanel.querySelectorAll('.artist-tab')
        .forEach(t => t.classList.toggle('active', t.dataset.tab === name));
      contentPanel.querySelectorAll('.artist-tab-panel')
        .forEach(p => p.classList.toggle('active', p.id === 'artist-tab-' + name));
      updateSortText();
    }

    document.getElementById('artistSortBtn').addEventListener('click', () => {
      let sort;
      if (showingSongs) {
        songsSort = sort = songsSort === 'name' ? 'popularity' : 'name';
        renderSongsPanel();
      } else {
        albumsSort = sort = albumsSort === 'name' ? 'popularity' : 'name';
        renderAlbumsPanel();
      }
      updateSortText();
      // Save it in the showing tab's stack entry; same view, so this replaces its history entry.
      const top = state.navStack[state.navStack.length - 1];
      if (top && top.screen === 'artist-detail' && (top.params && top.params.tab === 'songs') === showingSongs) {
        top.params = { ...top.params, sort };
        recordHistory();
      }
    });

    // The Songs tab gets its own history entry (a second artist-detail entry with tab: 'songs'),
    // so the browser/phone Back button and the back arrow on Songs return to this artist's
    // Albums tab rather than leaving the artist.
    contentPanel.querySelectorAll('.artist-tab').forEach(tab => {
      tab.addEventListener('click', () => {
        const top = state.navStack[state.navStack.length - 1];
        if (tab.dataset.tab === 'songs' && !showingSongs) {
          showingSongs = true;
          if (ownEntry && top === ownEntry) {
            // The Songs entry has its own sort, starting at Popularity (not the Albums tab's sort).
            const { sort: _albumsSort, ...artistParams } = ownEntry.params || {};
            state.navStack.push({ screen: 'artist-detail', params: { ...artistParams, tab: 'songs' } });
            recordHistory();
            if (songsSort !== 'popularity') {
              songsSort = 'popularity';
              renderSongsPanel();
            }
          }
          showArtistTab('songs');
        } else if (tab.dataset.tab === 'albums' && showingSongs) {
          showingSongs = false;
          if (top && top.screen === 'artist-detail' && top.params && top.params.tab === 'songs'
              && state.navStack.length > 1) {
            goBack(); // back to the Albums entry underneath
          } else {
            showArtistTab('albums');
          }
        }
      });
    });

    contentPanel.querySelector('#artist-tab-songs').addEventListener('click', (e) => {
      const row = e.target.closest('.result-row');
      if (!row) return;
      const song = songs[parseInt(row.dataset.index, 10)];
      if (song) showSongPopup(song);
    });

    contentPanel.querySelector('#artist-tab-albums').addEventListener('click', (e) => {
      const row = e.target.closest('.result-row');
      if (!row) return;
      const albumId = row.dataset.albumId;
      const matchedSongIds = (row.dataset.matchedSongIds || '')
        .split(',').filter(Boolean).map(Number);
      if (albumId) navigateSub('album-detail', { albumId: Number(albumId), matchedSongIds });
    });
  }

  // ── Album detail screen ─────────────────────────────────────────────────

  // Mirrors SongTrackCellRenderer.barsForPlays thresholds in the JFC/Swing UI —
  // keep the two in sync if the popularity model changes.
  const POPULARITY_T1 = 10, POPULARITY_T2 = 25, POPULARITY_T3 = 50;

  function barsForPlays(plays) {
    if (plays >= POPULARITY_T3) return 3;
    if (plays >= POPULARITY_T2) return 2;
    if (plays >= POPULARITY_T1) return 1;
    return 0;
  }

  function popularityBarsHtml(numPlays) {
    const active = barsForPlays(numPlays || 0);
    const bars = [1, 2, 3]
      .map(n => `<span class="popularity-bar${n <= active ? ' active' : ''}"></span>`)
      .join('');
    return `<div class="popularity-bars">${bars}</div>`;
  }

  /** A compilation's songs are by different artists, so each row names its artist too. */
  function albumTrackRow(song, i, album) {
    const title = album.isCompilation
      ? `${song.artistName || album.artistName || ''} - ${song.songName || ''}`
      : song.songName || '';
    return `<div class="album-track-row" data-index="${i}">
      ${popularityBarsHtml(song.numPlays)}
      <div class="album-track-title">${escHtml(title)}</div>
    </div>`;
  }

  async function renderAlbumDetail(params = {}) {
    contentPanel.innerHTML = subScreenShell('Album', '<div class="stub-placeholder">Loading…</div>');
    wireBackBtn();

    let album;
    try {
      album = await api(`/api/song-library/albums/${params.albumId}`);
    } catch {
      contentPanel.querySelector('.sub-content').innerHTML = '<div class="stub-placeholder">Could not load album.</div>';
      return;
    }

    const songs = [...(album.songs || [])].sort((a, b) => (a.trackNumber || 0) - (b.trackNumber || 0));
    // Opened from a search album result reached only by a song-artist match: list just the
    // tracks that hit the search term.
    const matchedIds = new Set(params.matchedSongIds || []);
    const visibleSongs = matchedIds.size ? songs.filter(s => matchedIds.has(s.songId)) : songs;
    // Release year and publisher (record label), e.g. "1982 · Capitol"; either may be absent.
    const yearPublisher = albumYearPublisherHtml(album);
    const coverHtml = album.albumId != null
      ? `<img class="album-detail-cover" src="${API_BASE}/api/locations/${state.locationId}/song-library/albums/${album.albumId}/coverArt"
              alt="" onerror="if(jukeRetryImg(this))return;this.outerHTML=\`<div class='album-detail-cover album-detail-cover-placeholder'>&#128191;</div>\`">`
      : `<div class="album-detail-cover album-detail-cover-placeholder">&#128191;</div>`;

    contentPanel.querySelector('.sub-title').textContent = album.albumName || '';
    contentPanel.querySelector('.sub-content').innerHTML = `
      <div class="album-detail-header">
        ${coverHtml}
        <div class="album-detail-header-info">
          <div class="album-detail-artist" id="albumDetailArtist">${escHtml(album.artistName || '')}</div>
          ${yearPublisher ? `<div class="album-detail-meta">${yearPublisher}</div>` : ''}
        </div>
      </div>
      ${state.token && visibleSongs.length ? `
      <div class="playlist-view-actions album-view-actions">
        <button class="playlist-select-multiple-btn" id="albumSelectMultipleBtn">
          ${SELECT_MULTIPLE_ICON_SVG}<span>Select Multiple</span>
        </button>
      </div>` : ''}
      <div class="album-track-list">
        ${visibleSongs.length ? visibleSongs.map((s, i) => albumTrackRow(s, i, album)).join('') : '<div class="search-empty">No songs found</div>'}
      </div>`;

    // Queueing needs an account, so Select Multiple is offered only when signed in.
    document.getElementById('albumSelectMultipleBtn')?.addEventListener('click', () => {
      navigateSub('album-multi-select', {
        isCompilation: !!album.isCompilation,
        songs: visibleSongs.map(s => ({
          ...s,
          albumId: s.albumId ?? album.albumId,
          albumName: s.albumName || album.albumName,
          artistName: s.artistName || album.artistName,
        })),
      });
    });

    contentPanel.querySelector('.album-track-list').addEventListener('click', (e) => {
      const row = e.target.closest('.album-track-row');
      if (!row) return;
      const song = visibleSongs[parseInt(row.dataset.index, 10)];
      if (song) showSongPopup(song);
    });

    const artistEl = document.getElementById('albumDetailArtist');
    // A Compilations album has no single artist to open ("Compilations" is only its folder), so
    // its artist name stays plain text.
    if (artistEl && album.albumId != null && !album.isCompilation) {
      artistEl.classList.add('album-detail-artist-link');
      artistEl.addEventListener('click', () => navigateSub('artist-detail', { albumId: album.albumId }));
    }
  }

  // ── Song Queue screen ────────────────────────────────────────────────────

  const QUEUE_TOP_N = 6;
  // Free play (a non-commercial jukebox) shows the whole queue, loaded this many at a time as
  // the patron scrolls (about two screens' worth).
  const QUEUE_PAGE_SIZE = 12;

  // Set while the Song Queue screen is showing; the /topic/queue and /topic/now-playing
  // handlers call it so the screen follows song transitions and other users' queue changes.
  let activeSongQueueRefresh = null;

  /**
   * @param params.selectedKey an `albumId:songId` key to select once the queue loads -- set when
   *        the patron comes back from a credits-shortfall detour (see handleAction).
   */
  async function renderSongQueue(params = {}) {
    // The move/remove buttons and the order note live in the sticky .sub-footer, just above the
    // Music / Add Funds tabs, so they stay on screen however far the queue list scrolls.
    contentPanel.innerHTML = subScreenShell('Song Queue',
      '<div class="stub-placeholder">Loading&hellip;</div>',
      '<div class="queue-footer-panel"></div>');
    wireBackBtn();
    const subContent = contentPanel.querySelector('.sub-content');
    const footerPanel = contentPanel.querySelector('.queue-footer-panel');

    let nowPlaying = null;
    let topQueue = [];
    let selectedIndex = -1;
    let reloadSeq = 0;
    let initialSelectedKey = params.selectedKey || null;
    // Free play: the whole queue, a page at a time (see loadMore); otherwise only the next
    // QUEUE_TOP_N songs. allLoaded: the last page has come back.
    const paged = freePlay();
    let allLoaded = !paged;
    let loadingMore = false;

    function songKey(entry) {
      const s = entry?.song;
      return s ? `${s.albumId}:${s.songId}` : null;
    }

    async function reload() {
      const seq = ++reloadSeq;
      const selectedKey = selectedIndex >= 0 ? songKey(topQueue[selectedIndex]) : initialSelectedKey;
      // Free play: as many songs as are already showing (at least a page), so a refresh keeps
      // the rows the patron scrolled down to.
      const size = Math.max(QUEUE_PAGE_SIZE, topQueue.length);
      const [np, queue] = await Promise.all([
        api('/api/song-player/nowPlayingSong').catch(() => null),
        api(paged ? `/api/song-queue/queuedSongs?page=0&pageSize=${size}` : '/api/song-queue/queuedSongs')
          .catch(() => []),
      ]);
      // Drop stale responses (a newer reload started) and responses for a screen that's gone.
      if (seq !== reloadSeq || !subContent.isConnected) return;
      initialSelectedKey = null;
      nowPlaying = np;
      if (paged) {
        topQueue = queue || [];
        allLoaded = topQueue.length < size;
      } else {
        topQueue = (queue || []).slice(0, QUEUE_TOP_N);
      }
      // Keep the same song selected as it moves. Like the kiosk's QueuePanel, never leave a
      // non-empty queue unselected, so the move/remove buttons show their cost straight away:
      // when the selected song is gone (removed, played, or out of the top N), select the row now
      // at its old position (clamped to the last row), and otherwise select the first song.
      const prevIndex = selectedIndex;
      selectedIndex = selectedKey ? topQueue.findIndex(e => songKey(e) === selectedKey) : -1;
      if (selectedIndex < 0 && topQueue.length) {
        selectedIndex = prevIndex >= 0 ? Math.min(prevIndex, topQueue.length - 1) : 0;
      }
      render();
      maybeLoadMore();
    }

    /** Free play: the next page of the queue, appended below the rows already showing. */
    async function loadMore() {
      if (allLoaded || loadingMore) return;
      loadingMore = true;
      const seq = reloadSeq;
      // Every page but the last is full, so the rows showing are whole pages.
      const page = Math.floor(topQueue.length / QUEUE_PAGE_SIZE);
      let rows;
      try {
        rows = await api(`/api/song-queue/queuedSongs?page=${page}&pageSize=${QUEUE_PAGE_SIZE}`) || [];
      } catch {
        loadingMore = false;
        return;
      }
      loadingMore = false;
      // A reload in the meantime already has the queue as it is now.
      if (seq !== reloadSeq || !subContent.isConnected) return;
      topQueue = topQueue.concat(rows);
      allLoaded = rows.length < QUEUE_PAGE_SIZE;
      render();
      maybeLoadMore();
    }

    function maybeLoadMore() {
      if (allLoaded || loadingMore || !subContent.isConnected) return;
      // Near the bottom, or a short list that does not fill the screen.
      if (contentPanel.scrollTop + contentPanel.clientHeight >= contentPanel.scrollHeight - 300) loadMore();
    }

    if (paged) setContentPanelScrollHandler(maybeLoadMore);

    activeSongQueueRefresh = () => {
      if (!subContent.isConnected) {
        activeSongQueueRefresh = null;
        return;
      }
      reload();
    };

    function nowPlayingHtml() {
      if (!nowPlaying) {
        return `<div class="queue-now-playing-row">
          <div class="queue-now-playing-info">
            <div class="queue-now-playing-song">No music playing</div>
          </div>
        </div>`;
      }
      const art = nowPlaying.albumId != null
        ? `<img class="queue-now-playing-thumb" src="${API_BASE}/api/locations/${state.locationId}/song-library/albums/${nowPlaying.albumId}/coverArt"
                alt="" onerror="if(jukeRetryImg(this))return;this.remove()">`
        : '';
      return `<div class="queue-now-playing-row now-playing-album-link">
        ${art}
        <div class="queue-now-playing-info">
          <div class="queue-now-playing-song">${escHtml(nowPlaying.songName || '')}</div>
          <div class="queue-now-playing-artist">${escHtml(nowPlaying.artistName || '')}</div>
        </div>
      </div>`;
    }

    function queueRowHtml(entry, i) {
      const s = entry.song || {};
      return `<div class="queue-song-row${i === selectedIndex ? ' selected' : ''}" data-index="${i}">
        ${coverArtHtml(s.albumId, '&#127925;')}
        <div class="result-info">
          <div class="result-title">${escHtml(queueEntryTitle(entry))}</div>
          <div class="result-sub">${escHtml(s.artistName || '')}</div>
        </div>
      </div>`;
    }

    function actionButtonHtml(action, label) {
      return `<button class="queue-action-btn state-grey" data-action="${action}" disabled>
        <span class="qab-label">${label}</span>
        <span class="qab-sub"></span>
      </button>`;
    }

    function render() {
      // Replacing the rows must not jump the list back to the top (a refresh, or a page loaded).
      const scrollTop = contentPanel.scrollTop;
      subContent.innerHTML = `
        <div class="queue-now-playing-label">Now Playing:</div>
        ${nowPlayingHtml()}
        <div class="queue-section-label">${paged ? 'Play Queue' : `Play Queue (Next ${QUEUE_TOP_N} Songs)`}</div>
        <div class="queue-song-list" id="queueSongList">
          ${topQueue.length ? topQueue.map(queueRowHtml).join('')
            : '<div class="stub-placeholder">The queue is currently empty.</div>'}
        </div>`;
      footerPanel.innerHTML = `
        <div class="queue-action-buttons">
          ${actionButtonHtml('up', 'Move Song Up')}
          ${actionButtonHtml('down', 'Move Song Down')}
          ${actionButtonHtml('remove', 'Remove Song')}
        </div>
        <div class="queue-order-note">
          <span class="queue-order-note-icon">&#8505;</span>
          Order may change pending additional song selections purchased with priority play or queue operations by other users.  In addition, your song may be removed, at cost by others.  This likely will not happen if you do not troll the jukebox.
        </div>`;

      wireNowPlayingAlbumLinks(subContent, nowPlaying);

      subContent.querySelectorAll('.queue-song-row').forEach((row, i) => {
        row.addEventListener('click', () => {
          selectedIndex = i;
          subContent.querySelectorAll('.queue-song-row').forEach(r => r.classList.remove('selected'));
          row.classList.add('selected');
          updateActionButtons();
        });
      });

      footerPanel.querySelectorAll('.queue-action-btn').forEach(btn => {
        btn.addEventListener('click', () => handleAction(btn.dataset.action));
      });

      updateActionButtons();
      contentPanel.scrollTop = scrollTop;
    }

    function updateActionButtons() {
      const upBtn = footerPanel.querySelector('.queue-action-btn[data-action="up"]');
      const downBtn = footerPanel.querySelector('.queue-action-btn[data-action="down"]');
      const removeBtn = footerPanel.querySelector('.queue-action-btn[data-action="remove"]');
      if (!upBtn || !downBtn || !removeBtn) return;

      const entry = selectedIndex >= 0 ? topQueue[selectedIndex] : null;
      const cost = entry ? queueActionCost(entry.priority) : 0;
      const afford = state.numCredits >= cost;

      function apply(btn, locked) {
        const sub = btn.querySelector('.qab-sub');
        btn.classList.remove('state-grey', 'state-normal', 'state-warn');
        btn.disabled = true;
        delete btn.dataset.shortfall;
        if (!entry || locked) {
          btn.classList.add('state-grey');
          sub.textContent = '';
          return;
        }
        if (afford) {
          btn.classList.add('state-normal');
          sub.textContent = freePlay() ? '' : formatCredits(cost);
          btn.disabled = false;
        } else {
          // Tappable: the "ADD N CREDITS" warning leads to Add Funds (or Login), see handleAction.
          btn.classList.add('state-warn');
          const needed = cost - state.numCredits;
          sub.textContent = formatShortfall(needed);
          btn.dataset.shortfall = '1';
          btn.disabled = false;
        }
      }

      apply(upBtn, selectedIndex <= 0);
      // Free play: the last row showing is not the last song until every page has loaded.
      apply(downBtn, selectedIndex < 0 || (allLoaded && selectedIndex >= topQueue.length - 1));
      apply(removeBtn, false);
    }

    async function handleAction(action) {
      if (selectedIndex < 0) return;
      const entry = topQueue[selectedIndex];
      if (!state.token || state.numCredits < queueActionCost(entry.priority)) {
        // Signed out (changing the queue needs an account even when it costs nothing, e.g. in
        // free play), or a credits shortfall: off to Login or Add Funds, like the song popup.
        // Store the selection in this screen's history entry first, so Back -- or the return
        // after signing in -- shows the queue with the same song still selected.
        const selectedKey = songKey(entry);
        const top = state.navStack[state.navStack.length - 1];
        if (top && top.screen === 'song-queue') {
          top.params = { ...(top.params || {}), selectedKey };
          withHistory('replace', recordHistory);
        }
        handleCreditsShortfall({ kind: 'queue', selectedKey });
        return;
      }
      const song = entry.song;
      const endpoint = action === 'up' ? 'moveSongUpInQueue'
        : action === 'down' ? 'moveSongDownInQueue'
        : 'removeSongDownFromQueue';
      const cost = queueActionCost(entry.priority);
      const credits = formatCredits(cost, 'Credits');
      const what = songDescription(song);
      const texts = {
        up:     { title: 'Move Song Up',   ask: `Move ${what} up in the queue`,   done: `${what} was moved up in the queue`,   label: 'Move' },
        down:   { title: 'Move Song Down', ask: `Move ${what} down in the queue`, done: `${what} was moved down in the queue`, label: 'Move' },
        remove: { title: 'Remove Song',    ask: `Remove ${what} from the queue`,  done: `${what} was removed from the queue`,  label: 'Remove' },
      }[action];
      if (!(await confirmSpend({ title: texts.title, message: `${texts.ask} for ${credits}?`, confirmLabel: texts.label }))) {
        return;
      }
      if (!subContent.isConnected) return; // left the screen while deciding
      try {
        await geoApi(`/api/song-queue/${endpoint}`, {
          method: 'POST',
          body: JSON.stringify({ albumId: song.albumId, songId: song.songId }),
        });
        await reload();
        await showSpendResult({ title: texts.title, message: `${texts.done} for ${credits}.` });
      } catch (err) {
        showAppAlert({ title: 'Song Queue', message: queueErrorMessage(err, 'Could not update the queue: ') });
      }
    }

    await reload();
  }

  // ── Song bottom-sheet popup ─────────────────────────────────────────────

  let _songPopupTimer = null;
  let lastSingerName = null; // as last sent for a karaoke song; null: the account's first name

  function dismissSongPopup() {
    clearTimeout(_songPopupTimer);
    const overlay = document.getElementById('songPopupOverlay');
    if (!overlay) return;
    overlay.classList.remove('song-popup-visible');
    setTimeout(() => overlay.remove(), 300);
  }

  function resetSongPopupTimer() {
    clearTimeout(_songPopupTimer);
    _songPopupTimer = setTimeout(dismissSongPopup, 20000);
  }

  /**
   * Lets a bottom sheet (.song-popup) be dragged down with a finger and dismissed when released
   * far or fast enough; a shorter drag springs back. A sheet that scrolls its own content only
   * starts dragging while scrolled to the top, so swiping up and down through a long list still
   * scrolls it.
   */
  function enableSheetSwipeDismiss(sheet, onDismiss) {
    let startY = 0, startTime = 0, dy = 0, tracking = false, dragging = false;

    const reset = () => {
      sheet.style.transition = '';
      sheet.style.transform = '';
    };

    sheet.addEventListener('touchstart', (e) => {
      if (e.touches.length !== 1) { tracking = false; return; }
      tracking  = sheet.scrollTop <= 0;
      dragging  = false;
      dy        = 0;
      startY    = e.touches[0].clientY;
      startTime = Date.now();
    }, { passive: true });

    sheet.addEventListener('touchmove', (e) => {
      if (!tracking) return;
      dy = e.touches[0].clientY - startY;
      if (!dragging) {
        // Moving up (or scrolled content) is a normal scroll, not a dismiss gesture.
        if (dy < 0 || sheet.scrollTop > 0) { tracking = false; return; }
        if (dy < 8) return;
        dragging = true;
        sheet.style.transition = 'none';
      }
      e.preventDefault();
      sheet.style.transform = `translateY(${Math.max(0, dy)}px)`;
    }, { passive: false });

    const end = () => {
      if (!tracking) return;
      tracking = false;
      if (!dragging) return;
      dragging = false;
      const velocity = dy / Math.max(1, Date.now() - startTime);  // px per ms
      const dismiss  = dy > Math.min(120, sheet.offsetHeight * 0.3) || (dy > 30 && velocity > 0.5);
      // Clearing the inline styles hands the sheet back to its CSS transition, which then
      // animates from where the finger left it: down off-screen, or back up into place.
      reset();
      if (dismiss) onDismiss();
    };
    sheet.addEventListener('touchend', end);
    sheet.addEventListener('touchcancel', end);
  }

  /**
   * Why the queue's rules refuse `song` right now, or null. Only checked for a signed-in patron
   * (the endpoint needs an account); null when it cannot be checked, leaving the server -- which
   * enforces the same rules on every add -- to decide when the patron taps Play.
   */
  async function songIneligibleReason(song) {
    if (!state.token || song.albumId == null || song.songId == null) return null;
    try {
      const results = await api('/api/song-queue/checkSongsEligibility', {
        method: 'POST',
        body: JSON.stringify({
          songIdentifiers: [{ locationId: state.locationId, albumId: song.albumId, songId: song.songId }],
          priority: 1,
        }),
      });
      return (results && results[0] && results[0].ineligibleReason) || null;
    } catch {
      return null;
    }
  }

  /** "'Song' by Artist" (or just "'Song'") for the spend confirmation and result popups. */
  function songDescription(song) {
    const name = `'${(song && (song.songName || song.title)) || ''}'`;
    return song && song.artistName ? `${name} by ${song.artistName}` : name;
  }

  /** A song's ineligibility, phrased for the patron (mirrors SongQueueServiceImpl.ineligibleMessage). */
  function ineligibleSongMessage(songName, reason) {
    const trimmed = (reason || '').replace(/[.\s]+$/, '');
    const title = `"${songName || 'This song'}"`;
    return /^(has|is|was) /.test(trimmed)
      ? `${title} ${trimmed}.`
      : `${title} can't be played right now: ${trimmed}.`;
  }

  async function showSongPopup(song, opts = {}) {
    // Remove any existing popup
    const existing = document.getElementById('songPopupOverlay');
    if (existing) existing.remove();
    clearTimeout(_songPopupTimer);

    // Read-only mode (e.g. tapping a song already in the Song Queue) shows the same sheet
    // minus the two "add to queue" actions — there's nothing to add, it's already queued.
    const readOnly = !!opts.readOnly;

    const credits = state.numCredits;
    // highestPriority already IS the next available priority level (queue's top + 1, or 2 if
    // empty) -- mirrors AddSongToQueueCard, which uses it directly as both the cost basis and
    // the priority to queue at. Do not add another +1 here. While this user still has a priority
    // play waiting in the queue, the server returns that play's level instead, so later priority
    // plays cost the same and queue behind it.
    // Priority Play is offered only when another user's selection (priority 1 or higher) is waiting
    // in the queue -- never over an empty queue, background music alone, or only this user's own
    // songs. Mirrors SongQueueService.isPriorityPlayAllowed, which the server enforces regardless.
    const [priorityLevel, ineligibleReason, queuedSongs] = readOnly ? [1, null, []] : await Promise.all([
      api('/api/song-queue/highestPriority').catch(() => 1).then(level => level || 1),
      songIneligibleReason(song),
      api('/api/song-queue/queuedSongs').catch(() => []),
    ]);
    const ineligible      = ineligibleReason != null;
    const myEmail         = (state.emailAddress || '').toLowerCase();
    const priorityAllowed = Array.isArray(queuedSongs) && queuedSongs.some(entry =>
      (entry.priority ?? 0) >= 1 && (entry.username || '').toLowerCase() !== myEmail);
    const costPlay        = queueAddCost(1, false);
    const costPriority    = queueAddCost(priorityLevel, true);
    const canPlay         = !ineligible && credits >= costPlay;
    const canPriority     = !ineligible && priorityAllowed && credits >= costPriority;

    const name      = escHtml(song.songName || song.title || '');
    const albumName = escHtml(song.albumName || '');
    const artist    = escHtml(song.artistName || '');
    const crawlText = `${albumName} · ${artist}`;

    const thumbHtml = song.albumId != null
      ? `<img class="song-popup-thumb" src="${API_BASE}/api/locations/${state.locationId}/song-library/albums/${song.albumId}/coverArt"
              alt="" onerror="if(jukeRetryImg(this))return;this.outerHTML='<div class=\\'song-popup-thumb song-popup-thumb-placeholder\\'>&#127925;</div>'">`
      : `<div class="song-popup-thumb song-popup-thumb-placeholder">&#127925;</div>`;

    // An ineligible song greys both play actions out (it is not a credits problem); otherwise an
    // unaffordable action is flagged with the credits warning.
    const actionClass = (can) => ineligible ? 'song-popup-action song-popup-action--disabled'
      : can ? 'song-popup-action' : 'song-popup-action song-popup-action--warn';
    const creditClass = (can) => ineligible || can ? 'spa-credits' : 'spa-credits spa-credits--warn';
    // Unavailable (not a credits problem) is greyed out like an ineligible song.
    const priorityClass       = priorityAllowed ? actionClass(canPriority)
      : 'song-popup-action song-popup-action--disabled';
    const playClass           = actionClass(canPlay);
    const priorityCreditClass = priorityAllowed ? creditClass(canPriority) : 'spa-credits';
    const playCreditClass     = creditClass(canPlay);
    const warnMark = (can) => ineligible || can ? '' : ' ⚠';
    // The warn case alone reads "Add N Credits" instead of the plain cost -- local to this sheet,
    // so it doesn't change formatCredits' other callers (e.g. the "Not Enough Credits" dialog).
    // Free play: no cost to show (and every action is affordable, so there is no warning either).
    const creditsLabel = (can, cost) => freePlay() ? ''
      : (ineligible || can) ? formatCredits(cost, 'Credits') : `Add ${formatCredits(cost, 'Credits')}`;

    const overlay = document.createElement('div');
    overlay.id = 'songPopupOverlay';
    overlay.className = 'song-popup-overlay';
    overlay.innerHTML = `
      <div class="song-popup" id="songPopup">
        <div class="song-popup-handle"></div>
        <button type="button" class="song-popup-close" aria-label="Close">&times;</button>
        <div class="song-popup-header">
          ${thumbHtml}
          <div class="song-popup-meta">
            <div class="song-popup-title">${name}</div>
            <div class="song-popup-crawl-wrap">
              <div class="song-popup-crawl">${crawlText}&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;${crawlText}</div>
            </div>
          </div>
        </div>
        ${readOnly ? '' : `
        ${state.geoFence?.enforced ? `
        <div class="song-popup-geo-note">&#128205; You must be at this location to queue songs.</div>` : ''}
        ${ineligible ? `
        <div class="song-popup-geo-note">${escHtml(ineligibleSongMessage(song.songName, ineligibleReason))}</div>` : ''}
        ${song.mediaType === 'KARAOKE' && !ineligible ? `
        <label class="song-popup-singer">Who is singing? (optional)
          <input class="form-input" type="text" id="spaSinger" maxlength="40" autocomplete="off"
                 value="${escHtml(lastSingerName || '')}">
        </label>` : ''}
        <div class="${playClass}" id="spaPlay">
          <span class="spa-label">Play Song</span>
          <span class="${playCreditClass}">${creditsLabel(canPlay, costPlay)}${warnMark(canPlay)}</span>
        </div>
        <div class="${priorityClass}" id="spaPlayPriority">
          <span class="spa-label">Play Priority Song</span>
          <span class="${priorityCreditClass}">${priorityAllowed ? `${creditsLabel(canPriority, costPriority)}${warnMark(canPriority)}` : 'Not available'}</span>
        </div>`}
        <div class="song-popup-action song-popup-action--icon" id="spaArtist">
          <span class="spa-icon">&#128100;</span>
          <span class="spa-label">View This Artist</span>
        </div>
        <div class="song-popup-action song-popup-action--icon" id="spaFavorite">
          <span class="spa-icon">&#10084;</span>
          <span class="spa-label" id="spaFavoriteLabel">${state.favoriteSongIds.has(`${song.albumId}_${song.songId}`) ? 'Remove from My Favorites' : 'Add to My Favorites'}</span>
        </div>
        <div class="song-popup-action song-popup-action--icon" id="spaPlaylist">
          <span class="spa-icon">&#127932;</span>
          <span class="spa-label">Add to a Playlist &hellip;</span>
        </div>
      </div>`;

    document.getElementById('app-shell').appendChild(overlay);

    // Ignore every tap until the sheet has finished sliding in: its actions move under the
    // finger meanwhile, so a quick second tap (e.g. a double-tap on the song that opened it)
    // could otherwise land on Play / Play Priority and spend credits, or on the background and
    // close it. Registered in the capture phase, so it runs before any action's own handler.
    let settled = false;
    const settle = () => { settled = true; };
    overlay.addEventListener('click', (e) => {
      if (!settled) {
        e.preventDefault();
        e.stopImmediatePropagation();
      }
    }, true);
    const sheet = overlay.querySelector('.song-popup');
    sheet.addEventListener('transitionend', (e) => {
      if (e.target === sheet && e.propertyName === 'transform') settle();
    });

    // Slide in after next frame
    requestAnimationFrame(() => {
      requestAnimationFrame(() => {
        overlay.classList.add('song-popup-visible');
        // Fallback for when no transition runs (e.g. reduced motion): the slide takes 300ms.
        setTimeout(settle, 400);
      });
    });

    // Dismiss on overlay background click or handle tap
    overlay.addEventListener('click', (e) => {
      if (e.target === overlay) dismissSongPopup();
    });
    overlay.querySelector('.song-popup-handle').addEventListener('click', dismissSongPopup);
    overlay.querySelector('.song-popup-close').addEventListener('click', dismissSongPopup);
    enableSheetSwipeDismiss(sheet, dismissSongPopup);

    // Reset timer on any interaction inside popup
    document.getElementById('songPopup').addEventListener('click', resetSongPopupTimer);

    const singerInput = overlay.querySelector('#spaSinger');
    if (singerInput) {
      singerInput.addEventListener('input', resetSongPopupTimer);
      singerInput.addEventListener('focus', resetSongPopupTimer);
      if (lastSingerName == null && state.token) {
        api('/api/users/me').then(profile => {
          if (lastSingerName == null && !singerInput.value) singerInput.value = profile.firstName || '';
        }).catch(() => { /* the patron can type it */ });
      }
    }

    async function submitPlay(priority, isPriorityPlay) {
      const singerName = singerInput ? singerInput.value.trim() : '';
      if (singerInput) lastSingerName = singerName;
      try {
        await geoApi('/api/song-queue/addSong', {
          method: 'POST',
          body: JSON.stringify({
            albumId: song.albumId, songId: song.songId, priority,
            priorityPlay: isPriorityPlay,
            ...(singerName ? { singerName } : {}),
          })
        });
        dismissSongPopup();
        const cost = isPriorityPlay ? costPriority : costPlay;
        await showSpendResult({
          title: 'Song Queued',
          message: `${songDescription(song)} was added to the queue${isPriorityPlay ? ' as a Priority Song' : ''}`
            + ` for ${formatCredits(cost, 'Credits')}.`,
        });
      } catch (err) {
        showAppAlert({ title: 'Play Song', message: queueErrorMessage(err, 'Could not add the song to the queue: ') });
      }
    }

    // Settings > Confirm Purchase. The sheet's idle timer is paused while the patron decides, and
    // nothing is played if the sheet was closed meanwhile (e.g. by the Back button).
    async function confirmPlay(isPriorityPlay, cost) {
      clearTimeout(_songPopupTimer);
      const what = songDescription(song);
      const ok = await confirmSpend({
        title: isPriorityPlay ? 'Play Priority Song' : 'Play Song',
        message: `Play ${what}${isPriorityPlay ? ' as a Priority Song' : ''} for ${formatCredits(cost, 'Credits')}?`,
        confirmLabel: 'Play',
      });
      if (!document.body.contains(overlay)) return false;
      resetSongPopupTimer();
      return ok;
    }

    // Clicking the credits-shortfall warning (not some other reason the row is unavailable), or
    // playing while signed out (queueing needs an account even when it costs nothing, e.g. in free
    // play), sends the patron straight to Add Funds -- or to Login when signed out -- instead of sitting there
    // unresponsive; the sheet reopens over the same song if they come back via Back or sign in
    // (see pendingCreditsReturn / showHistoryEntry / afterLogin).
    function onCreditsShortfall() {
      dismissSongPopup();
      handleCreditsShortfall({ kind: 'popup', song, opts });
    }

    document.getElementById('spaPlayPriority')?.addEventListener('click', async () => {
      if (ineligible || !priorityAllowed) { resetSongPopupTimer(); return; }
      if (!canPriority || !state.token) { onCreditsShortfall(); return; }
      resetSongPopupTimer();
      if (!(await confirmPlay(true, costPriority))) return;
      await submitPlay(priorityLevel, true);
    });

    document.getElementById('spaPlay')?.addEventListener('click', async () => {
      if (ineligible) { resetSongPopupTimer(); return; }
      if (!canPlay || !state.token) { onCreditsShortfall(); return; }
      resetSongPopupTimer();
      if (!(await confirmPlay(false, costPlay))) return;
      await submitPlay(1, false);
    });

    document.getElementById('spaArtist').addEventListener('click', () => {
      dismissSongPopup();
      // The song's own artist too: on a Compilations album the by-album lookup has no single artist.
      if (song.albumId != null || song.artistId != null || song.artistName) {
        navigateSub('artist-detail', {
          albumId: song.albumId ?? undefined,
          artistId: song.artistId ?? undefined,
          artistName: song.artistName || undefined,
        });
      }
    });

    document.getElementById('spaFavorite').addEventListener('click', async () => {
      if (!state.token) { dismissSongPopup(); state.pendingScreen = null; renderLogin(); return; }
      resetSongPopupTimer();
      const key = `${song.albumId}_${song.songId}`;
      const inFavs = state.favoriteSongIds.has(key);
      const label = document.getElementById('spaFavoriteLabel');
      try {
        if (inFavs) {
          await api('/api/users/playlists/favorites/songs', {
            method: 'DELETE',
            body: JSON.stringify({ locationId: state.locationId, albumId: song.albumId, songId: song.songId }),
          });
          state.favoriteSongIds.delete(key);
          if (label) label.textContent = 'Add to My Favorites';
        } else {
          await api('/api/users/playlists/favorites/songs', {
            method: 'POST',
            body: JSON.stringify({ locationId: state.locationId, albumId: song.albumId, songId: song.songId }),
          });
          state.favoriteSongIds.add(key);
          if (label) label.textContent = 'Remove from My Favorites';
        }
        refreshPlaylistsState();
      } catch (err) {
        showAppAlert({ title: 'My Favorites', message: 'Could not update My Favorites: ' + (err.message || err) });
      }
    });

    document.getElementById('spaPlaylist').addEventListener('click', () => {
      if (!state.token) { dismissSongPopup(); state.pendingScreen = null; renderLogin(); return; }
      dismissSongPopup();
      showSelectPlaylistSheet(song);
    });

    resetSongPopupTimer();
  }

  // ── Playlist helpers ────────────────────────────────────────────────────

  async function refreshPlaylistsState() {
    if (!state.token) return;
    try {
      const [playlists, favIds] = await Promise.all([
        api(withLocation('/api/users/playlists')).catch(() => []),
        api(withLocation('/api/users/playlists/favorites/songs')).catch(() => []),
      ]);
      state.myPlaylists     = playlists || [];
      state.favoriteSongIds = new Set((favIds || []).map(si => `${si.albumId}_${si.songId}`));
    } catch { /* ignore */ }
  }

  function playlistCoverArtHtml(p, cssClass) {
    const cls = cssClass || 'rp-thumb-img';
    if (p.name === 'My Favorites') {
      return `<div class="${cls}"><img src="${API_BASE}/images/MyFavorites_Playlist.png" alt="" style="width:100%;height:100%;object-fit:contain;"></div>`;
    }
    if (p.firstSongAlbumId != null) {
      return `<div class="${cls}"><img src="${API_BASE}/api/locations/${state.locationId}/song-library/albums/${p.firstSongAlbumId}/coverArt" alt=""
        onerror="if(jukeRetryImg(this))return;this.src='${API_BASE}/images/Generic_Playlist.png'" style="width:100%;height:100%;object-fit:cover;"></div>`;
    }
    return `<div class="${cls}"><img src="${API_BASE}/images/Generic_Playlist.png" alt="" style="width:100%;height:100%;object-fit:contain;"></div>`;
  }

  function playlistTileHtml(p) {
    const count = p.songCount === 1 ? '1 song' : `${p.songCount} songs`;
    return `<div class="rp-thumb-card playlist-tile">
      ${playlistCoverArtHtml(p)}
      <div class="rp-thumb-song">${escHtml(p.name)}</div>
      <div class="rp-thumb-artist">${escHtml(count)}</div>
    </div>`;
  }

  function createNewPlaylistTileHtml() {
    return `<div class="rp-thumb-card playlist-tile create-playlist-tile">
      <div class="rp-thumb-img playlist-tile-create-img">+</div>
      <div class="rp-thumb-song">Create New</div>
      <div class="rp-thumb-artist">&nbsp;</div>
    </div>`;
  }

  function renderPlaylistTileRow(playlists) {
    if (!playlists || playlists.length === 0) {
      return `<div class="rp-thumb-row">${createNewPlaylistTileHtml()}</div>`;
    }
    return `<div class="rp-thumb-row">${playlists.map(playlistTileHtml).join('')}${createNewPlaylistTileHtml()}</div>`;
  }

  function wirePlaylistTileClicks(containerId, playlists) {
    const body = document.getElementById(containerId);
    if (!body) return;
    const tiles = body.querySelectorAll('.playlist-tile');
    tiles.forEach((tile, i) => {
      tile.style.cursor = 'pointer';
      if (tile.classList.contains('create-playlist-tile')) {
        tile.addEventListener('click', () => showCreatePlaylistDialog({ onCreated: () => renderMyPlaylistsAll() }));
      } else {
        tile.addEventListener('click', () => navigateSub('playlist-detail', { playlist: playlists[i] }));
      }
    });
  }

  function renderMyPlaylistsAll() {
    const tiles = (state.myPlaylists || []).map(playlistTileHtml).join('') + createNewPlaylistTileHtml();
    contentPanel.innerHTML = subScreenShell('My Playlists', `
      <div class="playlist-grid">${tiles}</div>`);
    wireBackBtn();

    const playlists = state.myPlaylists || [];
    contentPanel.querySelectorAll('.playlist-tile').forEach((tile, i) => {
      tile.style.cursor = 'pointer';
      if (tile.classList.contains('create-playlist-tile')) {
        tile.addEventListener('click', () => showCreatePlaylistDialog({ onCreated: () => renderMyPlaylistsAll() }));
      } else {
        tile.addEventListener('click', () => navigateSub('playlist-detail', { playlist: playlists[i] }));
      }
    });
  }

  const PENCIL_ICON_SVG = `<svg viewBox="0 0 24 24" width="20" height="20" aria-hidden="true" fill="none"
      stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
      <path d="M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4Z"/></svg>`;
  const SELECT_MULTIPLE_ICON_SVG = `<svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true" fill="none"
      stroke="currentColor" stroke-width="2" stroke-linejoin="round">
      <rect x="8" y="3" width="13" height="13" rx="2"/><path d="M16 16v3a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-9a2 2 0 0 1 2-2h3"/></svg>`;

  /** The band under the title: "Sorted by Track Order" plus the live song count. */
  function playlistSortBandHtml(count) {
    return `
      <div class="playlist-sort-band">
        <div class="playlist-sort-label">Sorted by Track Order</div>
        <div class="playlist-sort-count">Total Songs: <span class="playlist-song-total">${count}</span></div>
      </div>`;
  }

  function playlistSongInfoHtml(s) {
    return `
      ${coverArtHtml(s.albumId, '&#127925;')}
      <div class="result-info">
        <div class="result-title">${escHtml(s.songName || '')}</div>
        <div class="result-sub">${escHtml(s.artistName || '')}</div>
      </div>`;
  }

  function playlistSongsPath(name) {
    return withLocation(`/api/users/playlists/${encodeURIComponent(name)}/songs`);
  }

  // ── Sub-screen: Playlist (view) ─────────────────────────────────────────
  async function renderPlaylistDetail(params = {}) {
    const playlist = params.playlist || {};
    const name = playlist.name || '';
    const isMyFavorites = name === 'My Favorites';

    contentPanel.innerHTML = subScreenShell(escHtml(name), '<div class="stub-placeholder">Loading…</div>');
    wireBackBtn();

    let songs = [];
    try {
      songs = await api(playlistSongsPath(name)) || [];
    } catch {
      contentPanel.querySelector('.sub-content').innerHTML = '<div class="stub-placeholder">Could not load playlist.</div>';
      return;
    }

    const songListHtml = songs.length
      ? songs.map((s, i) => `<div class="playlist-song-row" data-index="${i}">${playlistSongInfoHtml(s)}</div>`).join('')
      : '<div class="stub-placeholder">No songs yet. Add songs from the song menu.</div>';

    contentPanel.querySelector('.sub-content').innerHTML = `
      ${playlistSortBandHtml(songs.length)}
      <div class="playlist-view-actions">
        <button class="playlist-select-multiple-btn" id="selectMultipleBtn" ${songs.length ? '' : 'disabled'}>
          ${SELECT_MULTIPLE_ICON_SVG}<span>Select Multiple</span>
        </button>
        <div class="playlist-edit-anchor" id="playlistEditAnchor">
          <button class="playlist-edit-btn" id="playlistEditBtn" title="Edit playlist"
                  aria-label="Edit playlist" aria-haspopup="menu" aria-expanded="false">${PENCIL_ICON_SVG}</button>
        </div>
      </div>
      <div class="playlist-song-list">${songListHtml}</div>`;

    contentPanel.querySelectorAll('.playlist-song-row').forEach((row, i) => {
      row.addEventListener('click', () => showSongPopup(songs[i]));
    });

    document.getElementById('selectMultipleBtn').addEventListener('click', () => {
      navigateSub('playlist-multi-select', { playlist, songs });
    });

    // ── Pencil menu ──
    const editBtn = document.getElementById('playlistEditBtn');

    function closeEditMenu() {
      document.getElementById('playlistEditMenu')?.remove();
      editBtn.setAttribute('aria-expanded', 'false');
      document.removeEventListener('click', onOutsideClick, true);
    }

    function onOutsideClick(e) {
      const menu = document.getElementById('playlistEditMenu');
      if (!menu || (!menu.contains(e.target) && !editBtn.contains(e.target))) closeEditMenu();
    }

    editBtn.addEventListener('click', () => {
      if (document.getElementById('playlistEditMenu')) { closeEditMenu(); return; }
      const items = [{ id: 'order', label: 'Edit Track Order' }];
      if (!isMyFavorites) items.push({ id: 'rename', label: 'Rename' }, { id: 'delete', label: 'Delete' });
      const menu = document.createElement('div');
      menu.id = 'playlistEditMenu';
      menu.className = 'playlist-edit-menu';
      menu.setAttribute('role', 'menu');
      menu.innerHTML = items.map(item =>
        `<button class="playlist-edit-menu-item" role="menuitem" data-action="${item.id}">${item.label}</button>`).join('');
      document.getElementById('playlistEditAnchor').appendChild(menu);
      editBtn.setAttribute('aria-expanded', 'true');
      document.addEventListener('click', onOutsideClick, true);

      menu.querySelectorAll('.playlist-edit-menu-item').forEach(item => {
        item.addEventListener('click', () => {
          closeEditMenu();
          const action = item.dataset.action;
          if (action === 'order') navigateSub('playlist-edit-order', { playlist, songs });
          if (action === 'rename') renamePlaylist();
          if (action === 'delete') deletePlaylist();
        });
      });
    });

    async function renamePlaylist() {
      const newName = await showAppPrompt({
        title: 'Edit Playlist Name',
        placeholder: 'Playlist name',
        value: name,
        onSave: async (value) => {
          if (value === name) return null;
          if (value === 'My Favorites') return 'That name is reserved.';
          try {
            await api(withLocation(`/api/users/playlists/${encodeURIComponent(name)}`), {
              method: 'PUT',
              body: JSON.stringify({ playlistName: value }),
            });
            return null;
          } catch (err) {
            return /: 409$/.test(err.message || '')
              ? 'A playlist with that name already exists.'
              : 'Could not rename the playlist.';
          }
        },
      });
      if (newName == null || newName === name) return;
      await refreshPlaylistsState();
      const renamed = { ...playlist, name: newName };
      const current = state.navStack[state.navStack.length - 1];
      if (current && current.screen === 'playlist-detail') current.params = { ...current.params, playlist: renamed };
      withHistory('replace', recordHistory); // so Forward and a reload show the new name
      renderPlaylistDetail({ ...params, playlist: renamed });
    }

    async function deletePlaylist() {
      const confirmed = await showAppConfirm({
        title: 'Delete Playlist',
        message: `Are you sure you want to delete "${name}" from your playlists?`,
        confirmLabel: 'Delete',
      });
      if (!confirmed) return;
      try {
        await api(withLocation(`/api/users/playlists/${encodeURIComponent(name)}`), { method: 'DELETE' });
        await refreshPlaylistsState();
        goBack();
      } catch (err) {
        showAppAlert({ title: 'Delete Playlist', message: 'Could not delete the playlist: ' + (err.message || err) });
      }
    }
  }

  // ── Sub-screen: Playlist — Edit Track Order ─────────────────────────────
  // Removals and reordering only change a working copy; Save writes the whole list in one PUT.
  function renderPlaylistEditOrder(params = {}) {
    const playlist = params.playlist || {};
    const name = playlist.name || '';
    const working = (params.songs || []).slice();

    contentPanel.innerHTML = subScreenShell(escHtml(name), `
      ${playlistSortBandHtml(working.length)}
      <div class="playlist-song-list" id="playlistOrderList"></div>`, `
      <div class="playlist-bottom-bar">
        <button class="playlist-bar-btn cancel" id="editOrderCancelBtn">Cancel</button>
        <button class="playlist-bar-btn primary" id="editOrderSaveBtn">Save</button>
      </div>`);
    wireBackBtn();

    const list = document.getElementById('playlistOrderList');

    function renderList() {
      contentPanel.querySelector('.playlist-song-total').textContent = working.length;
      list.innerHTML = working.length
        ? working.map((s, i) => `
          <div class="playlist-order-row" data-index="${i}">
            <button class="playlist-order-remove" data-index="${i}" title="Remove from playlist"
                    aria-label="Remove ${escHtml(s.songName || '')} from playlist"><span></span></button>
            ${playlistSongInfoHtml(s)}
            <div class="playlist-order-handle" title="Drag to reorder" aria-label="Drag to reorder">
              <span></span><span></span><span></span>
            </div>
          </div>`).join('')
        : '<div class="stub-placeholder">This playlist is empty.</div>';

      list.querySelectorAll('.playlist-order-remove').forEach(btn => {
        btn.addEventListener('click', () => {
          working.splice(parseInt(btn.dataset.index, 10), 1);
          renderList();
        });
      });
      list.querySelectorAll('.playlist-order-handle').forEach(handle => {
        handle.addEventListener('pointerdown', (e) => startDrag(e, handle));
      });
    }

    // Drag a row by its handle: the row follows the pointer, the rows it passes slide over to
    // make room, and the move is applied to the working copy on release.
    function startDrag(e, handle) {
      if (e.button !== undefined && e.button !== 0) return;
      e.preventDefault();
      const row = handle.closest('.playlist-order-row');
      const rows = Array.from(list.querySelectorAll('.playlist-order-row'));
      const fromIdx = rows.indexOf(row);
      const rowStep = rows.length > 1 ? rows[1].offsetTop - rows[0].offsetTop : row.offsetHeight;
      const startY = e.clientY;
      let toIdx = fromIdx;

      handle.setPointerCapture(e.pointerId);
      row.classList.add('dragging');

      function onMove(ev) {
        const minDy = -fromIdx * rowStep;
        const maxDy = (rows.length - 1 - fromIdx) * rowStep;
        const dy = Math.max(minDy, Math.min(maxDy, ev.clientY - startY));
        row.style.transform = `translateY(${dy}px)`;
        toIdx = fromIdx + Math.round(dy / rowStep);
        rows.forEach((r, i) => {
          if (r === row) return;
          let shift = 0;
          if (fromIdx < toIdx && i > fromIdx && i <= toIdx) shift = -rowStep;
          if (toIdx < fromIdx && i >= toIdx && i < fromIdx) shift = rowStep;
          r.style.transform = shift ? `translateY(${shift}px)` : '';
        });
      }

      function onEnd() {
        handle.removeEventListener('pointermove', onMove);
        handle.removeEventListener('pointerup', onEnd);
        handle.removeEventListener('pointercancel', onEnd);
        if (toIdx !== fromIdx) {
          const [moved] = working.splice(fromIdx, 1);
          working.splice(toIdx, 0, moved);
        }
        renderList();
      }

      handle.addEventListener('pointermove', onMove);
      handle.addEventListener('pointerup', onEnd);
      handle.addEventListener('pointercancel', onEnd);
    }

    document.getElementById('editOrderCancelBtn').addEventListener('click', goBack);
    document.getElementById('editOrderSaveBtn').addEventListener('click', async () => {
      const btn = document.getElementById('editOrderSaveBtn');
      btn.disabled = true;
      btn.textContent = 'Saving…';
      try {
        await api(playlistSongsPath(name), {
          method: 'PUT',
          body: JSON.stringify(working.map(s => ({ albumId: s.albumId, songId: s.songId }))),
        });
        await refreshPlaylistsState();
        goBack();
      } catch (err) {
        btn.disabled = false;
        btn.textContent = 'Save';
        showAppAlert({ title: 'Edit Track Order', message: 'Could not save the playlist: ' + (err.message || err) });
      }
    });

    renderList();
  }

  // ── Sub-screens: Multi-Select Mode (playlist and album) ─────────────────
  // Each song is checked with checkSongsEligibility before it can be selected (one song per tap,
  // or every unchecked song at once for "Select all songs"); results are kept for the life of the
  // screen. addMultipleSongs still re-checks every song and charges only for those it queues.
  function renderPlaylistMultiSelect(params = {}) {
    const name = (params.playlist || {}).name || '';
    const songs = params.songs || [];
    return renderMultiSelect({
      songs,
      loadErrorText: 'Could not load playlist.',
      // Pair each displayed song with its stored identifier, which carries the song's locationId.
      loadIds: async () => {
        const storedIds = await api(withLocation(
          `/api/users/playlists/${encodeURIComponent(name)}/songIdentifiers`)) || [];
        const unpaired = storedIds.slice();
        return songs.map(s => {
          const k = unpaired.findIndex(id => id.albumId === s.albumId && id.songId === s.songId);
          return k >= 0 ? unpaired.splice(k, 1)[0] : { albumId: s.albumId, songId: s.songId };
        });
      },
      selectAllAllowed: () => true,
    });
  }

  function renderAlbumMultiSelect(params = {}) {
    const songs = params.songs || [];
    return renderMultiSelect({
      songs,
      loadErrorText: 'Could not load album.',
      loadIds: async () => songs.map(s => ({ locationId: state.locationId, albumId: s.albumId, songId: s.songId })),
      // Selecting a whole album could never all be queued when it holds more songs than the
      // artist may play in a row (compilations included), so it is not offered then.
      selectAllAllowed: (rules) => !!rules && rules.maximumConsecutiveSongPlaysByArtist >= songs.length,
      // One artist's album: no more songs than that artist may play in a row. A compilation's
      // songs are by different artists, so it has no such limit.
      maxSelectable: (rules) => !params.isCompilation && rules && rules.maximumConsecutiveSongPlaysByArtist > 0
        ? rules.maximumConsecutiveSongPlaysByArtist : Infinity,
    });
  }

  /** The queue-rules note above a Multi-Select list, or '' when the rules are unknown. */
  function queueRulesNoteHtml(rules, extraText = '') {
    if (!rules) return '';
    const minutes = rules.minimumMinutesBetweenSongPlays;
    const maxInRow = rules.maximumConsecutiveSongPlaysByArtist;
    const parts = [];
    if (minutes > 0) {
      parts.push(`a song cannot be played again within ${minutes} minute${minutes !== 1 ? 's' : ''} of its last play`);
    }
    if (maxInRow > 0) {
      parts.push(`no more than ${maxInRow} song${maxInRow !== 1 ? 's' : ''} by the same artist can play in a row`);
    }
    if (!parts.length) return '';
    const text = parts.join(', and ');
    return `<div class="queue-order-note multi-select-rules-note">
        <span class="queue-order-note-icon">&#8505;</span>
        At this jukebox, ${text}. Songs that break ${parts.length > 1 ? 'these rules' : 'this rule'} cannot be selected.${extraText ? ` ${escHtml(extraText)}` : ''}
      </div>`;
  }

  /**
   * @param maxSelectable (rules) => the most songs that may be selected at once, or Infinity
   */
  async function renderMultiSelect({ songs, loadErrorText, loadIds, selectAllAllowed,
    maxSelectable = () => Infinity }) {
    contentPanel.innerHTML = subScreenShell(
      `Multi-Select Mode${freePlay() ? '' : `<span class="sub-title-credits" id="msCredits">${escHtml(creditsWidgetText(state.numCredits))}</span>`}`,
      '<div class="stub-placeholder">Loading…</div>', `
      <div class="playlist-bottom-bar" id="msPlayBar" hidden>
        <button class="playlist-bar-btn primary wide" id="msPlayBtn"></button>
      </div>`);
    wireBackBtn();

    let ids = [];
    let rules = null;
    try {
      [ids, , rules] = await Promise.all([
        loadIds(),
        loadCredits(null),
        // Unknown on an older jukebox: then no note is shown.
        api('/api/song-queue/queueRules').catch(() => null),
      ]);
    } catch {
      contentPanel.querySelector('.sub-content').innerHTML = `<div class="stub-placeholder">${escHtml(loadErrorText)}</div>`;
      return;
    }
    const msCredits = document.getElementById('msCredits');
    if (msCredits) msCredits.textContent = creditsWidgetText(state.numCredits);

    const selected = new Set();
    const checking = new Set();
    const eligibility = new Map(); // song index -> null (eligible) or the ineligible reason
    const showSelectAll = selectAllAllowed(rules);
    const maxSelected = maxSelectable(rules);
    const maxSelectedMessage = Number.isFinite(maxSelected)
      ? `No more than ${songCountText(maxSelected)} by the same artist can play in a row, so you can select `
        + `up to ${songCountText(maxSelected)} from this album.`
      : '';

    contentPanel.querySelector('.sub-content').innerHTML = `
      ${queueRulesNoteHtml(rules, Number.isFinite(maxSelected)
        ? `You can select up to ${songCountText(maxSelected)} from this album.` : '')}
      ${showSelectAll ? `
      <div class="multi-select-row multi-select-all" id="msSelectAll">
        <span class="ms-circle"></span>
        <span class="multi-select-all-label">Select all songs</span>
      </div>` : ''}
      <div class="playlist-song-list">
        ${songs.map((s, i) => `
          <div class="multi-select-row" data-index="${i}">
            <span class="ms-circle"></span>
            ${playlistSongInfoHtml(s)}
          </div>`).join('')}
      </div>`;

    const rows = Array.from(contentPanel.querySelectorAll('.multi-select-row[data-index]'));
    const selectAllRow = document.getElementById('msSelectAll');
    const playBar = document.getElementById('msPlayBar');
    const playBtn = document.getElementById('msPlayBtn');
    const perSong = queueAddCost(1, false);

    // How many songs the balance pays for (Select all stops there).
    function creditsCap() {
      return perSong > 0 ? Math.floor(state.numCredits / perSong) : Infinity;
    }

    // "All" means as many selectable songs as Select all would pick: every eligible song, up to
    // what the balance pays for and the screen's own limit (ineligible songs never count).
    function allSelectableSelected() {
      if (!selected.size || !songs.every((s, i) => eligibility.has(i))) return false;
      const eligibleCount = songs.filter((s, i) => eligibility.get(i) === null).length;
      return selected.size === Math.min(eligibleCount, creditsCap(), maxSelected);
    }

    function songCountText(n) {
      return `${n} song${n !== 1 ? 's' : ''}`;
    }

    function update() {
      rows.forEach((row, i) => {
        row.classList.toggle('selected', selected.has(i));
        row.classList.toggle('checking', checking.has(i));
        row.setAttribute('aria-checked', selected.has(i) ? 'true' : 'false');
      });
      if (selectAllRow) {
        selectAllRow.classList.toggle('selected', allSelectableSelected());
        selectAllRow.classList.toggle('checking', checking.size > 1);
      }

      const n = selected.size;
      const total = n * perSong;
      playBar.hidden = n === 0;
      playBtn.classList.toggle('warn', total > state.numCredits);
      playBtn.textContent = freePlay() ? `Play ${songCountText(n)}`
        : total > state.numCredits
        ? `Play ${songCountText(n)} · ${formatShortfall(total - state.numCredits)}`
        : `Play ${songCountText(n)} (${formatCredits(total)})`;
    }

    function ineligibleMessage(i) {
      return ineligibleSongMessage(songs[i].songName, eligibility.get(i));
    }

    async function checkEligibility(indices) {
      const results = await api('/api/song-queue/checkSongsEligibility', {
        method: 'POST',
        body: JSON.stringify({ songIdentifiers: indices.map(i => ids[i]), priority: 1 }),
      }) || [];
      indices.forEach((i, k) => {
        const result = results[k];
        eligibility.set(i, result ? (result.ineligibleReason || null) : 'could not be checked');
      });
    }

    async function runCheck(indices) {
      indices.forEach(i => checking.add(i));
      update();
      try {
        await checkEligibility(indices);
        return true;
      } catch {
        showAppAlert({ title: "Can't Select Songs", message: 'Could not check whether the songs can be played. Please try again.' });
        return false;
      } finally {
        indices.forEach(i => checking.delete(i));
        update();
      }
    }

    async function toggleSong(i) {
      if (checking.has(i)) return;
      if (selected.has(i)) { selected.delete(i); update(); return; }
      if (selected.size >= maxSelected) {
        showAppAlert({ title: "Can't Select Song", message: maxSelectedMessage });
        return;
      }
      if (!eligibility.has(i) && !(await runCheck([i]))) return;
      if (eligibility.get(i) !== null) {
        showAppAlert({ title: "Can't Select Song", message: ineligibleMessage(i) });
        return;
      }
      selected.add(i);
      update();
    }

    // Selects the first songs, in list order, that can be played, as many as the balance pays
    // for (and no more than the screen's own limit).
    async function toggleAll() {
      if (checking.size) return;
      if (allSelectableSelected()) { selected.clear(); update(); return; }
      const cap = Math.min(creditsCap(), maxSelected);
      if (cap <= 0) {
        const addFunds = await showAppConfirm({
          title: 'Not Enough Credits',
          message: `Playing a song costs ${formatCredits(perSong, 'Credits')}, but your balance is ${formatCredits(state.numCredits, 'Credits')}.`,
          confirmLabel: 'Add Funds',
        });
        if (addFunds) renderMain('addfunds');
        return;
      }
      const unchecked = songs.map((s, i) => i).filter(i => !eligibility.has(i));
      if (unchecked.length && !(await runCheck(unchecked))) return;
      const skipped = [];
      let eligibleCount = 0;
      selected.clear();
      songs.forEach((s, i) => {
        if (eligibility.get(i) !== null) { skipped.push(i); return; }
        eligibleCount++;
        if (selected.size < cap) selected.add(i);
      });
      update();

      const notes = [];
      if (selected.size < eligibleCount) {
        notes.push(selected.size === creditsCap()
          ? `Your balance of ${formatCredits(state.numCredits, 'Credits')} pays for ${songCountText(selected.size)}, `
            + `so the first ${songCountText(selected.size)} that can be played ${selected.size !== 1 ? 'were' : 'was'} selected.`
          : maxSelectedMessage);
      }
      if (skipped.length) {
        notes.push(`${songCountText(skipped.length)} couldn't be selected:\n\n${skipped.map(ineligibleMessage).join('\n\n')}`);
      }
      if (notes.length) {
        showAppAlert({
          title: `${songCountText(selected.size)} selected`,
          message: notes.join('\n\n'),
        });
      }
    }

    rows.forEach((row, i) => {
      row.setAttribute('role', 'checkbox');
      row.addEventListener('click', () => toggleSong(i));
    });
    if (selectAllRow) {
      selectAllRow.setAttribute('role', 'checkbox');
      selectAllRow.addEventListener('click', toggleAll);
    }

    playBtn.addEventListener('click', async () => {
      const n = selected.size;
      if (!n) return;
      const total = n * perSong;
      if (total > state.numCredits) {
        const addFunds = await showAppConfirm({
          title: 'Not Enough Credits',
          message: `Playing ${songCountText(n)} costs ${formatCredits(total, 'Credits')}, but your balance is ${formatCredits(state.numCredits, 'Credits')}.`,
          confirmLabel: 'Add Funds',
        });
        if (addFunds) renderMain('addfunds');
        return;
      }
      if (!(await confirmSpend({
        title: 'Play Songs',
        message: `Play ${songCountText(n)} for ${formatCredits(total, 'Credits')}?`,
        confirmLabel: 'Play',
      }))) {
        return;
      }

      playBtn.disabled = true;
      playBtn.textContent = 'Queueing…';
      try {
        const chosen = [...selected].sort((a, b) => a - b).map(i => ids[i]);
        const queued = await geoApi('/api/song-queue/addMultipleSongs', {
          method: 'POST',
          body: JSON.stringify({ songIdentifiers: chosen, priority: 1 }),
        }) || [];
        await loadCredits(null);
        const skipped = n - queued.length;
        await showSpendResult({
          title: queued.length ? 'Songs Queued' : 'No Songs Queued',
          message: `Queued ${queued.length} of ${songCountText(n)} for ${formatCredits(queued.length * perSong, 'Credits')}.`
            + (skipped ? `\n\n${songCountText(skipped)} ${skipped !== 1 ? 'were' : 'was'} skipped because ${skipped !== 1 ? 'they' : 'it'} could no longer be played.` : ''),
        });
        goBack();
      } catch (err) {
        playBtn.disabled = false;
        update();
        showAppAlert({ title: 'Could Not Play Songs', message: queueErrorMessage(err, 'Could not queue the songs: ') });
      }
    });

    update();
  }

  // ── Location header + picker sheet ─────────────────────────────────────

  function locationLogoSrc(location) {
    return location && location.logoName
      ? `${API_BASE}/images/${location.logoName}` : `${API_BASE}/images/JukeANatorLogoOutlined.png`;
  }

  function locationButtonInnerHtml() {
    const loc = state.currentLocation;
    const name = loc ? loc.name : 'Select Location';
    const arrow = locationPickable() ? '<span class="location-arrow">&#8964;</span>' : '';
    return `
      <img class="location-logo" src="${locationLogoSrc(loc)}" alt=""
        onerror="this.src='${API_BASE}/images/JukeANatorLogoOutlined.png'">
      <span class="location-name">${escHtml(name)}</span>
      ${arrow}`;
  }

  async function selectLocation(loc) {
    state.currentLocation = loc;
    state.locationId = loc.locationId;
    rememberSelectedLocation();
    // Credits, recent plays and playlists are per location: drop the previous location's.
    state.numCredits = 0;
    state.recentPlays = [];
    state.myPlaylists = [];
    state.favoriteSongIds = new Set();
    subscribeToLocation();
    await Promise.all([loadPricingConfig(), loadGeoFenceStatus()]);
    renderMain(state.currentMainTab);
  }

  /**
   * Reloads the master's location picker list after signing in or out: a private location is
   * listed only for the accounts allowed to use it (location.private-locations on master). If the
   * current location is no longer listed, falls back to defaultLocation() (possibly none). Does
   * not render; the caller renders next. No-op on standalone/slave, where /api/locations is
   * always empty.
   */
  async function refreshLocations() {
    let locations;
    try {
      locations = await api('/api/locations') || [];
    } catch {
      return;
    }
    if (!locations.length && !state.locations.length) return; // standalone/slave: nothing to pick
    state.locations = locations;
    const current = state.currentLocation;
    const stillListed = current && locations.some(l => l.locationId === current.locationId);
    if (!stillListed) {
      const next = defaultLocation(locations);
      state.currentLocation = next;
      state.locationId = next ? next.locationId : null;
      rememberSelectedLocation();
      subscribeToLocation(); // drops the old location's topics; subscribes to next, if any
      await Promise.all([loadPricingConfig(), loadGeoFenceStatus()]);
    }
  }

  /**
   * The master location picked without asking the patron: only when there is exactly one public
   * location and it is online. Private locations (listed only for the accounts allowed to use them)
   * are never picked and do not count. Otherwise none, and the patron chooses from the picker.
   */
  function defaultLocation(locations) {
    // The location the patron last selected, if it is still listed.
    const saved = Number(localStorage.getItem(SELECTED_LOCATION_KEY));
    const remembered = locations.find(l => l.locationId === saved);
    if (remembered) return remembered;
    const publicLocations = locations.filter(l => !l.privateLocation);
    return publicLocations.length === 1 && publicLocations[0].online ? publicLocations[0] : null;
  }

  function rememberSelectedLocation() {
    if (state.locationId != null) localStorage.setItem(SELECTED_LOCATION_KEY, String(state.locationId));
    else localStorage.removeItem(SELECTED_LOCATION_KEY);
  }

  /** The picker opens when there is a choice to make, or when no location is selected yet. */
  function locationPickable() {
    return state.locations.length > 1 || (!state.currentLocation && state.locations.length > 0);
  }

  /** Home screen on master before a location is chosen: a prompt to open the picker. */
  function renderChooseLocationPrompt(container) {
    if (!container) return;
    const anyOnline = state.locations.some(l => l.online);
    container.innerHTML = `
      <section class="home-section">
        <div class="home-section-header">
          <span class="home-section-title">Choose a location</span>
        </div>
        <div class="home-section-body">
          <p>${anyOnline
            ? 'Pick the jukebox you are at to browse its music and queue songs.'
            : 'No jukebox is online right now. You can still pick a location to browse its music.'}</p>
          <button class="form-btn save" id="chooseLocationBtn">Select Location</button>
        </div>
      </section>`;
    document.getElementById('chooseLocationBtn')
      .addEventListener('click', () => showLocationPickerSheet());
  }

  function showLocationPickerSheet() {
    const existing = document.getElementById('locationPickerOverlay');
    if (existing) existing.remove();

    const listHtml = state.locations.map((loc, i) => `
      <div class="select-playlist-row" data-index="${i}">
        <div class="select-playlist-thumb">
          <img src="${locationLogoSrc(loc)}" alt="" onerror="this.src='${API_BASE}/images/JukeANatorLogoOutlined.png'"
            style="width:100%;height:100%;object-fit:contain;">
        </div>
        <div class="select-playlist-name">${escHtml(loc.name)}${loc.online === false
          ? ' <span class="location-offline-badge">offline</span>' : ''}</div>
      </div>`).join('');

    const overlay = document.createElement('div');
    overlay.id = 'locationPickerOverlay';
    overlay.className = 'song-popup-overlay';
    overlay.innerHTML = `
      <div class="song-popup select-playlist-sheet" id="locationPickerSheet">
        <div class="song-popup-handle"></div>
        <button type="button" class="song-popup-close" aria-label="Close">&times;</button>
        <div class="select-playlist-title">Select a Location</div>
        ${listHtml}
      </div>`;

    document.getElementById('app-shell').appendChild(overlay);
    requestAnimationFrame(() => requestAnimationFrame(() => overlay.classList.add('song-popup-visible')));

    overlay.addEventListener('click', (e) => {
      if (e.target === overlay) dismissLocationPickerSheet();
    });
    overlay.querySelector('.song-popup-handle').addEventListener('click', dismissLocationPickerSheet);
    overlay.querySelector('.song-popup-close').addEventListener('click', dismissLocationPickerSheet);
    enableSheetSwipeDismiss(overlay.querySelector('.song-popup'), dismissLocationPickerSheet);

    state.locations.forEach((loc, i) => {
      overlay.querySelectorAll('.select-playlist-row')[i]?.addEventListener('click', () => {
        dismissLocationPickerSheet();
        selectLocation(loc);
      });
    });
  }

  function dismissLocationPickerSheet() {
    const overlay = document.getElementById('locationPickerOverlay');
    if (!overlay) return;
    overlay.classList.remove('song-popup-visible');
    setTimeout(() => overlay.remove(), 300);
  }

  function showSelectPlaylistSheet(song) {
    const existing = document.getElementById('selectPlaylistOverlay');
    if (existing) existing.remove();

    const nonFavoritePlaylists = (state.myPlaylists || []).filter(
      p => p.name !== 'My Favorites'
    );

    const listHtml = nonFavoritePlaylists.map((p, i) => `
      <div class="select-playlist-row" data-index="${i}">
        ${playlistCoverArtHtml(p, 'select-playlist-thumb')}
        <div class="select-playlist-name">${escHtml(p.name)}</div>
      </div>`).join('');

    const overlay = document.createElement('div');
    overlay.id = 'selectPlaylistOverlay';
    overlay.className = 'song-popup-overlay';
    overlay.innerHTML = `
      <div class="song-popup select-playlist-sheet" id="selectPlaylistSheet">
        <div class="song-popup-handle"></div>
        <button type="button" class="song-popup-close" aria-label="Close">&times;</button>
        <div class="select-playlist-title">Select a playlist</div>
        ${listHtml}
        <div class="select-playlist-row create-playlist-row" id="selectPlaylistCreate">
          <div class="select-playlist-thumb select-playlist-create-icon">+</div>
          <div class="select-playlist-name">Create New Playlist</div>
        </div>
      </div>`;

    document.getElementById('app-shell').appendChild(overlay);
    requestAnimationFrame(() => requestAnimationFrame(() => overlay.classList.add('song-popup-visible')));

    overlay.addEventListener('click', (e) => {
      if (e.target === overlay) dismissSelectPlaylistSheet();
    });
    overlay.querySelector('.song-popup-handle').addEventListener('click', dismissSelectPlaylistSheet);
    overlay.querySelector('.song-popup-close').addEventListener('click', dismissSelectPlaylistSheet);
    enableSheetSwipeDismiss(overlay.querySelector('.song-popup'), dismissSelectPlaylistSheet);

    nonFavoritePlaylists.forEach((p, i) => {
      overlay.querySelectorAll('.select-playlist-row:not(.create-playlist-row)')[i]
        ?.addEventListener('click', async () => {
          dismissSelectPlaylistSheet();
          try {
            await api(`/api/users/playlists/${encodeURIComponent(p.name)}/songs`, {
              method: 'POST',
              body: JSON.stringify({ locationId: state.locationId, albumId: song.albumId, songId: song.songId }),
            });
            await refreshPlaylistsState();
          } catch (err) {
            showAppAlert({ title: 'Add to Playlist', message: 'Could not add the song to the playlist: ' + (err.message || err) });
          }
        });
    });

    document.getElementById('selectPlaylistCreate').addEventListener('click', () => {
      dismissSelectPlaylistSheet();
      showCreatePlaylistDialog({ onCreated: async (name) => {
        try {
          await api(`/api/users/playlists/${encodeURIComponent(name)}/songs`, {
            method: 'POST',
            body: JSON.stringify({ locationId: state.locationId, albumId: song.albumId, songId: song.songId }),
          });
          await refreshPlaylistsState();
        } catch { /* ignore */ }
      }});
    });
  }

  function dismissSelectPlaylistSheet() {
    const overlay = document.getElementById('selectPlaylistOverlay');
    if (!overlay) return;
    overlay.classList.remove('song-popup-visible');
    setTimeout(() => overlay.remove(), 300);
  }

  // ── Add Funds: Select Payment Method sheet ──────────────────────────────
  // Uses Braintree's modular braintree-web client SDK (Hosted Fields + PayPal Checkout +
  // Venmo + Google Pay + Apple Pay), NOT the deprecated Drop-in widget -- each method is its
  // own component, feature-detected and hidden when unsupported in this browser/device.

  // Apple Pay requires an Apple Developer account (paid) plus a merchant domain-association
  // file hosted on this server -- neither is set up yet, so this stays off regardless of
  // browser support until that's done. Flip to true once both are in place.
  const APPLE_PAY_ENABLED = false;

  let _hostedFieldsInstance = null;

  function loadScriptOnce(src, attrs = {}) {
    return new Promise((resolve, reject) => {
      if (document.querySelector(`script[data-src="${src}"]`)) { resolve(); return; }
      const script = document.createElement('script');
      script.src = src;
      script.dataset.src = src;
      Object.entries(attrs).forEach(([k, v]) => script.setAttribute(k, v));
      script.onload = () => resolve();
      script.onerror = () => reject(new Error(`Failed to load ${src}`));
      document.head.appendChild(script);
    });
  }

  function paymentMethodRowHtml(id, label) {
    return `
      <div class="payment-method-row" id="${id}" hidden>
        <div class="payment-method-row-label">${label}</div>
        <div class="pmr-mount" id="${id}Mount"></div>
      </div>`;
  }

  // Card brands shown under the card number; the one being typed lights up (Hosted Fields'
  // cardTypeChange). Plain text marks, not the networks' logos.
  const CARD_BRANDS = [
    { type: 'visa', label: 'VISA' },
    { type: 'master-card', label: 'Mastercard' },
    { type: 'american-express', label: 'AMEX' },
    { type: 'discover', label: 'Discover' },
  ];

  const CARD_ICON_SVG = '<svg viewBox="0 0 24 24" aria-hidden="true" focusable="false" fill="none" '
    + 'stroke="currentColor" stroke-width="1.7" stroke-linejoin="round"><rect x="2.5" y="5" '
    + 'width="19" height="14" rx="2.5"/><path d="M2.5 9.5h19" stroke-width="2.6"/>'
    + '<path d="M6 15h4" stroke-linecap="round"/></svg>';

  /** Short display name of a stored card's brand, e.g. "Visa", from Braintree's card type. */
  function storedCardBrand(details) {
    const type = (details && details.cardType) || 'Card';
    return type === 'MasterCard' ? 'Mastercard' : type === 'American Express' ? 'Amex' : type;
  }

  function storedMethodLabel(method) {
    const d = method.details || {};
    if (method.type === 'CreditCard') return `${storedCardBrand(d)} •••• ${escHtml(d.lastFour || '')}`;
    if (method.type === 'PayPalAccount') return `PayPal ${escHtml(d.email || '')}`.trim();
    if (method.type === 'VenmoAccount') return `Venmo ${escHtml(d.username || '')}`.trim();
    return escHtml(method.type || 'Payment method');
  }

  function storedMethodExpiry(method) {
    const d = method.details || {};
    if (method.type !== 'CreditCard' || !d.expirationMonth || !d.expirationYear) return '';
    return `${d.expirationMonth}/${String(d.expirationYear).slice(-2)}`;
  }

  /**
   * The Payment Methods sheet: the patron's stored cards first (pay with one tap and a
   * confirmation, or remove one), then the other ways to pay -- Cards (the full card form, which
   * can store the card), PayPal, Venmo, Google Pay and Apple Pay where this device supports them.
   */
  async function showPaymentMethodSheet(pkg, onSuccess) {
    const existing = document.getElementById('paymentMethodOverlay');
    if (existing) existing.remove();
    _hostedFieldsInstance = null;

    const price = `$${Number(pkg.priceUsd).toFixed(2)}`;
    const credits = Number(pkg.credits) + Number(pkg.bonusCredits || 0);
    const locationName = state.currentLocation?.name || 'this location';

    const overlay = document.createElement('div');
    overlay.id = 'paymentMethodOverlay';
    overlay.className = 'song-popup-overlay';
    overlay.innerHTML = `
      <div class="song-popup payment-method-sheet" id="paymentMethodSheet" role="dialog" aria-label="Payment methods">
        <div id="pmListView">
          <div class="pm-header">
            <button type="button" class="pm-header-btn" id="pmCloseBtn" aria-label="Close">&#10005;</button>
            <div class="pm-header-title">Payment Methods</div>
          </div>
          <div class="pm-summary">${price} for ${credits} credits at ${escHtml(locationName)}</div>
          <div id="paymentMethodStatus" class="pm-status">Loading payment options…</div>
          <div id="pmStoredSection" hidden>
            <div class="pm-section-label">Stored</div>
            <div id="pmStoredList"></div>
          </div>
          <div id="paymentMethodList" hidden>
            <div class="pm-section-label">Others</div>
            <button type="button" class="pm-row" id="pmCardRow">
              <span class="pm-row-icon">${CARD_ICON_SVG}</span>
              <span class="pm-row-text"><span class="pm-row-title">Cards</span>
                <span class="pm-row-sub">Credit or debit card</span></span>
              <span class="pm-row-chevron" aria-hidden="true">&#8250;</span>
            </button>
            ${paymentMethodRowHtml('pmPayPal', 'PayPal')}
            ${paymentMethodRowHtml('pmVenmo', 'Venmo')}
            ${paymentMethodRowHtml('pmGooglePay', 'Google Pay')}
            ${paymentMethodRowHtml('pmApplePay', 'Apple Pay')}
          </div>
        </div>

        <div id="pmCardView" hidden>
          <div class="pm-header">
            <button type="button" class="pm-header-btn" id="pmCardBackBtn" aria-label="Back">&#8592;</button>
            <div class="pm-header-title">Cards</div>
          </div>
          <div class="pm-card-form">
            <label class="pm-field-label" for="cardNumber">Card number</label>
            <div class="card-field" id="cardNumber"></div>
            <div class="pm-card-brands" id="pmCardBrands">
              ${CARD_BRANDS.map((b) => `<span class="pm-card-brand" data-type="${b.type}">${b.label}</span>`).join('')}
            </div>
            <div class="card-field-row">
              <div class="card-field-col">
                <label class="pm-field-label" for="cardExpiry">Expiry date</label>
                <div class="card-field" id="cardExpiry"></div>
              </div>
              <div class="card-field-col">
                <label class="pm-field-label" for="cardCvv">Security code</label>
                <div class="card-field" id="cardCvv"></div>
              </div>
            </div>
            <label class="pm-field-label" for="cardName">Name on card</label>
            <div class="card-field" id="cardName"></div>
            <label class="pm-field-label" for="cardPostalCode">Postal code</label>
            <div class="card-field" id="cardPostalCode"></div>
            <label class="pm-save-card">
              <input type="checkbox" id="pmSaveCard" checked>
              <span>Save this card for my next purchase</span>
            </label>
            <div class="pm-card-error" id="pmCardError" hidden></div>
            <button type="button" class="pm-pay-btn" id="payNowBtn" disabled>Pay ${price}</button>
          </div>
        </div>
      </div>`;

    document.getElementById('app-shell').appendChild(overlay);
    requestAnimationFrame(() => requestAnimationFrame(() => overlay.classList.add('song-popup-visible')));
    overlay.addEventListener('click', (e) => { if (e.target === overlay) dismissPaymentMethodSheet(); });
    document.getElementById('pmCloseBtn').addEventListener('click', dismissPaymentMethodSheet);

    let paying = false;
    // One key per sheet-open, reused across every retry of this same purchase attempt (e.g. the
    // patron tapping Pay again after a timeout) so the server can recognize a retry and avoid
    // charging twice; a fresh sheet-open gets a fresh key.
    const idempotencyKey = crypto.randomUUID();
    async function submitPayment(nonce, saveCard = false) {
      if (paying) return;
      paying = true;
      const payBtn = document.getElementById('payNowBtn');
      if (payBtn) { payBtn.disabled = true; payBtn.textContent = 'Processing…'; }
      try {
        const response = await api('/api/users/add-funds', {
          method: 'POST',
          headers: { 'Idempotency-Key': idempotencyKey },
          // The credits are bought for, and usable only at, the selected location.
          body: JSON.stringify({
            locationId: state.locationId, packageId: pkg.id, paymentMethodNonce: nonce, saveCard,
          }),
        });
        dismissPaymentMethodSheet();
        onSuccess(response);
      } catch (err) {
        if (payBtn) { payBtn.disabled = false; payBtn.textContent = `Pay ${price}`; }
        showAppAlert({ title: 'Payment Failed', message: 'Payment failed: ' + (err.message || err) });
      } finally {
        paying = false;
      }
    }

    function showView(view) {
      document.getElementById('pmListView').hidden = view !== 'list';
      document.getElementById('pmCardView').hidden = view !== 'card';
      document.getElementById('paymentMethodSheet').scrollTop = 0;
    }

    let client;
    try {
      const { clientToken } = await api('/api/users/payment/client-token');
      client = await braintree.client.create({ authorization: clientToken });
      document.getElementById('paymentMethodStatus').hidden = true;
      document.getElementById('paymentMethodList').hidden = false;

      document.getElementById('pmCardRow').addEventListener('click', async () => {
        showView('card');
        if (!_hostedFieldsInstance) await initCardForm(client, submitPayment);
      });
      document.getElementById('pmCardBackBtn').addEventListener('click', () => showView('list'));

      await Promise.all([
        initStoredCards(client, pkg, price, credits, locationName, submitPayment),
        initPayPal(client, clientToken, pkg, submitPayment),
        initVenmo(client, submitPayment),
        initGooglePay(client, pkg, submitPayment),
        initApplePay(client, pkg, submitPayment),
      ]);
    } catch (err) {
      const status = document.getElementById('paymentMethodStatus');
      if (status) status.textContent = 'Could not load payment options.';
    }
  }

  /** Lists the patron's stored cards; tapping one pays with it after a confirmation. */
  async function initStoredCards(client, pkg, price, credits, locationName, submitPayment) {
    if (!braintree.vaultManager) return;
    let vaultManager;
    try {
      vaultManager = await braintree.vaultManager.create({ client });
    } catch {
      return; // no stored cards for this token
    }

    async function render() {
      const section = document.getElementById('pmStoredSection');
      const list = document.getElementById('pmStoredList');
      if (!section || !list) return;
      let methods = [];
      try {
        methods = await vaultManager.fetchPaymentMethods({ defaultFirst: true });
      } catch {
        methods = [];
      }
      section.hidden = methods.length === 0;
      list.innerHTML = methods.map((m, i) => `
        <div class="pm-stored-row">
          <button type="button" class="pm-row pm-stored-pay" data-index="${i}">
            <span class="pm-row-icon pm-brand-chip">${escHtml(m.type === 'CreditCard'
              ? storedCardBrand(m.details) : (m.type || '').replace('Account', ''))}</span>
            <span class="pm-row-text"><span class="pm-row-title">${storedMethodLabel(m)}</span>
              ${storedMethodExpiry(m) ? `<span class="pm-row-sub">Expires ${storedMethodExpiry(m)}</span>` : ''}</span>
          </button>
          <button type="button" class="pm-stored-remove" data-index="${i}"
                  aria-label="Remove ${storedMethodLabel(m)}" title="Remove">&#10005;</button>
        </div>`).join('');

      list.querySelectorAll('.pm-stored-pay').forEach((btn) => btn.addEventListener('click', async () => {
        const method = methods[Number(btn.dataset.index)];
        const ok = await showAppConfirm({
          title: 'Confirm Purchase',
          message: `Pay ${price} with ${storedMethodLabel(method)} for ${credits} credits at ${locationName}?`,
          confirmLabel: `Pay ${price}`,
        });
        if (ok) submitPayment(method.nonce, false);
      }));
      list.querySelectorAll('.pm-stored-remove').forEach((btn) => btn.addEventListener('click', async () => {
        const method = methods[Number(btn.dataset.index)];
        const ok = await showAppConfirm({
          title: 'Remove Card',
          message: `Remove ${storedMethodLabel(method)} from your stored payment methods?`,
          confirmLabel: 'Remove',
        });
        if (!ok) return;
        try {
          await vaultManager.deletePaymentMethod(method.nonce);
        } catch {
          showAppAlert({ title: 'Remove Card', message: 'The card could not be removed. Please try again.' });
        }
        render();
      }));
    }

    await render();
  }

  /** The full card form: number (with the brand lit up), expiry, security code, name, postal code. */
  async function initCardForm(client, submitPayment) {
    const payBtn = document.getElementById('payNowBtn');
    const errorBox = document.getElementById('pmCardError');
    const showError = (message) => { errorBox.textContent = message; errorBox.hidden = !message; };
    try {
      _hostedFieldsInstance = await braintree.hostedFields.create({
        client,
        styles: {
          // 16px keeps iOS from zooming the page when a field is focused.
          input: { color: '#1a1d22', 'font-size': '16px', 'font-family': 'system-ui, sans-serif' },
          '::placeholder': { color: '#9aa1ab' },
          '.invalid': { color: '#c62828' },
        },
        fields: {
          number: { selector: '#cardNumber', placeholder: '1234 1234 1234 1234' },
          expirationDate: { selector: '#cardExpiry', placeholder: 'MM / YY' },
          cvv: { selector: '#cardCvv', placeholder: 'CVC' },
          cardholderName: { selector: '#cardName', placeholder: 'Full name' },
          postalCode: { selector: '#cardPostalCode', placeholder: 'ZIP / Postal code' },
        },
      });
    } catch (err) {
      showError('Card entry could not be loaded. Please try again.');
      return;
    }
    payBtn.disabled = false;

    _hostedFieldsInstance.on('cardTypeChange', (event) => {
      const type = event.cards && event.cards.length === 1 ? event.cards[0].type : null;
      document.querySelectorAll('#pmCardBrands .pm-card-brand').forEach((chip) => {
        chip.classList.toggle('active', chip.dataset.type === type);
        chip.classList.toggle('dimmed', !!type && chip.dataset.type !== type);
      });
    });
    _hostedFieldsInstance.on('validityChange', () => showError(''));

    payBtn.addEventListener('click', async () => {
      showError('');
      payBtn.disabled = true;
      try {
        const { nonce } = await _hostedFieldsInstance.tokenize();
        await submitPayment(nonce, document.getElementById('pmSaveCard').checked);
      } catch (err) {
        payBtn.disabled = false;
        showError(cardTokenizeErrorMessage(err));
      }
    });
  }

  const CARD_FIELD_NAMES = {
    number: 'card number',
    expirationDate: 'expiry date',
    cvv: 'security code',
    cardholderName: 'name on card',
    postalCode: 'postal code',
  };

  /**
   * What to tell the patron when Braintree refuses to tokenize the card: which fields are wrong, or
   * Braintree's own reason (a network problem, or the card refused by the gateway's checks).
   */
  function cardTokenizeErrorMessage(err) {
    const code = err && err.code;
    if (code === 'HOSTED_FIELDS_FIELDS_EMPTY') return 'Please enter your card details.';
    if (code === 'HOSTED_FIELDS_FIELDS_INVALID') {
      const keys = (err.details && err.details.invalidFieldKeys) || [];
      const names = keys.map((k) => CARD_FIELD_NAMES[k] || k);
      return names.length
        ? `Please check the ${names.join(', ')}.`
        : 'Please check the card details highlighted in red.';
    }
    if (code === 'HOSTED_FIELDS_TOKENIZATION_NETWORK_ERROR') {
      return 'The card could not be checked because of a network problem. Please try again.';
    }
    if (code === 'HOSTED_FIELDS_TOKENIZATION_CVV_VERIFICATION_FAILED') {
      return 'The security code did not match the card. Please check it.';
    }
    // Anything else: show Braintree's own reason, so it can be acted on.
    const original = err && err.details && err.details.originalError;
    const reason = (original && (original.message
        || (original.details && original.details.originalError && original.details.originalError.message)))
      || (err && err.message) || 'unknown error';
    return `The card could not be used: ${reason}${code ? ` (${code})` : ''}`;
  }

  function dismissPaymentMethodSheet() {
    const overlay = document.getElementById('paymentMethodOverlay');
    if (!overlay) return;
    if (_hostedFieldsInstance) {
      _hostedFieldsInstance.teardown().catch(() => {});
      _hostedFieldsInstance = null;
    }
    overlay.classList.remove('song-popup-visible');
    setTimeout(() => overlay.remove(), 300);
  }

  async function initPayPal(client, clientToken, pkg, submitPayment) {
    const row = document.getElementById('pmPayPal');
    try {
      const paypalCheckoutInstance = await braintree.paypalCheckout.create({ client });
      await loadScriptOnce(
        'https://www.paypal.com/sdk/js?client-id=sb&currency=USD&intent=capture&commit=true',
        { 'data-client-token': clientToken });
      if (!window.paypal) { row.hidden = true; return; }
      row.hidden = false;
      paypal.Buttons({
        fundingSource: paypal.FUNDING.PAYPAL,
        style: { layout: 'horizontal', height: 40, tagline: false },
        createOrder: () => paypalCheckoutInstance.createPayment({
          flow: 'checkout',
          amount: Number(pkg.priceUsd).toFixed(2),
          currency: 'USD',
          intent: 'capture',
        }),
        onApprove: (data) => paypalCheckoutInstance.tokenizePayment(data)
          .then((payload) => submitPayment(payload.nonce)),
        onError: () => { row.hidden = true; },
      }).render(row.querySelector('.pmr-mount'));
    } catch (err) {
      row.hidden = true;
    }
  }

  async function initVenmo(client, submitPayment) {
    const row = document.getElementById('pmVenmo');
    try {
      const venmo = await braintree.venmo.create({ client, allowNewBrowserTab: false });
      if (!venmo.isBrowserSupported()) { row.hidden = true; return; }
      row.hidden = false;
      row.querySelector('.pmr-mount').innerHTML =
        '<button type="button" class="payment-method-row-btn">Pay with Venmo</button>';
      row.querySelector('.payment-method-row-btn').addEventListener('click', async () => {
        try {
          const { nonce } = await venmo.tokenize();
          submitPayment(nonce);
        } catch (err) { /* user cancelled or Venmo app unavailable */ }
      });
    } catch (err) {
      row.hidden = true;
    }
  }

  async function initGooglePay(client, pkg, submitPayment) {
    const row = document.getElementById('pmGooglePay');
    if (!window.google || !google.payments) { row.hidden = true; return; }
    try {
      const googlePayment = await braintree.googlePayment.create({ client, googlePayVersion: 2 });
      const paymentsClient = new google.payments.api.PaymentsClient({ environment: 'TEST' });
      const baseRequest = googlePayment.createPaymentDataRequest();
      const isReady = await paymentsClient.isReadyToPay({
        apiVersion: 2, apiVersionMinor: 0, allowedPaymentMethods: baseRequest.allowedPaymentMethods,
      });
      if (!isReady.result) { row.hidden = true; return; }
      row.hidden = false;
      row.querySelector('.pmr-mount').innerHTML =
        '<button type="button" class="payment-method-row-btn">Pay with Google Pay</button>';
      row.querySelector('.payment-method-row-btn').addEventListener('click', async () => {
        try {
          const paymentDataRequest = googlePayment.createPaymentDataRequest({
            transactionInfo: {
              currencyCode: 'USD',
              totalPriceStatus: 'FINAL',
              totalPrice: Number(pkg.priceUsd).toFixed(2),
            },
          });
          const paymentData = await paymentsClient.loadPaymentData(paymentDataRequest);
          const result = await googlePayment.parseResponse(paymentData);
          submitPayment(result.nonce);
        } catch (err) { /* user cancelled */ }
      });
    } catch (err) {
      row.hidden = true;
    }
  }

  async function initApplePay(client, pkg, submitPayment) {
    const row = document.getElementById('pmApplePay');
    if (!APPLE_PAY_ENABLED) { row.hidden = true; return; }
    if (!window.ApplePaySession || !ApplePaySession.canMakePayments()) { row.hidden = true; return; }
    try {
      const applePay = await braintree.applePay.create({ client });
      row.hidden = false;
      row.querySelector('.pmr-mount').innerHTML =
        '<button type="button" class="payment-method-row-btn">Pay with Apple Pay</button>';
      row.querySelector('.payment-method-row-btn').addEventListener('click', () => {
        const paymentRequest = applePay.createPaymentRequest({
          total: { label: 'JukeANator', amount: Number(pkg.priceUsd).toFixed(2) },
        });
        const session = new ApplePaySession(3, paymentRequest);
        session.onvalidatemerchant = (event) => {
          applePay.performValidation({ validationURL: event.validationURL, displayName: 'JukeANator' })
            .then((merchantSession) => session.completeMerchantValidation(merchantSession))
            .catch(() => session.abort());
        };
        session.onpaymentauthorized = (event) => {
          applePay.tokenize({ token: event.payment.token })
            .then((payload) => {
              session.completePayment(ApplePaySession.STATUS_SUCCESS);
              submitPayment(payload.nonce);
            })
            .catch(() => session.completePayment(ApplePaySession.STATUS_FAILURE));
        };
        session.begin();
      });
    } catch (err) {
      row.hidden = true;
    }
  }

  // ── Add Funds: Transaction Successful screen ────────────────────────────
  function renderTransactionSuccess(response) {
    state.numCredits = response.numCredits;

    contentPanel.innerHTML = `
      <div class="tx-success-screen">
        <div class="tx-success-icon">&#10003;</div>
        <div class="tx-success-title">Transaction Successful!</div>
        <div class="tx-success-row">
          <span>Credits Added</span>
          <span>${response.creditsAdded}${response.bonusCreditsAdded ? ` + ${response.bonusCreditsAdded} bonus` : ''}</span>
        </div>
        <div class="tx-success-row">
          <span>Payment Method</span>
          <span>${escHtml(response.paymentSource || '')}</span>
        </div>
        <div class="tx-success-row">
          <span>New Balance</span>
          <span>${escHtml(creditsWidgetText(response.numCredits))}</span>
        </div>
        <div class="tx-success-row tx-success-row--muted">
          <span>Transaction ID</span>
          <span>${escHtml(response.transactionId || '')}</span>
        </div>
        <button class="add-funds-action-btn" id="txSuccessReturnBtn">Return to Music Selection</button>
      </div>`;

    document.getElementById('txSuccessReturnBtn').addEventListener('click', () => renderMain('music'));
  }

  // ── Themed dialogs (in place of the browser's alert/confirm/prompt) ─────

  /** Opens a centered dialog box over the app; tapping the backdrop or pressing Escape calls onDismiss. */
  function openAppDialog(innerHtml, onDismiss) {
    const dialog = document.createElement('div');
    dialog.className = 'app-dialog-backdrop';
    dialog.innerHTML = `<div class="app-dialog-box" role="dialog" aria-modal="true">${innerHtml}</div>`;
    document.getElementById('app-shell').appendChild(dialog);
    dialog.addEventListener('click', (e) => { if (e.target === dialog) onDismiss(); });
    dialog.addEventListener('keydown', (e) => { if (e.key === 'Escape') onDismiss(); });
    return dialog;
  }

  function appDialogHeadHtml(title, message) {
    return (title ? `<div class="app-dialog-title">${escHtml(title)}</div>` : '')
      + (message ? `<div class="app-dialog-message">${escHtml(message)}</div>` : '');
  }

  /** Resolves once the user dismisses the dialog. */
  function showAppAlert({ title = '', message = '', okLabel = 'OK' } = {}) {
    return new Promise(resolve => {
      const close = () => { dialog.remove(); resolve(); };
      const dialog = openAppDialog(`
        ${appDialogHeadHtml(title, message)}
        <div class="app-dialog-actions">
          <button class="app-dialog-btn primary">${escHtml(okLabel)}</button>
        </div>`, close);
      const okBtn = dialog.querySelector('.app-dialog-btn.primary');
      okBtn.addEventListener('click', close);
      okBtn.focus();
    });
  }

  /** Resolves to true when the user confirms, false otherwise. */
  function showAppConfirm({ title = '', message = '', confirmLabel = 'OK', cancelLabel = 'Cancel' } = {}) {
    return new Promise(resolve => {
      const close = (result) => { dialog.remove(); resolve(result); };
      const dialog = openAppDialog(`
        ${appDialogHeadHtml(title, message)}
        <div class="app-dialog-actions">
          <button class="app-dialog-btn cancel">${escHtml(cancelLabel)}</button>
          <button class="app-dialog-btn primary">${escHtml(confirmLabel)}</button>
        </div>`, () => close(false));
      dialog.querySelector('.app-dialog-btn.cancel').addEventListener('click', () => close(false));
      const confirmBtn = dialog.querySelector('.app-dialog-btn.primary');
      confirmBtn.addEventListener('click', () => close(true));
      confirmBtn.focus();
    });
  }

  /**
   * Asks for a single line of text. onSave(value) runs while the dialog stays open; it resolves to
   * null on success or to an error message, which is shown inline so the user can try again.
   * Resolves to the saved value, or null when cancelled.
   */
  function showAppPrompt({ title = '', placeholder = '', value = '', saveLabel = 'Save',
                           cancelLabel = 'Cancel', maxLength = 64, inputType = 'text', trim = true,
                           onSave = async () => null } = {}) {
    return new Promise(resolve => {
      const close = (result) => { dialog.remove(); resolve(result); };
      const dialog = openAppDialog(`
        ${appDialogHeadHtml(title, '')}
        <input class="app-dialog-input" type="${inputType === 'password' ? 'password' : 'text'}" placeholder="${escHtml(placeholder)}" maxlength="${maxLength}">
        <div class="app-dialog-error"></div>
        <div class="app-dialog-actions">
          <button class="app-dialog-btn cancel">${escHtml(cancelLabel)}</button>
          <button class="app-dialog-btn primary">${escHtml(saveLabel)}</button>
        </div>`, () => close(null));
      const input = dialog.querySelector('.app-dialog-input');
      const error = dialog.querySelector('.app-dialog-error');
      const saveBtn = dialog.querySelector('.app-dialog-btn.primary');
      input.value = value;
      input.focus();
      input.select();

      async function save() {
        const entered = trim ? input.value.trim() : input.value;
        if (!entered || saveBtn.disabled) return;
        saveBtn.disabled = true;
        saveBtn.textContent = 'Saving…';
        error.textContent = '';
        const failure = await onSave(entered);
        if (failure) {
          error.textContent = failure;
          saveBtn.disabled = false;
          saveBtn.textContent = saveLabel;
          input.focus();
          return;
        }
        close(entered);
      }

      dialog.querySelector('.app-dialog-btn.cancel').addEventListener('click', () => close(null));
      saveBtn.addEventListener('click', save);
      input.addEventListener('keydown', (e) => { if (e.key === 'Enter') save(); });
    });
  }

  async function showCreatePlaylistDialog(opts = {}) {
    const name = await showAppPrompt({
      title: 'Create New Playlist',
      placeholder: 'Playlist name',
      onSave: async (value) => {
        try {
          await api(withLocation('/api/users/playlists'), {
            method: 'POST',
            body: JSON.stringify({ playlistName: value }),
          });
          return null;
        } catch {
          return 'That name is already taken or is not valid.';
        }
      },
    });
    if (name == null) return;
    await refreshPlaylistsState();
    if (opts.onCreated) await opts.onCreated(name);
  }

  // ── Stream to Device ────────────────────────────────────────────────────
  // On a private server with a Professional license (and not on the jukebox computer itself),
  // Settings > Stream to Device plays the jukebox's current song on this device too. A hidden
  // <audio> element plays GET .../song-player/nowPlayingAudio, authorized by a stream token from
  // POST .../song-player/streamToken (an <audio> element cannot send the JWT), and is kept in step
  // with the jukebox: on every Now Playing message, every STREAM_SYNC_MS, and when the app returns
  // to the foreground. The server enforces the same rules (SongStreamService).
  const STREAM_SYNC_MS = 10000;
  const STREAM_MAX_DRIFT_SECONDS = 2;
  let streamAudio = null;
  let streamToken = null;         // { token, expiresAt }
  let streamSongKey = null;       // which song streamAudio holds
  let streamSyncTimer = null;
  let streamSyncInFlight = null;
  let streamSyncAgain = false;    // a push arrived while a sync was already in flight
  let streamWaitingForGesture = false;

  /** True when this device should be streaming right now. */
  function streamToDeviceActive() {
    const info = state.serverInfo;
    return streamToDeviceEnabled() && !!info && info.streamToDevice
      && !info.sameMachine && !!state.token && state.locationId != null;
  }

  /** Starts or stops streaming to match the setting, the sign-in and the server. */
  function updateStreamToDevice() {
    if (!streamToDeviceActive()) {
      stopStreamToDevice();
      return;
    }
    if (nativeStreamPlayerAvailable()) {
      startNativeStreamPlayer();
      return;
    }
    if (!streamSyncTimer) streamSyncTimer = setInterval(syncStreamToDevice, STREAM_SYNC_MS);
    syncStreamToDevice();
  }

  // ── Native player (phone app) ──
  // In the phone app, the StreamPlayer plugin (mobile/android .../streamplayer, mobile/ios
  // StreamPlayerPlugin.swift) plays instead of the <audio> element: Android's media service and
  // iOS background audio keep it going with the screen off or another app open, where a web page
  // is slowed, frozen or refused new audio. Once started it follows the jukebox by itself (GET
  // .../song-player/streamStatus with the stream token, which also renews the token), so this
  // page only starts and stops it, hints it to resync, and reads its log. Browsers, and app builds
  // without the plugin, use the <audio> element below.
  const STREAM_PLAYER_PLUGIN = 'StreamPlayer';
  let nativeStreamStartedFor = null; // serverUrl|locationId the native player was started with

  function nativeStreamPlayerAvailable() {
    return nativePluginAvailable(STREAM_PLAYER_PLUGIN);
  }

  function nativeStreamCall(method, options = {}) {
    return window.Capacitor.nativePromise(STREAM_PLAYER_PLUGIN, method, options);
  }

  async function startNativeStreamPlayer() {
    const serverUrl = API_BASE || window.location.origin;
    const startKey = `${serverUrl}|${state.locationId}`;
    if (nativeStreamStartedFor === startKey) {
      nativeStreamCall('sync').catch(() => { /* a hint only */ });
      return;
    }
    nativeStreamStartedFor = startKey;
    try {
      const token = await getStreamToken();
      if (!streamToDeviceActive()) { nativeStreamStartedFor = null; return; }
      await nativeStreamCall('start', {
        serverUrl,
        locationId: state.locationId,
        token,
        tokenExpiresAt: streamToken.expiresAt,
        coverArtUrlTemplate:
          `${serverUrl}/api/locations/${state.locationId}/song-library/albums/{albumId}/coverArt`,
      });
      streamLog('native player started');
      startNativeStreamPicture();
    } catch (err) {
      nativeStreamStartedFor = null;
      streamLog(`native player could not start: ${(err && (err.reason || err.status || err.message)) || 'error'}`);
      if (err && err.status === 403) handleStreamRefusal(err);
    }
  }

  /**
   * Back in the foreground, in the phone app: the native player stops itself when the server
   * refuses it, which this page cannot see. Check with the page's own token, so a refusal (the
   * administrator turned Stream to Device off, or too many devices are streaming) is explained,
   * then start the player again (it carries on undisturbed when already playing).
   */
  async function recheckNativeStreamPlayer() {
    if (!streamToDeviceActive()) {
      if (streamToDeviceEnabled() && state.token && state.serverInfo
          && state.serverInfo.streamToDeviceLicensed && !state.serverInfo.streamToDevice
          && !state.serverInfo.sameMachine) {
        handleStreamRefusal({ status: 403, reason: 'NOT_ENABLED', serverMessage: STREAM_NOT_ENABLED_TEXT });
        return;
      }
      updateStreamToDevice();
      return;
    }
    if (streamToken && streamToken.expiresAt > Date.now()) {
      try {
        await api(`/api/locations/${state.locationId}/song-player/streamStatus`
          + `?st=${encodeURIComponent(streamToken.token)}`);
      } catch (err) {
        if (err && err.status === 403 && err.reason !== 'INVALID_TOKEN') {
          streamLog(`native player refused: ${err.reason || err.status}`);
          handleStreamRefusal(err);
          return;
        }
      }
    }
    nativeStreamStartedFor = null; // start again: a player that stopped itself resumes
    updateStreamToDevice();
  }

  function stopNativeStreamPlayer() {
    const wasStarted = nativeStreamStartedFor !== null;
    nativeStreamStartedFor = null;
    // Also when not started by this page load: the player may still be running from before the
    // app was reopened.
    nativeStreamCall('stop').catch(() => { /* not running */ });
    if (wasStarted) streamLog('native player stopped');
  }

  /** The native player's log, each line marked [native] after its time. */
  async function nativeStreamLogEntries() {
    if (!nativeStreamPlayerAvailable()) return [];
    try {
      const result = await nativeStreamCall('getLog');
      return ((result && result.entries) || []).map((e) => {
        const m = /^(\d\d:\d\d:\d\d)\s*(.*)$/s.exec(String(e));
        return m ? `${m[1]} [native] ${m[2]}` : `[native] ${e}`;
      });
    } catch {
      return [];
    }
  }

  /** This page's log and the native player's, in time order (Settings view, Send Log). */
  async function allStreamLogEntries() {
    const timeOf = (e) => (/^(\d\d:\d\d:\d\d)/.exec(e) || [])[1] || '';
    const merged = [...streamLogEntries(), ...(await nativeStreamLogEntries())];
    return merged
      .map((e, i) => ({ e, i, t: timeOf(e) }))
      .sort((a, b) => (a.t && b.t && a.t !== b.t ? (a.t < b.t ? -1 : 1) : a.i - b.i))
      .map((x) => x.e);
  }

  async function refreshStreamLogView() {
    const view = document.getElementById('streamLogView');
    if (!view) return;
    const entries = await allStreamLogEntries();
    view.textContent = entries.slice().reverse().join('\n');
  }

  function stopStreamToDevice() {
    removeStreamPicture();
    if (nativeStreamPlayerAvailable()) stopNativeStreamPlayer();
    if (streamAudio && streamAudio.getAttribute('src')) streamLog('stopped');
    // Free this device's place on the server at once, so another device may stream (it would
    // otherwise be freed only after 2 minutes without a check).
    if (streamToken && state.locationId != null) {
      fetch(`${API_BASE}/api/locations/${state.locationId}/song-player/streamStop`
        + `?st=${encodeURIComponent(streamToken.token)}`, { method: 'POST', keepalive: true })
        .catch(() => { /* freed after the timeout instead */ });
    }
    clearTimeout(streamRetryTimer);
    clearInterval(streamSyncTimer);
    streamSyncTimer = null;
    streamToken = null;
    streamSongKey = null;
    if (streamAudio) {
      pauseStreamAudio();
      streamAudio.removeAttribute('src');
      streamAudio.load();
    }
    suspendStreamWebAudio(); // WEB-AUDIO EXPERIMENT
  }

  async function getStreamToken() {
    if (streamToken && streamToken.expiresAt > Date.now() + 60000) return streamToken.token;
    const res = await api(`/api/locations/${state.locationId}/song-player/streamToken`,
      { method: 'POST' });
    streamToken = { token: res.token, expiresAt: Date.now() + res.expiresInSeconds * 1000 };
    return streamToken.token;
  }

  // Refusals the user must be told about: they turn Stream to Device off rather than retrying.
  const STREAM_EXPLAINED_REFUSALS = new Set(['NOT_LICENSED', 'NOT_ENABLED', 'LIMIT_REACHED']);

  /**
   * The server refused Stream to Device (403) for a reason other than an out-of-date token: turn
   * the setting off and, when the user can act on it (not enabled, too many devices), say why.
   */
  function handleStreamRefusal(err) {
    setStreamToDevice(false);
    stopStreamToDevice();
    const toggle = document.getElementById('streamToDeviceToggle');
    if (toggle) toggle.checked = false;
    if (STREAM_EXPLAINED_REFUSALS.has(err.reason)) {
      showAppAlert({
        title: 'Stream to Device',
        message: err.serverMessage || 'Stream to Device is not available on this jukebox.',
      });
    }
  }

  // A short log of what the stream did, kept on this device and shown under Settings > Stream to
  // Device, to find out why playback stops on a phone (whose console cannot be seen).
  const STREAM_LOG_KEY = 'streamLog';
  const STREAM_LOG_MAX = 150; // about 12 minutes of 5-second heartbeats

  function streamLog(message) {
    const time = new Date().toLocaleTimeString([], { hour12: false });
    const hidden = document.visibilityState === 'hidden' ? ' [hidden]' : '';
    let entries;
    try { entries = JSON.parse(localStorage.getItem(STREAM_LOG_KEY) || '[]'); } catch { entries = []; }
    entries.push(`${time}${hidden} ${message}`);
    if (entries.length > STREAM_LOG_MAX) entries = entries.slice(-STREAM_LOG_MAX);
    try { localStorage.setItem(STREAM_LOG_KEY, JSON.stringify(entries)); } catch { /* full */ }
    if (nativeStreamPlayerAvailable()) {
      refreshStreamLogView();
      return;
    }
    const view = document.getElementById('streamLogView');
    if (view) view.textContent = entries.slice().reverse().join('\n');
  }

  function streamLogEntries() {
    try { return JSON.parse(localStorage.getItem(STREAM_LOG_KEY) || '[]'); } catch { return []; }
  }

  const MEDIA_ERROR_NAMES = { 1: 'aborted', 2: 'network', 3: 'decode', 4: 'not supported' };
  let streamRetryTimer = null;
  let streamOwnPause = false;          // the next 'pause' event is the app's own
  let streamJukeboxStatus = null;      // PLAYING / PAUSED / STOPPED, from the last sync
  let streamBrowserPauseRetries = 0;   // per song, see the 'pause' listener
  let streamEndedKey = null;           // the song that just finished playing here
  let streamWaitingForNextLogged = false;

  /** Pauses on the app's own behalf (so the 'pause' listener does not retry). */
  function pauseStreamAudio() {
    if (!streamAudio || streamAudio.paused) return;
    streamOwnPause = true;
    streamAudio.pause();
  }

  // ── WEB-AUDIO EXPERIMENT (2026-12-16) ───────────────────────────────────
  // Browser player only. Chrome on a Mac with the display asleep would not start the next song:
  // each new song makes Chrome set up a new sound output, which it may hold back while the page
  // is hidden. Here the <audio> element's sound goes through one Web Audio output (an
  // AudioContext) that stays open while streaming, so a song change reuses it.
  // Same-origin pages only: Chrome silences audio from another server routed this way.
  // The context is created only during a tap (turning Stream to Device on, or the tap the player
  // waits for), since one created without a tap starts suspended, which would silence the music.
  // Once connected, the element can only be heard through the context, so it is suspended (never
  // closed) when streaming stops, and resumed when it plays again.
  // To revert: set STREAM_WEB_AUDIO to false, or delete every block marked WEB-AUDIO EXPERIMENT.
  const STREAM_WEB_AUDIO = true;
  let streamAudioContext = null;

  /** Starts (or resumes) the Web Audio output. Call from a tap. */
  function startStreamWebAudio() {
    if (!STREAM_WEB_AUDIO || API_BASE || nativeStreamPlayerAvailable()) return;
    const Ctx = window.AudioContext || window.webkitAudioContext;
    if (!Ctx) return;
    if (streamAudioContext) {
      resumeStreamWebAudio();
      return;
    }
    let context = null;
    try {
      context = new Ctx();
      context.createMediaElementSource(streamAudioElement()).connect(context.destination);
      streamAudioContext = context;
      streamLog(`web audio: ${context.state}`);
    } catch (err) {
      // The element is not connected, so it still plays directly, as before.
      streamLog(`web audio not used: ${(err && err.name) || 'error'}`);
      if (context) context.close().catch(() => { /* already closed */ });
    }
  }

  function resumeStreamWebAudio() {
    if (streamAudioContext && streamAudioContext.state === 'suspended') {
      streamAudioContext.resume()
        .catch((err) => streamLog(`web audio resume refused: ${(err && err.name) || 'error'}`));
    }
  }

  function suspendStreamWebAudio() {
    if (streamAudioContext && streamAudioContext.state === 'running') {
      streamAudioContext.suspend().catch(() => { /* not running */ });
    }
  }
  // ── end WEB-AUDIO EXPERIMENT ──

  function streamAudioElement() {
    if (streamAudio) return streamAudio;
    streamAudio = document.createElement('audio');
    streamAudio.preload = 'auto';
    streamAudio.setAttribute('playsinline', '');
    streamAudio.hidden = true;
    // In the document, not detached: some mobile browsers treat a detached element as
    // disposable once the page is hidden.
    document.body.appendChild(streamAudio);

    streamAudio.addEventListener('play', () => streamLog('play'));
    // A pause the app did not ask for: the browser's own. Chrome on Android pauses playback that
    // starts in a hidden page before it knows the file has sound (it treats it like silent video),
    // so try again shortly, a few times per song.
    streamAudio.addEventListener('pause', () => {
      if (streamOwnPause) {
        streamOwnPause = false;
        streamLog(`pause at ${Math.round(streamAudio.currentTime)}s`);
        return;
      }
      if (streamAudio.ended) return;
      streamLog(`paused by browser at ${Math.round(streamAudio.currentTime)}s`);
      if (streamToDeviceActive() && streamJukeboxStatus === 'PLAYING'
          && streamBrowserPauseRetries < 3) {
        streamBrowserPauseRetries++;
        setTimeout(() => {
          if (streamToDeviceActive() && streamAudio.paused && !streamAudio.ended) {
            streamLog(`retry play (${streamBrowserPauseRetries})`);
            playStreamAudio();
          }
        }, 1000);
      }
    });
    streamAudio.addEventListener('stalled', () => streamLog('stalled (no data arriving)'));
    streamAudio.addEventListener('waiting', () => streamLog('waiting for data'));
    streamAudio.addEventListener('suspend', () => streamLog(`download paused by browser: ${streamAudioState()}`));
    streamAudio.addEventListener('emptied', () => streamLog('emptied'));
    streamAudio.addEventListener('volumechange', () => streamLog(`volume: ${streamAudioState()}`));
    // The song finished here: load the jukebox's next one right away, even in the background,
    // where the periodic sync may be held back by the browser.
    streamAudio.addEventListener('ended', () => {
      streamLog('ended');
      streamEndedKey = streamSongKey;
      streamSongKey = null;
      if (streamToDeviceActive()) syncStreamToDevice();
    });
    // A refused, missing or interrupted file: start the song again where it was, with a fresh
    // token, shortly after.
    streamAudio.addEventListener('error', () => {
      if (!streamAudio.getAttribute('src')) return;
      const code = streamAudio.error && streamAudio.error.code;
      streamLog(`error: ${MEDIA_ERROR_NAMES[code] || code || 'unknown'}`);
      streamToken = null;
      streamSongKey = null;
      clearTimeout(streamRetryTimer);
      streamRetryTimer = setTimeout(() => {
        if (streamToDeviceActive()) syncStreamToDevice();
      }, 2000);
    });
    return streamAudio;
  }

  /** Song details for the phone's media controls (secure pages only, e.g. the native app). */
  function setStreamMediaSession(song) {
    if (!('mediaSession' in navigator) || typeof window.MediaMetadata !== 'function') return;
    try {
      navigator.mediaSession.metadata = new window.MediaMetadata({
        title: song.songName || '',
        artist: song.artistName || '',
        album: song.albumName || '',
        artwork: [{
          src: `${API_BASE}/api/locations/${state.locationId}/song-library/albums/${song.albumId}/coverArt`,
        }],
      });
    } catch { /* metadata is optional */ }
  }

  /** Plays, or waits for the first tap when the browser does not allow playing on its own yet. */
  function playStreamAudio() {
    const audio = streamAudioElement();
    resumeStreamWebAudio(); // WEB-AUDIO EXPERIMENT
    const attempt = audio.play();
    if (!attempt || typeof attempt.catch !== 'function') return;
    attempt.catch((err) => {
      streamLog(`play refused: ${err && err.name}`);
      if (err && err.name === 'NotAllowedError' && !streamWaitingForGesture) {
        streamWaitingForGesture = true;
        document.addEventListener('pointerdown', () => {
          streamWaitingForGesture = false;
          if (streamToDeviceActive()) startStreamWebAudio(); // WEB-AUDIO EXPERIMENT (a tap)
          if (streamToDeviceActive()) syncStreamToDevice();
        }, { once: true, capture: true });
      }
    });
  }

  function syncStreamToDevice() {
    if (nativeStreamPlayerAvailable()) {
      // The native player follows the jukebox by itself; this only makes it check sooner.
      if (nativeStreamStartedFor) nativeStreamCall('sync').catch(() => { /* a hint only */ });
      else updateStreamToDevice();
      return Promise.resolve();
    }
    if (!streamSyncInFlight) {
      streamSyncInFlight = doSyncStreamToDevice().finally(() => {
        streamSyncInFlight = null;
        // A Now Playing push arrived while the request above was still on the wire: its result
        // may already be stale (e.g. fetched just before the jukebox moved to the next song), so
        // run one more sync right away instead of leaving the picture/audio wrong until the next
        // periodic sync or retry.
        if (streamSyncAgain) {
          streamSyncAgain = false;
          syncStreamToDevice();
        }
      });
    } else {
      streamSyncAgain = true;
    }
    return streamSyncInFlight;
  }

  async function doSyncStreamToDevice() {
    if (!streamToDeviceActive()) { stopStreamToDevice(); return; }
    let status, token;
    try {
      // One call gives the jukebox's status and song, renews the token when it expires soon,
      // and tells the server this device is still streaming (it counts against the limit of
      // devices streaming at once until it has not checked for 2 minutes).
      token = await getStreamToken();
      status = await api(`/api/locations/${state.locationId}/song-player/streamStatus`
        + `?st=${encodeURIComponent(token)}`);
    } catch (err) {
      streamLog(`sync failed: ${(err && (err.reason || err.status || err.message)) || 'network'}`);
      if (err && err.status === 403) {
        if (err.reason === 'INVALID_TOKEN') {
          streamToken = null; // the next sync gets a new one
        } else {
          handleStreamRefusal(err);
        }
      }
      return;
    }
    if (!streamToDeviceActive()) return;
    if (status && status.token) {
      streamToken = {
        token: status.token,
        expiresAt: Date.now() + (status.tokenExpiresInSeconds || 0) * 1000,
      };
      token = status.token;
    }

    const audio = streamAudioElement();
    streamJukeboxStatus = status ? status.status : null;
    updateStreamPicture(status);
    const key = status && status.songKey ? status.songKey : null;
    const song = key ? {
      songName: status.songName,
      artistName: status.artistName,
      albumName: status.albumName,
      albumId: status.albumId,
    } : null;
    // A song just ended here: until the jukebox's next song starts (it reports nothing playing,
    // or still the old song, for a moment), check every 1.5 seconds rather than waiting for the
    // periodic sync, which the browser holds back while the page is hidden.
    if (streamEndedKey && (!status || status.status === 'STOPPED' || !song
        || key === streamEndedKey)) {
      if (!streamWaitingForNextLogged) {
        streamWaitingForNextLogged = true;
        streamLog(`waiting for the jukebox's next song (jukebox ${status ? status.status : 'unknown'})`);
      }
      clearTimeout(streamRetryTimer);
      streamRetryTimer = setTimeout(() => {
        if (streamToDeviceActive()) syncStreamToDevice();
      }, 1500);
      return;
    }
    if (!status || status.status === 'STOPPED' || !song) {
      if (!audio.paused) streamLog(`jukebox ${status ? status.status : 'unknown'}: pausing`);
      pauseStreamAudio();
      return;
    }
    // Where the jukebox is now, allowing for the round trip.
    const position = Math.max(0, Number(status.elapsedSeconds) || 0);
    if (key !== streamSongKey) {
      streamSongKey = key;
      streamEndedKey = null;
      streamWaitingForNextLogged = false;
      streamBrowserPauseRetries = 0;
      const src = `${API_BASE}/api/locations/${state.locationId}/song-player/nowPlayingAudio`
        + `?st=${encodeURIComponent(token)}&k=${encodeURIComponent(key)}`;
      const startedAt = Date.now();
      streamLog(`load ${song.songName || key} at ${Math.round(position)}s`);
      audio.src = src;
      // Play only once the browser knows the file has sound: Chrome on Android pauses playback
      // started earlier than that in a hidden page (see the 'pause' listener).
      audio.addEventListener('loadedmetadata', () => {
        audio.currentTime = position + (Date.now() - startedAt) / 1000;
        if (streamToDeviceActive() && streamJukeboxStatus === 'PLAYING') playStreamAudio();
      }, { once: true });
      setStreamMediaSession(song);
      return;
    }
    if (audio.readyState > 0
        && Math.abs(audio.currentTime - position) > STREAM_MAX_DRIFT_SECONDS) {
      streamLog(`resync ${Math.round(audio.currentTime)}s to ${Math.round(position)}s`);
      audio.currentTime = position;
    }
    if (status.status === 'PAUSED') {
      if (!audio.paused) streamLog('jukebox PAUSED: pausing');
      pauseStreamAudio();
    } else if (audio.paused && audio.readyState > 0) {
      playStreamAudio();
    }
  }

  /** One line describing the audio element, for the stream log. */
  function streamAudioState() {
    const a = streamAudio;
    if (!a) return 'no audio element';
    const buffered = a.buffered.length ? Math.round(a.buffered.end(a.buffered.length - 1)) : 0;
    return `at ${Math.round(a.currentTime)}s, ${a.paused ? 'paused' : 'not paused'}, `
      + `ready ${a.readyState}, network ${a.networkState}, buffered to ${buffered}s, `
      + `volume ${a.muted ? 'muted' : Math.round(a.volume * 100)}`
      + (streamAudioContext ? `, web audio ${streamAudioContext.state}` : ''); // WEB-AUDIO EXPERIMENT
  }

  // ── Stream to Device: videos and karaoke ────────────────────────────────
  // The song's picture on a card over the whole app: a muted <video>, or karaoke lyrics on a
  // canvas (cdg.js). The sound still comes from the player above, whose position the picture
  // follows. As on a jukebox with one display, "Show Home" uncovers the app and "Show Video"
  // brings the card back, as do 30 seconds without a touch. The card also lists the queue: above
  // the picture in portrait, to its right in landscape.
  const STREAM_PICTURE_IDLE_MS = 30000;
  const STREAM_PICTURE_GAP_MS = 5000;      // keep the card between two songs for this long
  const STREAM_PICTURE_TICK_MS = 50;
  const STREAM_PICTURE_QUEUE_ROWS = 50;    // more than anyone scrolls through
  let streamPicture = null;                // { id, kind, ready, video, lyrics, canvas, image }
  let streamPictureCard = null;
  let streamPictureQueue = [];
  let streamPictureTimer = null;
  let streamPictureGapTimer = null;
  let streamPictureLastTouch = 0;
  let streamPictureLastSync = 0;
  let streamPictureWakeLock = null;
  let nativeStreamTimer = null;
  let nativeStreamClock = null;            // { key, seconds, playing, at }

  /** Where the sound is: { key, seconds, playing }, or null when this device plays nothing. */
  function streamClock() {
    if (nativeStreamPlayerAvailable()) {
      const c = nativeStreamClock;
      if (!c) return null;
      return {
        key: c.key,
        seconds: c.seconds + (c.playing ? (performance.now() - c.at) / 1000 : 0),
        playing: c.playing,
      };
    }
    if (!streamAudio || !streamSongKey || streamAudio.readyState === 0) return null;
    return {
      key: streamSongKey,
      seconds: streamAudio.currentTime,
      playing: !streamAudio.paused && !streamAudio.ended && streamAudio.readyState > 2,
    };
  }

  /** The phone app's player follows the jukebox itself, so ask it what plays, and where. */
  function startNativeStreamPicture() {
    clearTimeout(nativeStreamTimer);
    const check = async () => {
      if (!nativeStreamStartedFor || !streamToDeviceActive()) return;
      if (document.visibilityState === 'visible') {
        try {
          const askedAt = performance.now();
          const p = await nativeStreamCall('getPosition');
          const now = performance.now();
          nativeStreamClock = p && p.songKey ? {
            key: p.songKey,
            seconds: (Number(p.positionMs) || 0) / 1000,
            playing: !!p.playing,
            at: (askedAt + now) / 2,
          } : null;
          updateStreamPicture((p && p.status) || null);
        } catch {
          return; // an app version without videos and karaoke
        }
      }
      nativeStreamTimer = setTimeout(check, streamPicture ? 1000 : 2000);
    };
    check();
  }

  /** Shows, replaces or removes the picture. status: the last GET .../streamStatus. */
  function updateStreamPicture(status) {
    if (!status || !status.picture || status.status === 'STOPPED') {
      // Usually the moment between two songs: a short wait avoids showing the app in between.
      const music = status && status.songKey && !status.picture;
      if (!streamPicture) return;
      if (music) removeStreamPicture();
      else if (!streamPictureGapTimer) {
        streamPictureGapTimer = setTimeout(removeStreamPicture, STREAM_PICTURE_GAP_MS);
      }
      return;
    }
    clearTimeout(streamPictureGapTimer);
    streamPictureGapTimer = null;
    const id = status.songKey || `waiting_${status.albumId}_${status.songName}`;
    if (streamPicture && streamPicture.id === id) return;

    const isNew = !streamPicture;
    streamPicture = { id, kind: status.picture, ready: false };
    buildStreamPictureCard(status);
    if (status.songKey) loadStreamPicture(streamPicture);
    if (isNew) keepStreamScreenOn();
    if (!streamPictureTimer) {
      streamPictureTimer = setInterval(streamPictureTick, STREAM_PICTURE_TICK_MS);
    }
    if (isNew && !streamPictureMayCover()) hideStreamPicture();
  }

  function buildStreamPictureCard(status) {
    const wasHidden = !!streamPictureCard && streamPictureCard.hidden;
    streamPictureCard?.remove();
    const card = document.createElement('div');
    card.className = 'stream-picture';
    card.hidden = wasHidden;
    const cover =
      `${API_BASE}/api/locations/${state.locationId}/song-library/albums/${status.albumId}/coverArt`;
    card.innerHTML = `
      <div class="stream-picture-body">
        <div class="stream-picture-queue"></div>
        <div class="stream-picture-screen">
          <img class="stream-picture-cover" src="${cover}" alt="">
          <p class="stream-picture-note">${status.preparing ? 'Preparing this video for your device...' : ''}</p>
        </div>
      </div>
      <div class="stream-picture-bar">
        <img class="stream-picture-art" src="${cover}" alt="" onerror="if(jukeRetryImg(this))return;this.remove()">
        <div class="stream-picture-text">
          <div class="stream-picture-song">${escHtml(titleWithSinger(status.songName, status.singerName))}</div>
          <div class="stream-picture-artist">${escHtml(status.artistName || '')}</div>
        </div>
        <button type="button" class="stream-picture-button">Show Home</button>
      </div>`;
    card.querySelector('.stream-picture-button').addEventListener('click', hideStreamPicture);
    document.body.appendChild(card);
    streamPictureCard = card;
    renderStreamPictureQueue();
    loadStreamPictureQueue();

    showVideoFooter(wasHidden);
  }

  /** The "Show Video" bar below every screen, where a commercial jukebox has Music / Add Funds. */
  function showVideoFooter(visible) {
    const shell = document.getElementById('app-shell');
    let footer = document.getElementById('streamShowVideo');
    shell.classList.toggle('with-video-footer', visible);
    if (!visible) {
      footer?.remove();
      return;
    }
    if (footer) return;
    footer = document.createElement('nav');
    footer.id = 'streamShowVideo';
    footer.className = 'bottom-tabs';
    footer.innerHTML = `
      <button type="button" class="bottom-tab">
        <span class="tab-icon">&#127916;</span><span>Show Video</span>
      </button>`;
    footer.querySelector('button').addEventListener('click', showStreamPicture);
    shell.appendChild(footer);
  }

  /** The queue as it is now; later changes arrive on the location's queue topic. */
  async function loadStreamPictureQueue() {
    const card = streamPictureCard;
    try {
      const queue = await api(
        `/api/song-queue/queuedSongs?page=0&pageSize=${STREAM_PICTURE_QUEUE_ROWS}`);
      if (card === streamPictureCard) setStreamPictureQueue(queue);
    } catch { /* keep the list as it is */ }
  }

  function setStreamPictureQueue(queue) {
    streamPictureQueue = queue || [];
    renderStreamPictureQueue();
  }

  function renderStreamPictureQueue() {
    const panel = streamPictureCard?.querySelector('.stream-picture-queue');
    if (!panel) return;
    const scrollTop = panel.scrollTop;
    panel.innerHTML = `
      <div class="stream-picture-queue-title">${streamPictureQueue.length ? 'Up Next' : 'Queue is empty'}</div>
      ${streamPictureQueue.slice(0, STREAM_PICTURE_QUEUE_ROWS).map(entry => `
        <div class="stream-picture-queue-row">
          <div class="stream-picture-song">${escHtml(titleWithSinger(entry.song?.songName, entry.singerName))}</div>
          <div class="stream-picture-artist">${escHtml(entry.song?.artistName || '')}</div>
        </div>`).join('')}`;
    panel.scrollTop = scrollTop;
  }

  /** On the video card, the singer's name follows the song's: "Crazy (Tom)". */
  function titleWithSinger(songName, singerName) {
    return `${songName || ''}${singerName ? ` (${singerName})` : ''}`;
  }

  /** In the queue screen, the singer's name comes first: "Tom - Crazy". */
  function queueEntryTitle(entry) {
    return `${entry.singerName ? `${entry.singerName} - ` : ''}${entry.song?.songName || ''}`;
  }

  async function loadStreamPicture(picture) {
    try {
      const url = `${API_BASE}/api/locations/${state.locationId}/song-player/nowPlayingPicture`
        + `?st=${encodeURIComponent(await getStreamToken())}&k=${encodeURIComponent(picture.id)}`;
      if (picture !== streamPicture) return;
      if (picture.kind === 'LYRICS') {
        const res = await fetch(url);
        if (res.status !== 200) throw new Error(`HTTP ${res.status}`);
        const lyrics = new CdgLyrics(await res.arrayBuffer());
        if (picture !== streamPicture) return;
        const canvas = document.createElement('canvas');
        canvas.width = CdgLyrics.VISIBLE_WIDTH;
        canvas.height = CdgLyrics.VISIBLE_HEIGHT;
        picture.canvas = canvas.getContext('2d');
        picture.image = picture.canvas.createImageData(canvas.width, canvas.height);
        picture.lyrics = lyrics;
        showStreamPictureElement(picture, canvas);
        return;
      }
      const video = document.createElement('video');
      video.muted = true;
      video.setAttribute('muted', '');
      video.setAttribute('playsinline', '');
      video.preload = 'auto';
      video.addEventListener('loadeddata', () => {
        if (picture === streamPicture) showStreamPictureElement(picture, video);
      }, { once: true });
      video.addEventListener('error', () => streamLog('the video cannot be shown'));
      video.src = url;
      picture.video = video;
    } catch (err) {
      streamLog(`no picture: ${(err && (err.reason || err.status || err.message)) || 'error'}`);
    }
  }

  function showStreamPictureElement(picture, element) {
    element.classList.add('stream-picture-media');
    streamPictureCard.querySelector('.stream-picture-screen').replaceChildren(element);
    picture.ready = true;
  }

  function streamPictureTick() {
    if (!streamPicture || !streamPictureCard) return;
    const hidden = streamPictureCard.hidden;
    if (hidden && streamPictureMayCover()) {
      showStreamPicture();
      return;
    }
    const p = streamPicture;
    const clock = streamClock();
    if (!p.ready || hidden || document.visibilityState !== 'visible'
        || !clock || clock.key !== p.id) {
      if (p.video && !p.video.paused) p.video.pause();
      return;
    }
    if (p.lyrics) {
      p.lyrics.seek(clock.seconds);
      if (p.lyrics.changed) {
        p.lyrics.paint(p.image.data);
        p.canvas.putImageData(p.image, 0, 0);
      }
      return;
    }
    const now = performance.now();
    if (now - streamPictureLastSync < 500 || p.video.seeking) return;
    streamPictureLastSync = now;
    const behind = clock.seconds - p.video.currentTime;
    if (Math.abs(behind) > 1) {
      p.video.currentTime = clock.seconds;
      p.video.playbackRate = 1;
    } else {
      // Close enough to catch up smoothly instead of jumping.
      p.video.playbackRate = Math.abs(behind) < 0.06 ? 1 : 1 + Math.max(-0.1, Math.min(0.1, behind));
    }
    if (clock.playing && p.video.paused && !p.video.ended) p.video.play().catch(() => { /* next tick */ });
    else if (!clock.playing && !p.video.paused) p.video.pause();
  }

  /** Not over someone who is using the app. */
  function streamPictureMayCover() {
    const focused = document.activeElement;
    return Date.now() - streamPictureLastTouch > STREAM_PICTURE_IDLE_MS
      && !document.querySelector(
        '.app-dialog-backdrop, #accountMenu, #playlistEditMenu, .song-popup-overlay.song-popup-visible')
      && !(focused && /^(INPUT|TEXTAREA|SELECT|IFRAME)$/.test(focused.tagName));
  }

  function showStreamPicture() {
    if (!streamPictureCard) return;
    streamPictureCard.hidden = false;
    showVideoFooter(false);
  }

  function hideStreamPicture() {
    if (!streamPictureCard) return;
    streamPictureCard.hidden = true;
    showVideoFooter(true);
    streamPictureLastTouch = Date.now();
  }

  function removeStreamPicture() {
    clearTimeout(streamPictureGapTimer);
    clearInterval(streamPictureTimer);
    streamPictureGapTimer = null;
    streamPictureTimer = null;
    streamPicture = null;
    streamPictureCard?.remove();
    streamPictureCard = null;
    streamPictureQueue = [];
    showVideoFooter(false);
    streamPictureWakeLock?.release().catch(() => { /* released already */ });
    streamPictureWakeLock = null;
  }

  /** Keeps the phone from locking during karaoke (on pages where the browser offers it). */
  async function keepStreamScreenOn() {
    if (!navigator.wakeLock) return;
    try {
      const lock = await navigator.wakeLock.request('screen');
      if (streamPicture) streamPictureWakeLock = lock;
      else lock.release();
    } catch { /* not allowed now, e.g. low battery */ }
  }

  ['pointerdown', 'keydown', 'wheel', 'touchmove'].forEach(type =>
    document.addEventListener(type, () => { streamPictureLastTouch = Date.now(); },
      { capture: true, passive: true }));

  // While the page is hidden, log the audio's state every 5 seconds: shows whether the page is
  // still running at all, and whether the song is still advancing (it stops when the phone
  // takes the audio away, or when data stops arriving).
  let streamHeartbeatTimer = null;

  document.addEventListener('visibilitychange', () => {
    if (!streamToDeviceActive()) return;
    clearInterval(streamHeartbeatTimer);
    streamHeartbeatTimer = null;
    if (nativeStreamPlayerAvailable()) {
      // Back in front: check the server still offers streaming (e.g. the license changed while
      // away; the native player stops itself on a refusal), then let the player resync.
      if (document.visibilityState !== 'visible') return;
      loadServerInfo().then(() => recheckNativeStreamPlayer());
      return;
    }
    streamLog(`page ${document.visibilityState}: ${streamAudioState()}`);
    if (document.visibilityState === 'visible') {
      syncStreamToDevice();
    } else {
      streamHeartbeatTimer = setInterval(() => streamLog(`heartbeat: ${streamAudioState()}`), 5000);
    }
  });
  // The browser putting the page to sleep, or waking it: also worth knowing.
  document.addEventListener('freeze', () => { if (streamToDeviceActive()) streamLog('page frozen'); });
  document.addEventListener('resume', () => { if (streamToDeviceActive()) streamLog('page resumed'); });

  /**
   * Loads GET /api/server-info (Settings > Stream to Device). Master (jukeanator.com) never offers
   * Stream to Device, so it appears only for a customer's own jukebox: one set as the Private
   * Server URL, or one whose own address this page was opened from.
   */
  async function loadServerInfo() {
    try {
      state.serverInfo = await api('/api/server-info');
    } catch {
      state.serverInfo = null; // an older server: no Stream to Device
    }
  }

  // ── WebSocket ───────────────────────────────────────────────────────────
  // The queue and Now Playing topics are per location (/topic/location/{id}/...), published the
  // same way in every app.mode; a patron's own credits and recent plays arrive on /user/queue/...,
  // which the server routes by the token sent on CONNECT -- so the connection is reopened whenever
  // the signed-in user changes (see setAuth/clearAuth) and the location topics are re-subscribed
  // whenever the location changes (see selectLocation).
  let stompClient = null;
  let stompReconnectTimer = null;
  let locationSubscriptions = [];

  // ── Server connection status ────────────────────────────────────────────
  // The websocket is the app's live link to the server, so its state is what the patron is shown:
  // a banner while it has been down for a few seconds (a brief drop, e.g. a deploy, shows
  // nothing), and Settings' "Connected to" line. null until the first connect attempt ends.
  const DISCONNECTED_BANNER_DELAY_MS = 5000;
  let serverConnected = null;
  let disconnectedBannerTimer = null;
  let stompReconnectPending = false; // a retry is waiting on stompReconnectTimer

  function setServerConnected(connected) {
    if (serverConnected === connected) return;
    const wasDisconnected = serverConnected === false;
    serverConnected = connected;
    updateServerConnStatus();
    clearTimeout(disconnectedBannerTimer);
    if (!connected) {
      disconnectedBannerTimer = setTimeout(() => showConnectionBanner('down'),
        DISCONNECTED_BANNER_DELAY_MS);
    } else if (wasDisconnected && document.getElementById('connectionBanner')) {
      showConnectionBanner('restored');
      disconnectedBannerTimer = setTimeout(() => showConnectionBanner(null), 2000);
    }
    // Back after a drop: the server may have restarted with another license or mode.
    if (connected && wasDisconnected) recheckFreePlay();
  }

  /** Shows the connection banner: 'down', 'restored', or null to remove it. */
  function showConnectionBanner(kind) {
    let banner = document.getElementById('connectionBanner');
    if (!kind) {
      banner?.remove();
      return;
    }
    if (!banner) {
      banner = document.createElement('div');
      banner.id = 'connectionBanner';
      banner.setAttribute('role', 'status');
      document.getElementById('app-shell').prepend(banner);
    }
    banner.className = `connection-banner ${kind}`;
    banner.textContent = kind === 'down'
      ? `Not connected to ${serverHostLabel()}. Reconnecting…`
      : `Connected to ${serverHostLabel()}`;
  }

  /** Reconnects now instead of at the next 3-second retry (e.g. back online, app reopened). */
  function reconnectSoon() {
    if (!stompReconnectPending) return; // connected, or a connect is already under way
    connectWebSocket();
  }

  /** Tries connecting again in 3 seconds. */
  function scheduleReconnect() {
    clearTimeout(stompReconnectTimer);
    stompReconnectPending = true;
    stompReconnectTimer = setTimeout(connectWebSocket, 3000);
  }
  window.addEventListener('online', reconnectSoon);
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState !== 'visible') return;
    reconnectSoon();
    recheckFreePlay();
  });

  // The STOMP and SockJS libraries come from a CDN (see index.html). When the app started with no
  // internet connection they never loaded, so they are loaded again before the next connect.
  let stompScriptsLoading = null;
  function loadStompScripts() {
    if (!stompScriptsLoading) {
      const load = src => new Promise((resolve, reject) => {
        const script = document.createElement('script');
        script.src = src;
        script.onload = resolve;
        script.onerror = () => { script.remove(); reject(new Error(`${src} did not load`)); };
        document.head.appendChild(script);
      });
      stompScriptsLoading = Promise.all([
        window.SockJS ? null : load('https://cdn.jsdelivr.net/npm/sockjs-client@1/dist/sockjs.min.js'),
        window.Stomp ? null : load('https://cdn.jsdelivr.net/npm/stompjs@2.3.3/lib/stomp.min.js'),
      ]).finally(() => { stompScriptsLoading = null; });
    }
    return stompScriptsLoading;
  }

  function connectWebSocket() {
    if (stompClient && stompClient.connected) return;
    clearTimeout(stompReconnectTimer);
    stompReconnectPending = false;
    if (!window.Stomp || !window.SockJS) {
      setServerConnected(false);
      if (!stompScriptsLoading) loadStompScripts().then(connectWebSocket, scheduleReconnect);
      return;
    }
    const client = Stomp.over(new SockJS(`${API_BASE}/ws`));
    stompClient = client;
    client.debug = () => {};
    const connectHeaders = state.token ? { token: state.token } : {};
    client.connect(connectHeaders, () => {
      if (stompClient === client) setServerConnected(true);
      subscribeToLocation();

      // User-specific updates — only fire for the logged-in user
      if (state.token) {
        client.subscribe('/user/queue/credits', (frame) => {
          const msg = JSON.parse(frame.body);
          // Balances are per location: only the selected location's is shown.
          if (msg.locationId != null && msg.locationId !== state.locationId) return;
          state.numCredits = msg.numCredits ?? 0;
          const widget = document.getElementById('creditsValue');
          if (widget) widget.textContent = creditsWidgetText(state.numCredits);
        });

        client.subscribe('/user/queue/recent-plays', (frame) => {
          const msg = JSON.parse(frame.body);
          // Recent plays are per location: ignore a song queued at another location.
          if (msg.locationId != null && msg.locationId !== state.locationId) return;
          const song = msg.song;
          if (!song) return;
          // One entry per song: a replayed song moves to the front instead of appearing twice.
          state.recentPlays = state.recentPlays.filter(
              s => !(s.albumId === song.albumId && s.songId === song.songId));
          state.recentPlays.unshift(song);
          if (state.recentPlays.length > 10) state.recentPlays.length = 10;
          const body = document.getElementById('recentPlaysBody');
          if (body) {
            body.innerHTML = renderSwipeableSongThumbs(state.recentPlays, 'rp');
            wireSwipeableClicks('recentPlaysBody', state.recentPlays, s => showSongPopup(s));
          }
        });
      }
    }, () => {
      // Only the current connection reconnects -- one replaced by reconnectWebSocket() stays closed.
      if (stompClient === client) {
        setServerConnected(false);
        scheduleReconnect();
      }
    });
  }

  /** Reopens the connection as whoever is now signed in (or no one). */
  function reconnectWebSocket() {
    const previous = stompClient;
    stompClient = null;
    locationSubscriptions = [];
    clearTimeout(stompReconnectTimer);
    if (previous) {
      try { previous.disconnect(() => {}); } catch { /* already closed */ }
    }
    connectWebSocket();
  }

  /** (Re)subscribes to the current location's queue and Now Playing topics. */
  function subscribeToLocation() {
    locationSubscriptions.forEach(sub => { try { sub.unsubscribe(); } catch { /* closed */ } });
    locationSubscriptions = [];
    if (!stompClient || !stompClient.connected || state.locationId == null) return;
    const topic = `/topic/location/${state.locationId}`;

    locationSubscriptions.push(stompClient.subscribe(`${topic}/now-playing`, (frame) => {
      activeSongQueueRefresh?.();
      if (streamToDeviceActive()) syncStreamToDevice();
      const widget = document.getElementById('nowPlayingWidget');
      if (!widget) return;
      const msg = JSON.parse(frame.body);
      setNowPlayingWidget(widget, msg.song);
    }));

    // The whole queue on every change, [] once it is empty -- keeps the "View Queue" button in
    // sync with whether there's anything queued, and the Song Queue screen (if showing) in sync
    // with the queue itself.
    locationSubscriptions.push(stompClient.subscribe(`${topic}/queue`, (frame) => {
      const queuedSongs = JSON.parse(frame.body) || [];
      state.queueHasSongs = queuedSongs.length > 0;
      updateViewQueueVisibility();
      activeSongQueueRefresh?.();
      if (streamPictureCard) setStreamPictureQueue(queuedSongs);
    }));
  }

  // ── Server unreachable at startup ───────────────────────────────────────
  // E.g. a Private Server URL that is a jukebox at home, used away from home. Without this check
  // every startup call waits for the network to give up and the screen stays blank, with no way
  // to reach Settings.

  /** True when the server answers at all (any HTTP status), within PROBE_TIMEOUT_MS. */
  async function probeServer() {
    try {
      await fetch(`${API_BASE}/api/server-info`,
        { cache: 'no-store', signal: timeoutSignal(PROBE_TIMEOUT_MS) });
      return true;
    } catch {
      return false;
    }
  }

  function renderConnecting() {
    contentPanel.innerHTML = `
      <div class="centered-view">
        <div class="auth-box server-status-box">
          <img class="server-status-logo" src="images/JLogo.png" alt="JukeANator">
          <div class="server-status-spinner" aria-hidden="true"></div>
          <p class="server-status-text" role="status">Connecting to ${escHtml(serverHostLabel())}…</p>
        </div>
      </div>`;
  }

  function renderServerUnreachable() {
    serverUnreachable = true;
    const privateServer = !!savedServerUrl();
    contentPanel.innerHTML = `
      <div class="centered-view">
        <div class="auth-box server-status-box">
          <h1>Can't Connect</h1>
          <p class="server-status-text">The JukeANator server ${escHtml(serverHostLabel())}
            cannot be reached.</p>
          <p class="server-status-hint">${privateServer
            ? 'If it is a jukebox at home or at a business, this device must be on the same '
              + 'network (Wi-Fi) as the jukebox.'
            : 'Check that this device is connected to the internet.'}</p>
          <button type="button" id="serverRetryBtn" class="auth-btn">Try Again</button>
          ${privateServer ? `<button type="button" id="serverDefaultBtn" class="auth-btn">
            Use ${escHtml(new URL(displayedServerUrl('')).host)}</button>` : ''}
          <button type="button" id="serverSettingsBtn" class="auth-btn">Change Server URL</button>
        </div>
      </div>`;
    document.getElementById('serverRetryBtn').addEventListener('click', async () => {
      renderConnecting();
      if (await probeServer()) window.location.reload(); // a full, normal start
      else renderServerUnreachable();
    });
    document.getElementById('serverDefaultBtn')?.addEventListener('click', () => {
      // Accounts belong to each server, so this signs out (without waiting on this server).
      switchServer(null);
    });
    document.getElementById('serverSettingsBtn').addEventListener('click', renderSettings);
  }

  // ── Init ────────────────────────────────────────────────────────────────
  (async () => {
    // Persistent sign-in: restore what the OS may have evicted from the WebView, and renew an
    // expired JWT before anything (including the websocket) uses it.
    await restoreAuthFromNative();
    if (await restoreSettingsFromNative()) {
      // The OS evicted localStorage's Private Server URL: start over against the saved server.
      window.location.reload();
      return;
    }
    renderConnecting();
    if (!await probeServer()) {
      renderServerUnreachable();
      return;
    }
    if (state.token && jwtExpiringSoon(state.token)) {
      const renewed = state.refreshToken ? await refreshSession() : false;
      // Refused, or never kept: the saved sign-in is dead (e.g. restored from an old backup, or
      // left over from a session without "Keep me signed in"). Start signed out on Home rather
      // than on the sign-in screen. An unsent refresh (offline) keeps its token and is retried.
      if (!renewed && !state.refreshToken) clearAuth();
    }
    if (state.token) {
      // The public calls below ignore a token the server no longer accepts (e.g. its user was
      // removed), so check it here: a 401 now clears it quietly (see `starting` in api()).
      try {
        await api('/api/users/me');
      } catch {
        // Offline or server error: keep the sign-in; the first screen tries again.
      }
    }
    try {
      state.locationId = await api('/api/users/own-location-id');
    } catch {
      state.locationId = null;
    }
    try {
      state.currentLocation = await api('/api/users/own-location');
    } catch {
      state.currentLocation = null;
    }
    try {
      // Master's picker list; empty on standalone/slave — no list to pick from there.
      state.locations = await api('/api/locations') || [];
    } catch {
      state.locations = [];
    }
    if (!state.currentLocation) {
      const initial = defaultLocation(state.locations);
      if (initial) {
        state.currentLocation = initial;
        state.locationId = initial.locationId;
      }
    }
    await Promise.all([loadPricingConfig(), loadGeoFenceStatus(), loadServerInfo()]);
    // A verification link always opens the sign-in screen, and a Recover Password link the Change
    // Password screen; otherwise a reload reopens the screen this history entry was on (see
    // showHistoryEntry), or the Music tab on a first visit.
    const startParams = new URLSearchParams(window.location.search);
    const fromEmailLink = startParams.has('verify') || startParams.has('reset');
    starting = false;
    if (fromEmailLink || !restoreHistoryOnLoad()) renderMain('music');
    if (!handlePasswordResetRedirect()) handleVerificationRedirect();
    connectWebSocket();
    updateStreamToDevice();
  })();
})();
