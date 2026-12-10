// Queue admin page (/queue_admin.html): view one location's song queue, move songs up/down,
// remove songs and flush the queue (Queue tab), and search the library and add songs without
// using credits (Search tab). Shares the Web/Mobile UI's sign-in like activity.js: the JWT is
// kept in localStorage under "jwt". Every action is admin-only on the server
// (/api/locations/*/song-queue/admin/** and flushQueue); song names come from the library and are
// always inserted as text, never as HTML.
(function () {
  'use strict';

  const LOCATION_KEY = 'queueAdminLocationId';
  const POLL_MS = 5000;
  const $ = (id) => document.getElementById(id);

  // ------------------------------------------------------------------ auth + api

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

  async function api(path, method = 'GET', payload) {
    const headers = { 'Content-Type': 'application/json' };
    if (sessionToken) headers.Authorization = 'Bearer ' + sessionToken;
    const options = { method, headers };
    if (payload !== undefined) options.body = JSON.stringify(payload);
    const res = await fetch(path, options);
    if (res.status === 401) {
      clearAuth();
      showLogin('Your session has expired. Please sign in again.');
      throw new Error('Not signed in');
    }
    if (res.status === 403) throw new Error('This account is not an administrator.');
    if (res.status === 503) throw new Error('This jukebox is offline right now.');
    const text = await res.text();
    let body = null;
    try { body = text ? JSON.parse(text) : null; } catch (e) { /* not JSON */ }
    if (res.status === 404) throw new Error((body && body.message) || 'Location not found.');
    if (!res.ok) throw new Error((body && (body.message || body.error)) || ('HTTP ' + res.status));
    return body;
  }

  function el(tag, props = {}, ...children) {
    const node = document.createElement(tag);
    for (const [k, v] of Object.entries(props)) {
      if (k === 'class') node.className = v;
      else if (k === 'disabled') node.disabled = !!v;
      else if (k.startsWith('on')) node.addEventListener(k.slice(2), v);
      else node.setAttribute(k, v);
    }
    for (const c of children) {
      if (c == null) continue;
      node.append(c instanceof Node ? c : document.createTextNode(String(c)));
    }
    return node;
  }

  // ------------------------------------------------------------------ state

  let locations = [];      // [{ locationId, name, online }]
  let locationId = null;   // the chosen location, or null until chosen
  let queue = [];          // the last SongQueueEntryDto list shown
  let busy = false;        // an action is in flight: skip polling so rows don't jump under it
  let pollTimer = null;

  const queuePath = (suffix) => '/api/locations/' + locationId + '/song-queue/' + suffix;

  // ------------------------------------------------------------------ views

  function showLogin(message) {
    stopPolling();
    $('adminView').hidden = true;
    $('loginView').hidden = false;
    $('loginError').textContent = message || '';
    $('who').textContent = '';
  }

  function showAdmin() {
    $('loginView').hidden = true;
    $('adminView').hidden = false;
    let email = '';
    let role = '';
    try {
      email = localStorage.getItem('emailAddress') || '';
      role = localStorage.getItem('role') || '';
    } catch (e) { /* ignore */ }
    $('who').replaceChildren(email + ' ',
      el('button', { type: 'button', onclick: () => { clearAuth(); showLogin(); } }, 'Sign out'));
    if (role && role !== 'ROLE_ADMIN') {
      $('adminError').textContent = 'This account is not an administrator.';
      return;
    }
    loadLocations();
  }

  /**
   * A standalone/slave jukebox has exactly one location of its own (/api/users/own-location); master
   * owns none and lists every location it serves (/api/locations).
   */
  async function loadLocations() {
    $('adminError').textContent = '';
    try {
      const own = await api('/api/users/own-location');
      if (own && own.locationId != null) {
        locations = [{ locationId: own.locationId, name: own.name, online: true }];
      } else {
        locations = (await api('/api/locations')) || [];
      }
    } catch (e) {
      $('adminError').textContent = 'Could not load locations: ' + e.message;
      return;
    }

    if (!locations.length) {
      $('adminError').textContent = 'No locations are available.';
      return;
    }

    if (locations.length === 1) {
      $('locationPicker').hidden = true;
      chooseLocation(locations[0].locationId);
      return;
    }

    let remembered = null;
    try { remembered = Number(localStorage.getItem(LOCATION_KEY)) || null; } catch (e) { /* ignore */ }
    const select = $('locationSelect');
    select.replaceChildren(el('option', { value: '' }, 'Choose a location...'),
      ...locations.map((l) => el('option', { value: String(l.locationId) },
        l.name + (l.online === false ? ' (offline)' : ''))));
    $('locationPicker').hidden = false;
    if (remembered && locations.some((l) => l.locationId === remembered)) {
      select.value = String(remembered);
      chooseLocation(remembered);
    } else {
      chooseLocation(null);
    }
  }

  function chooseLocation(id) {
    locationId = id;
    queue = [];
    $('queueList').replaceChildren();
    clearSearch();
    setStatus('');
    $('adminError').textContent = '';
    if (id == null) {
      $('locationName').textContent = '';
      $('locationView').hidden = true;
      stopPolling();
      return;
    }
    try { localStorage.setItem(LOCATION_KEY, String(id)); } catch (e) { /* ignore */ }
    const location = locations.find((l) => l.locationId === id);
    $('locationName').textContent = locations.length === 1 && location ? location.name : '';
    $('locationView').hidden = false;
    refresh();
    startPolling();
  }

  // ------------------------------------------------------------------ tabs + status

  function showTab(name) {
    const search = name === 'search';
    $('queueTab').setAttribute('aria-selected', String(!search));
    $('searchTab').setAttribute('aria-selected', String(search));
    $('queueView').hidden = search;
    $('searchView').hidden = !search;
    setStatus('');
    if (search) $('searchInput').focus();
    else refresh();
  }

  function setStatus(message, isError) {
    $('status').textContent = message || '';
    $('status').classList.toggle('error', !!isError);
  }

  // ------------------------------------------------------------------ queue

  function describeSong(song) {
    if (!song) return '';
    return (song.songName || 'Unknown song') + ' - ' + (song.artistName || 'Unknown artist');
  }

  async function refresh() {
    const id = locationId;
    if (id == null) return;
    try {
      const [songs, playing] = await Promise.all([
        api(queuePath('queuedSongs')),
        api('/api/locations/' + id + '/song-player/nowPlayingSong'),
      ]);
      if (id !== locationId) return; // the location changed while loading
      $('adminError').textContent = '';
      queue = songs || [];
      $('nowPlaying').textContent = playing ? describeSong(playing) : 'Nothing playing';
      render();
    } catch (e) {
      if (id !== locationId) return;
      $('adminError').textContent = e.message;
    }
  }

  function render() {
    $('queueCount').textContent = queue.length + (queue.length === 1 ? ' song' : ' songs') + ' in queue';
    $('flushBtn').disabled = busy || !queue.length;
    if (!queue.length) {
      $('queueList').replaceChildren(el('li', { class: 'hint' }, 'The queue is empty.'));
      return;
    }
    $('queueList').replaceChildren(...queue.map((entry, index) => {
      const song = entry.song || {};
      const meta = [song.artistName, song.albumName, entry.username].filter(Boolean).join('  |  ');
      return el('li', {},
        el('span', { class: 'pos' }, index + 1),
        el('div', { class: 'song' },
          el('div', { class: 'title', title: song.songName || '' }, song.songName || 'Unknown song'),
          el('div', { class: 'meta', title: meta }, meta)),
        el('span', { class: 'prio', title: 'Priority' }, 'P' + (entry.priority != null ? entry.priority : 0)),
        el('div', { class: 'row-actions' },
          el('button', { type: 'button', title: 'Move up', 'aria-label': 'Move up',
            disabled: busy || index === 0, onclick: () => change('moveSongUpInQueue', index) }, '▲'),
          el('button', { type: 'button', title: 'Move down', 'aria-label': 'Move down',
            disabled: busy || index === queue.length - 1,
            onclick: () => change('moveSongDownInQueue', index) }, '▼'),
          el('button', { type: 'button', class: 'danger', title: 'Remove', 'aria-label': 'Remove',
            disabled: busy, onclick: () => remove(index) }, '✕')));
    }));
  }

  async function runAction(action) {
    if (busy) return;
    busy = true;
    render();
    try {
      await action();
    } catch (e) {
      $('adminError').textContent = e.message;
    } finally {
      busy = false;
      await refresh();
    }
  }

  function change(command, index) {
    const song = queue[index] && queue[index].song;
    if (!song) return;
    return runAction(() => api(queuePath('admin/' + command), 'POST',
      { albumId: song.albumId, songId: song.songId, queuePosition: index }));
  }

  function remove(index) {
    const song = queue[index] && queue[index].song;
    if (!song) return;
    if (!confirm('Remove "' + describeSong(song) + '" from the queue?')) return;
    return runAction(() => api(queuePath('admin/removeSongFromQueue'), 'POST',
      { albumId: song.albumId, songId: song.songId, queuePosition: index }));
  }

  function flush() {
    if (!queue.length) return;
    if (!confirm('Flush all ' + queue.length + ' songs from the queue? This cannot be undone.')) return;
    return runAction(() => api(queuePath('flushQueue'), 'POST'));
  }

  // ------------------------------------------------------------------ search + add

  let searchTerm = '';
  let searchPage = 0;
  let searchShown = 0;
  let searchTotal = 0;
  let searchSeq = 0;

  function clearSearch() {
    searchTerm = '';
    searchPage = 0;
    searchShown = 0;
    searchTotal = 0;
    searchSeq++;
    $('searchResults').replaceChildren();
    $('searchSummary').textContent = '';
    $('moreBtn').hidden = true;
  }

  async function search(term) {
    clearSearch();
    searchTerm = term.trim();
    if (!searchTerm || locationId == null) return;
    $('searchSummary').textContent = 'Searching...';
    const seq = searchSeq;
    try {
      const totals = await api(libraryPath('search/totals') + '?searchFor='
        + encodeURIComponent(searchTerm));
      if (seq !== searchSeq) return;
      searchTotal = (totals && totals.numSongs) || 0;
      await loadSearchPage(seq);
    } catch (e) {
      if (seq !== searchSeq) return;
      $('searchSummary').textContent = '';
      setStatus(e.message, true);
    }
  }

  async function loadSearchPage(seq) {
    const result = await api(libraryPath('search') + '?searchFor='
      + encodeURIComponent(searchTerm) + '&songPage=' + searchPage);
    if (seq !== searchSeq) return;
    const songs = (result && result.songs) || [];
    searchShown += songs.length;
    searchPage++;
    $('searchResults').append(...songs.map(resultRow));
    $('searchSummary').textContent = searchTotal
      ? 'Showing ' + searchShown + ' of ' + searchTotal + ' song(s)'
      : 'No songs found.';
    $('moreBtn').hidden = !songs.length || searchShown >= searchTotal;
  }

  async function more() {
    const seq = searchSeq;
    $('moreBtn').disabled = true;
    try {
      await loadSearchPage(seq);
    } catch (e) {
      if (seq === searchSeq) setStatus(e.message, true);
    } finally {
      $('moreBtn').disabled = false;
    }
  }

  function resultRow(song) {
    const meta = [song.artistName, song.albumName].filter(Boolean).join('  |  ');
    const button = el('button', { type: 'button', class: 'add primary', title: 'Add to queue' },
      'Add');
    button.addEventListener('click', () => add(song, button));
    return el('li', {},
      el('div', { class: 'song' },
        el('div', { class: 'title', title: song.songName || '' }, song.songName || 'Unknown song'),
        el('div', { class: 'meta', title: meta }, meta)),
      el('div', { class: 'row-actions' }, button));
  }

  async function add(song, button) {
    const id = locationId;
    button.disabled = true;
    setStatus('');
    try {
      // priorityPlay is a primitive boolean on the server, so it must be sent; the server always
      // queues an admin add as a normal play at priority 1 anyway.
      await api(queuePath('admin/addSong'), 'POST',
        { albumId: song.albumId, songId: song.songId, priority: 1, priorityPlay: false });
      if (id !== locationId) return;
      setStatus('Added "' + describeSong(song) + '" to the queue.');
      button.textContent = 'Added';
      refresh();
    } catch (e) {
      if (id !== locationId) return;
      setStatus(e.message, true);
      button.disabled = false;
    }
  }

  const libraryPath = (suffix) => '/api/locations/' + locationId + '/song-library/' + suffix;

  // ------------------------------------------------------------------ polling

  function startPolling() {
    stopPolling();
    pollTimer = setInterval(() => {
      if (!busy && !document.hidden) refresh();
    }, POLL_MS);
  }

  function stopPolling() {
    if (pollTimer) clearInterval(pollTimer);
    pollTimer = null;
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

  $('locationSelect').addEventListener('change', (event) => {
    chooseLocation(event.target.value ? Number(event.target.value) : null);
  });
  $('queueTab').addEventListener('click', () => showTab('queue'));
  $('searchTab').addEventListener('click', () => showTab('search'));
  $('searchForm').addEventListener('submit', (event) => {
    event.preventDefault();
    setStatus('');
    search($('searchInput').value);
  });
  $('moreBtn').addEventListener('click', more);
  $('refreshBtn').addEventListener('click', refresh);
  $('flushBtn').addEventListener('click', flush);
  document.addEventListener('visibilitychange', () => {
    if (!document.hidden && locationId != null) refresh();
  });

  if (sessionToken) showAdmin(); else showLogin();
})();
