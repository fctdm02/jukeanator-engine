# Persistent Sign-in (Refresh Tokens)

## Problem

Login used to return only a JWT valid for 24 hours (`app.jwt.expiration-ms`). After it expired, the next API call got a 401, the Web/Mobile UI cleared everything it had stored (including the email address) and showed a blank login screen. Mobile patrons therefore had to sign in again almost every time they opened the app.

## Design

- Login can also return a long-lived, single-use **refresh token**. The client keeps it, and when the JWT expires it exchanges the refresh token for a new JWT and a new refresh token. The patron never sees the login screen.
- The mobile app always asks for a refresh token. The website asks only when the patron checks **Keep me signed in** on the login form, since a browser may be shared.
- Each refresh token lasts `app.jwt.refresh-token-ttl` (default `365d`) from its last use. A patron is therefore signed out only after a year without opening the app, an explicit Log Out, a password change made on another device, or account deletion.
- Only the SHA-256 (hex) of each refresh token is stored, like the email verification token. The raw token exists only on the device.
- Each user keeps at most 10 signed-in devices (`UserEntity.MAX_REFRESH_TOKENS`). The least recently used one is signed out when an 11th signs in. Expired tokens are dropped whenever the user signs in on another device.
- The JWT stays at 24 hours, so a revoked refresh token stops working immediately, while a JWT already issued from it remains valid until its own expiry.

## Storage

Refresh tokens live on the user aggregate (`UserEntity.refreshTokens`, an `@ElementCollection` of the `RefreshToken` embeddable), so they are cached and stored with the rest of the user like the search history.

- JPA repository: table `user_refresh_token` (migration `V4__user_refresh_token.sql`).
- Filesystem repository: `refreshTokens` in each user of the user list JSON (`RefreshTokenDto`). A user file written before this feature has none.

## API

- `POST /api/users/login` and `POST /api/users/register`: optional body fields `rememberMe` (boolean) and `clientType` (`APP` or `WEB`). The response gains `refreshToken`, which is null unless `rememberMe` was true.
- `POST /api/users/refresh` with body `{refreshToken}` (no JWT needed): returns a new login response with a new JWT and a new refresh token. The presented token is consumed. It gives 401 for an unknown, used or expired token, or a closed or unverified account.
- `POST /api/users/logout` with body `{refreshToken}` (no JWT needed): revokes that token. It always returns 204.
- `POST /api/users/change-password`: optional body field `currentRefreshToken`. Every other refresh token of the user is revoked, which signs out every other device.

## Client (Web/Mobile UI, `app.js`)

- The refresh token is kept in localStorage under `refreshToken`. In the native app the whole sign-in is also mirrored to Capacitor Preferences (key `jukeanatorAuth`), because iOS and Android may evict a WebView's localStorage. It is restored from there at startup.
- At startup, an expired JWT is refreshed before the first call and before the websocket connects.
- On a 401, `api()` refreshes once (concurrent 401s share one refresh request) and retries the call. If the refresh is refused, the patron is signed out and sees the login screen. If the refresh could not be sent (offline, server down), the patron stays signed in and the next call tries again.
- The last email address used to sign in is kept under `lastLoginEmail` and prefills the login form, even after Log Out. Deleting the account removes it.
- The login email field uses `autocomplete="username"`, so password managers and iOS/Android autofill pair it with the password field.

## Mobile packaging

The app depends on the official `@capacitor/preferences` plugin (`mobile/package.json`). After pulling this change, run `npm.cmd install` and then `npm.cmd run sync` in `mobile/` (not `cap sync` alone, which would package the old web UI), and commit `mobile/package.json`, the updated `mobile/package-lock.json` and the regenerated native project files (including the iOS `Package.swift` used by the Codemagic build). The lock file matters because Codemagic runs `npm ci`, which installs exactly what it lists: without the updated lock file the iPhone build fails or leaves the plugin out. Without the plugin, the app still works using localStorage only.
