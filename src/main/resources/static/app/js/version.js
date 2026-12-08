// The Web/Mobile UI version (major.minor.patch.build), shown on My Account as "Help (version)".
// This is the single source for it: the website serves this file as is, and mobile/scripts/
// sync-web.mjs copies it into the iOS and Android apps.
//
// Each production deploy adds 1 to the build number (the last part) before building: see
// deploy/bump-ui-version.ps1, run by deploy/deploy-prod.ps1 and by the Maven prod profile. Change
// major.minor.patch by hand. Commit this file with the deployed changes, so the next Codemagic
// build of the mobile apps shows the same version.
window.JUKEANATOR_UI_VERSION = '1.0.0.1';
