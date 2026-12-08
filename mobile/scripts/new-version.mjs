// Sets the version numbers for a new release of the iOS and Android apps, so they are never edited
// by hand (step 2 of "Before either platform" in docs/MobileApp.md):
//
// - mobile/android/app/build.gradle: versionCode + 1, and versionName = the new version
// - mobile/ios/App/App.xcodeproj/project.pbxproj: both MARKETING_VERSION lines = the new version
//
// CURRENT_PROJECT_VERSION (the iOS build number) is left alone: Codemagic sets it. The web UI
// version (src/main/resources/static/app/js/version.js) is separate and set by the production
// deploy.
//
// Usage (from the mobile folder):
//   npm run new-version            raises the last part of the version, e.g. 1.0.4 to 1.0.5
//   npm run new-version 1.1.0      uses the given version instead
//   npm run new-version -- --dry-run   shows what would change, without writing
//
// Running it a second time before committing would skip a version, so it refuses when the files
// already differ from the last commit (pass --force to raise them again anyway). Everything else
// in both files, including their line endings, is left unchanged.

import { execFileSync } from 'node:child_process';
import { readFileSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const mobileDir = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const gradleFile = join(mobileDir, 'android', 'app', 'build.gradle');
const pbxprojFile = join(mobileDir, 'ios', 'App', 'App.xcodeproj', 'project.pbxproj');

const VERSION_CODE = /(\bversionCode\s+)(\d+)/;
const VERSION_NAME = /(\bversionName\s+")([^"]*)(")/;
const MARKETING_VERSION = /(\bMARKETING_VERSION = )([^;]*)(;)/g;
const SEMVER = /^\d+\.\d+\.\d+$/;

function fail(message) {
  console.error(`new-version: ${message}`);
  process.exit(1);
}

const args = process.argv.slice(2);
const dryRun = args.includes('--dry-run');
const force = args.includes('--force');
const unknown = args.filter((a) => a.startsWith('-') && a !== '--dry-run' && a !== '--force');
const positional = args.filter((a) => !a.startsWith('-'));
if (unknown.length || positional.length > 1) {
  fail(`unexpected arguments: ${args.join(' ')}. Usage: npm run new-version [x.y.z] [-- --dry-run]`);
}

/** Reads the version numbers from the two files' text. */
function readVersions(gradle, pbxproj) {
  const code = gradle.match(VERSION_CODE);
  const name = gradle.match(VERSION_NAME);
  const marketing = [...pbxproj.matchAll(MARKETING_VERSION)].map((m) => m[2].trim());
  if (!code) fail(`no versionCode found in ${gradleFile}`);
  if (!name) fail(`no versionName "..." found in ${gradleFile}`);
  if (marketing.length !== 2) {
    fail(`expected 2 MARKETING_VERSION lines (Debug and Release) in ${pbxprojFile}, found ${marketing.length}`);
  }
  return { versionCode: Number(code[2]), versionName: name[2], marketing };
}

/** The same file as of the last commit, or null when git cannot tell. */
function committedText(file) {
  try {
    const relative = file.slice(resolve(mobileDir, '..').length + 1).replace(/\\/g, '/');
    return execFileSync('git', ['show', `HEAD:${relative}`],
      { cwd: mobileDir, encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] });
  } catch {
    return null;
  }
}

const gradle = readFileSync(gradleFile, 'utf8');
const pbxproj = readFileSync(pbxprojFile, 'utf8');
const current = readVersions(gradle, pbxproj);

// Refuse a second raise of the same, still uncommitted release.
if (!force) {
  const gradleAtHead = committedText(gradleFile);
  const pbxprojAtHead = committedText(pbxprojFile);
  if (gradleAtHead !== null && pbxprojAtHead !== null) {
    const committed = readVersions(gradleAtHead, pbxprojAtHead);
    const changed = current.versionCode !== committed.versionCode
      || current.versionName !== committed.versionName
      || current.marketing.join() !== committed.marketing.join();
    if (changed) {
      console.log(`The version numbers were already changed since the last commit (versionCode ${committed.versionCode} to ${current.versionCode}, `
        + `version ${committed.versionName} to ${current.versionName}, iOS ${current.marketing.join(' / ')}). Nothing done.`);
      console.log('Commit them, or pass --force to raise them again (npm run new-version -- --force).');
      process.exit(0);
    }
  }
}

let newVersion = positional[0];
if (newVersion === undefined) {
  if (!SEMVER.test(current.versionName)) {
    fail(`the current versionName "${current.versionName}" is not x.y.z; give the new version, e.g. npm run new-version 1.1.0`);
  }
  const parts = current.versionName.split('.').map(Number);
  parts[2] += 1;
  newVersion = parts.join('.');
} else if (!SEMVER.test(newVersion)) {
  fail(`"${newVersion}" is not a version like 1.0.5`);
}
const newVersionCode = current.versionCode + 1;

const newGradle = gradle
  .replace(VERSION_CODE, `$1${newVersionCode}`)
  .replace(VERSION_NAME, `$1${newVersion}$3`);
const newPbxproj = pbxproj.replace(MARKETING_VERSION, `$1${newVersion}$3`);

console.log(`Android versionCode: ${current.versionCode} to ${newVersionCode}`);
console.log(`Android versionName: ${current.versionName} to ${newVersion}`);
console.log(`iOS MARKETING_VERSION (Debug, Release): ${current.marketing.join(', ')} to ${newVersion}, ${newVersion}`);
if (current.marketing.some((v) => v !== current.versionName)) {
  console.log('(The iOS and Android versions differed before; both now match.)');
}

if (dryRun) {
  console.log('Dry run: nothing written.');
} else {
  writeFileSync(gradleFile, newGradle);
  writeFileSync(pbxprojFile, newPbxproj);
  console.log(`Updated ${gradleFile}`);
  console.log(`Updated ${pbxprojFile}`);
}
