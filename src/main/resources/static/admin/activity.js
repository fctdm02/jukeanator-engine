// User activity administration page. Shares the Web/Mobile UI's sign-in like licenses.js: the JWT
// is kept in localStorage under "jwt". Every value shown comes from the server and much of it from
// anonymous visitors (search text, User-Agent), so it is always inserted as text, never as HTML.
(function () {
  'use strict';

  const API = '/api/admin/activity';
  const $ = (id) => document.getElementById(id);

  const SOURCE_LABELS = {
    SWING_UI: 'Onsite jukebox',
    WEB: 'Web',
    MOBILE_APP: 'Mobile app',
    MOBILE_WEB: 'Web/mobile',
  };

  const TYPE_LABELS = {
    TAB_NAVIGATION: 'Tab',
    PAGE_NAVIGATION: 'Page',
    SEARCH_QUERY: 'Search',
    SEARCH_RESULT_CLICK: 'Search Result',
    ARTIST_VIEWED: 'Artist viewed',
    ALBUM_VIEWED: 'Album viewed',
    GENRE_VIEWED: 'Genre viewed',
    QUEUE_SONG_ADDED: 'Song queued',
    QUEUE_PRIORITY_SONG_ADDED: 'Priority song queued',
    QUEUE_SONG_REMOVED: 'Song removed from queue',
    QUEUE_SONG_MOVED_UP: 'Song moved up',
    QUEUE_SONG_MOVED_DOWN: 'Song moved down',
    QUEUE_FLUSHED: 'Queue flushed',
    HOME_VIEWED: 'Home screen',
    SIGN_IN: 'Signed in',
    ACCOUNT_REGISTERED: 'Registered',
  };

  function token() {
    try { return localStorage.getItem('jwt'); } catch (e) { return null; }
  }

  let sessionToken = token();

  function setAuth(auth) {
    try {
      localStorage.setItem('jwt', auth.token);
      localStorage.setItem('role', auth.role);
      localStorage.setItem('emailAddress', auth.emailAddress);
    } catch (e) { /* storage unavailable: session-only sign-in */ }
    sessionToken = auth.token;
  }

  function clearAuth() {
    try {
      localStorage.removeItem('jwt');
      localStorage.removeItem('role');
      localStorage.removeItem('emailAddress');
    } catch (e) { /* ignore */ }
    sessionToken = null;
  }

  async function api(path, method, payload) {
    const headers = { 'Content-Type': 'application/json' };
    if (sessionToken) headers.Authorization = 'Bearer ' + sessionToken;
    const options = { headers };
    if (method) options.method = method;
    if (payload !== undefined) options.body = JSON.stringify(payload);
    const res = await fetch(path, options);
    if (res.status === 401) {
      clearAuth();
      showLogin('Your session has expired. Please sign in again.');
      throw new Error('Not signed in');
    }
    if (res.status === 403) throw new Error('This account is not an administrator.');
    const text = await res.text();
    let body = null;
    try { body = text ? JSON.parse(text) : null; } catch (e) { /* not JSON */ }
    if (!res.ok) throw new Error((body && (body.message || body.error)) || ('HTTP ' + res.status));
    return body;
  }

  function el(tag, props = {}, ...children) {
    const node = document.createElement(tag);
    for (const [k, v] of Object.entries(props)) {
      if (k === 'class') node.className = v;
      else if (k.startsWith('on')) node.addEventListener(k.slice(2), v);
      else node.setAttribute(k, v);
    }
    for (const c of children) {
      if (c == null) continue;
      node.append(c instanceof Node ? c : document.createTextNode(String(c)));
    }
    return node;
  }

  function fmt(instant) {
    return instant ? new Date(instant).toLocaleString() : '';
  }

  /** A datetime-local value (local time) as an ISO instant, or '' when empty. */
  function toInstant(localValue) {
    if (!localValue) return '';
    const date = new Date(localValue);
    return Number.isNaN(date.getTime()) ? '' : date.toISOString();
  }

  /** "Chrome on Android" style summary of a User-Agent header. */
  function describeDevice(ua) {
    if (!ua) return '';
    let os = '';
    if (/iPhone|iPad|iPod/.test(ua)) os = /iPad/.test(ua) ? 'iPad' : 'iPhone';
    else if (/Android/.test(ua)) os = 'Android';
    else if (/Windows/.test(ua)) os = 'Windows';
    else if (/Mac OS X|Macintosh/.test(ua)) os = 'Mac';
    else if (/CrOS/.test(ua)) os = 'ChromeOS';
    else if (/Linux/.test(ua)) os = 'Linux';
    let browser = '';
    if (/Edg\//.test(ua)) browser = 'Edge';
    else if (/OPR\/|Opera/.test(ua)) browser = 'Opera';
    else if (/SamsungBrowser/.test(ua)) browser = 'Samsung Internet';
    else if (/Firefox\/|FxiOS/.test(ua)) browser = 'Firefox';
    else if (/Chrome\/|CriOS/.test(ua)) browser = /; wv\)/.test(ua) ? 'WebView' : 'Chrome';
    else if (/Safari\//.test(ua)) browser = 'Safari';
    else if (/AppleWebKit/.test(ua)) browser = 'WebView';
    if (/bot|crawler|spider|curl|wget|python|java\//i.test(ua)) browser = 'Bot/script';
    if (browser && os) return browser + ' on ' + os;
    return browser || os || ua.slice(0, 40);
  }

  // Onsite jukebox tab names (as recorded) and the screens they open.
  const TAB_SCREENS = {
    HOME: 'Home Screen',
    SEARCH: 'Search Screen',
    'HOT HERE': 'Hot Here Screen',
    HOT_HERE: 'Hot Here Screen',
    GENRES: 'Genres Screen',
    QUEUE: 'Queue Screen',
  };

  /** "HOT_HERE" / "HOT HERE" as "Hot Here". */
  function titleCase(text) {
    return String(text).toLowerCase().split(/[\s_]+/).filter(Boolean)
      .map((w) => w.charAt(0).toUpperCase() + w.slice(1)).join(' ');
  }

  /**
   * The Details column: just the search text, or the name of the artist, album or genre viewed
   * (the Activity column already says which); the id only when the name is unknown.
   */
  function describeDetails(type, details) {
    if (!details) return '';
    switch (type) {
      case 'SEARCH_QUERY':
        if (details.query != null) return String(details.query);
        break;
      case 'ARTIST_VIEWED':
        if (details.artistName != null) return String(details.artistName);
        if (details.artistId != null) return 'artist #' + details.artistId;
        break;
      case 'ALBUM_VIEWED':
        if (details.albumName != null) return String(details.albumName);
        if (details.albumId != null) return 'album #' + details.albumId;
        break;
      case 'GENRE_VIEWED':
        if (details.genreName != null) return String(details.genreName);
        if (details.genreId != null) return 'genre #' + details.genreId;
        break;
      case 'TAB_NAVIGATION':
        if (details.tabName != null) {
          return TAB_SCREENS[details.tabName] || titleCase(details.tabName) + ' Screen';
        }
        break;
      default:
        break;
    }
    const parts = [];
    if (details.query != null) parts.push(details.query);
    if (details.artistName != null) parts.push('artist ' + details.artistName);
    if (details.artistId != null && details.artistName == null) parts.push('artist #' + details.artistId);
    if (details.albumName != null) parts.push('album ' + details.albumName);
    if (details.albumId != null && details.albumName == null) parts.push('album #' + details.albumId);
    if (details.songId != null) parts.push('song #' + details.songId);
    for (const [k, v] of Object.entries(details)) {
      if (['query', 'artistName', 'artistId', 'albumName', 'albumId', 'songId'].includes(k)) continue;
      parts.push(k + ': ' + (typeof v === 'object' ? JSON.stringify(v) : v));
    }
    return parts.join(', ');
  }

  // ------------------------------------------------------------------ views

  function showLogin(message) {
    $('adminView').hidden = true;
    $('loginView').hidden = false;
    $('loginError').textContent = message || '';
    $('who').textContent = '';
  }

  function showAdmin() {
    $('loginView').hidden = true;
    $('adminView').hidden = false;
    let email = '';
    try { email = localStorage.getItem('emailAddress') || ''; } catch (e) { /* ignore */ }
    $('who').replaceChildren(email + ' ',
      el('button', { type: 'button', onclick: () => { clearAuth(); showLogin(); } }, 'Sign out'));
    loadLocations();
    loadExclusions();
    search();
  }

  /** "a, b\nc" as ['a', 'b', 'c']. */
  function splitList(text) {
    return text.split(/[\s,;]+/).map((s) => s.trim()).filter(Boolean);
  }

  function showExclusions(exclusions) {
    $('exUsers').value = (exclusions.usernames || []).join(', ');
    $('exIps').value = (exclusions.clientAddresses || []).join(', ');
  }

  async function loadExclusions() {
    try {
      showExclusions(await api(API + '/exclusions'));
    } catch (e) {
      $('exclusionStatus').textContent = 'Could not load the exclusion list: ' + e.message;
    }
  }

  async function saveExclusions() {
    $('exclusionStatus').textContent = 'Saving...';
    try {
      showExclusions(await api(API + '/exclusions', 'PUT', {
        usernames: splitList($('exUsers').value),
        clientAddresses: splitList($('exIps').value),
      }));
      $('exclusionStatus').textContent = 'Saved.';
      search();
    } catch (e) {
      $('exclusionStatus').textContent = e.message;
    }
  }

  /** Hide internal activity applies unless the search is already narrowed to a user or IP. */
  function hidingInternal() {
    return $('fHideInternal').checked && !$('fUser').value.trim() && !$('fIp').value.trim();
  }

  async function loadLocations() {
    try {
      const locations = await api(API + '/locations');
      const select = $('fLocation');
      const current = select.value;
      select.replaceChildren(el('option', { value: '' }, 'All locations'),
        ...locations.map((l) => el('option', { value: String(l.locationId) },
          l.name + ' (#' + l.locationId + ')')));
      select.value = current;
    } catch (e) {
      /* the filter just stays at "All locations" */
    }
  }

  function queryString() {
    const params = new URLSearchParams();
    const sources = [...document.querySelectorAll('input[name="source"]:checked')]
      .map((c) => c.value);
    // Nothing checked reads as everything, like the server does with no source.
    if (sources.length && sources.length < 4) params.set('source', sources.join(','));
    if ($('fUser').value.trim()) params.set('user', $('fUser').value.trim());
    if ($('fIp').value.trim()) params.set('ip', $('fIp').value.trim());
    if ($('fLocation').value) params.set('locationId', $('fLocation').value);
    const from = toInstant($('fFrom').value);
    const to = toInstant($('fTo').value);
    if (from) params.set('from', from);
    if (to) params.set('to', to);
    params.set('limit', $('fLimit').value);
    params.set('resolveHosts', $('fHosts').checked ? 'true' : 'false');
    params.set('hideInternal', hidingInternal() ? 'true' : 'false');
    return params.toString();
  }

  let searchSeq = 0;

  async function search() {
    $('adminError').textContent = '';
    $('summary').textContent = 'Loading...';
    const seq = ++searchSeq;
    try {
      const rows = await api(API + '?' + queryString());
      if (seq !== searchSeq) return; // a newer search is already under way
      render(rows);
    } catch (e) {
      if (seq !== searchSeq) return;
      $('summary').textContent = '';
      $('adminError').textContent = e.message;
    }
  }

  function filterOn(inputId, value) {
    $(inputId).value = value;
    search();
  }

  function render(rows) {
    const users = new Set(rows.filter((r) => r.signedIn).map((r) => r.username));
    const addresses = new Set(rows.filter((r) => r.clientAddress).map((r) => r.clientAddress));
    const anonymous = rows.filter((r) => r.source !== 'SWING_UI' && !r.signedIn).length;
    $('summary').textContent = rows.length + ' record(s) shown, newest first  |  '
      + users.size + ' signed-in user(s)  |  ' + addresses.size + ' IP address(es)  |  '
      + anonymous + ' anonymous web/app record(s)'
      + (hidingInternal() ? '  |  internal activity hidden' : '');

    if (!rows.length) {
      $('results').replaceChildren(el('p', { class: 'hint' }, 'No activity found.'));
      return;
    }

    const header = el('tr', {}, ...['Time', 'Source', 'User', 'Location', 'Activity', 'Details',
      'Device', 'IP address', 'Hostname'].map((h) => el('th', {}, h)));

    const body = rows.map((r) => {
      let userCell;
      if (r.source === 'SWING_UI') {
        userCell = el('span', { class: 'muted' }, 'Jukebox patron');
      } else if (r.signedIn) {
        userCell = el('button', { type: 'button', class: 'link', title: 'Show only this user',
          onclick: () => filterOn('fUser', r.username) }, r.username);
      } else {
        userCell = el('span', { class: 'anonymous' }, 'anonymous');
      }
      const location = r.locationId == null ? ''
        : (r.locationName ? r.locationName + ' (#' + r.locationId + ')' : '#' + r.locationId);
      const ipCell = r.clientAddress
        ? el('button', { type: 'button', class: 'link', title: 'Show only this IP address',
          onclick: () => filterOn('fIp', r.clientAddress) }, r.clientAddress)
        : '';
      return el('tr', {},
        el('td', {}, fmt(r.occurredAt)),
        el('td', {}, el('span', { class: 'badge ' + r.source },
          SOURCE_LABELS[r.source] || r.source)),
        el('td', {}, userCell),
        el('td', {}, location),
        el('td', {}, TYPE_LABELS[r.activityType] || r.activityType),
        el('td', { class: 'details' }, describeDetails(r.activityType, r.details)),
        el('td', { class: 'device', title: r.userAgent || '' }, describeDevice(r.userAgent)),
        el('td', {}, ipCell),
        el('td', {}, r.clientHost || ''));
    });

    $('results').replaceChildren(el('div', { class: 'table-wrap' },
      el('table', { class: 'activity' }, el('thead', {}, header), el('tbody', {}, ...body))));
  }

  function resetFilters() {
    document.querySelectorAll('input[name="source"]').forEach((c) => { c.checked = true; });
    ['fUser', 'fIp', 'fLocation', 'fFrom', 'fTo'].forEach((id) => { $(id).value = ''; });
    $('fLimit').value = '200';
    $('fHosts').checked = true;
    $('fHideInternal').checked = true;
    search();
  }

  // ------------------------------------------------------------------ wiring

  $('loginForm').addEventListener('submit', async (event) => {
    event.preventDefault();
    $('loginError').textContent = '';
    try {
      const res = await fetch('/api/users/login', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ emailAddress: $('loginEmail').value,
          password: $('loginPassword').value, rememberMe: false, clientType: 'WEB' }),
      });
      const text = await res.text();
      let body = null;
      try { body = text ? JSON.parse(text) : null; } catch (e) { /* not JSON */ }
      if (!res.ok) throw new Error((body && body.message) || 'Sign-in failed.');
      setAuth(body);
      showAdmin();
    } catch (e) {
      $('loginError').textContent = e.message;
    }
  });

  $('filterForm').addEventListener('submit', (event) => { event.preventDefault(); search(); });
  $('resetBtn').addEventListener('click', resetFilters);
  $('fHideInternal').addEventListener('change', search);
  $('saveExclusionsBtn').addEventListener('click', saveExclusions);

  if (sessionToken) showAdmin(); else showLogin();
})();
