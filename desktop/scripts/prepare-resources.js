#!/usr/bin/env node
/*
 * Builds everything the Electron app bundles into resources/:
 *   - wraith-injector.jar   (the backend: engine + BridgeServer)
 *   - wraith-agent.jar      (the injected payload)
 *   - jre/                  (a minimal jlinked Java 21 runtime: java.base + jdk.attach)
 *
 * Run automatically by `npm start` / `npm run dist`. Needs a JDK 21 (JAVA_HOME set, or jlink on PATH).
 */
'use strict';
const { spawnSync } = require('child_process');
const fs = require('fs');
const path = require('path');

const DESKTOP = path.resolve(__dirname, '..');
const ROOT = path.resolve(DESKTOP, '..');
const RES = path.join(DESKTOP, 'resources');
const isWin = process.platform === 'win32';

function run(cmd, args, cwd) {
  console.log('> ' + cmd + ' ' + args.join(' '));
  const r = spawnSync(cmd, args, { stdio: 'inherit', cwd: cwd || ROOT });
  if (r.error) throw r.error;
  if (r.status !== 0) throw new Error(cmd + ' exited with ' + r.status);
}

function toolFromJavaHome(tool) {
  const exe = isWin ? tool + '.exe' : tool;
  if (process.env.JAVA_HOME) {
    const p = path.join(process.env.JAVA_HOME, 'bin', exe);
    if (fs.existsSync(p)) return p;
  }
  return exe; // fall back to PATH
}

function findJar(moduleDir, prefix) {
  const libs = path.join(ROOT, moduleDir, 'build', 'libs');
  const re = new RegExp('^' + prefix + '-.*\\.jar$');
  const jars = fs.readdirSync(libs).filter(f => re.test(f) && !f.endsWith('-sources.jar')).sort();
  if (!jars.length) throw new Error('No ' + prefix + ' jar found in ' + libs);
  return path.join(libs, jars[jars.length - 1]);
}

// 1) Build the Java jars (pure JDK; no network beyond Gradle itself).
const gradlew = path.join(ROOT, isWin ? 'gradlew.bat' : 'gradlew');
run(gradlew, [':injector:jar', ':agent:jar']);

// 2) Copy the jars into resources/ under stable names.
fs.mkdirSync(RES, { recursive: true });
fs.copyFileSync(findJar('injector', 'injector'), path.join(RES, 'wraith-injector.jar'));
fs.copyFileSync(findJar('agent', 'wraith-agent'), path.join(RES, 'wraith-agent.jar'));
console.log('Copied wraith-injector.jar and wraith-agent.jar into resources/.');

// 2b) Native attach library (primary injector path). Prebuilt and committed so building the app needs
// no C++ toolchain. If it's missing the app still works — it falls back to the Java Attach API
// automatically. We always ship the Windows DLL (the packaged target) and, when present, also copy the
// host platform's library so a dev `npm start` on Linux/macOS uses the native path too.
const nativeLibs = [
  'wraith_attach.dll',                                                        // Windows (packaged)
  process.platform === 'linux' ? 'libwraith_attach.so' : null,               // Linux dev
  process.platform === 'darwin' ? 'libwraith_attach.dylib' : null            // macOS dev
].filter(Boolean);
let copiedNative = false;
for (const lib of nativeLibs) {
  const src = path.join(ROOT, 'native', 'prebuilt', lib);
  if (fs.existsSync(src)) {
    fs.copyFileSync(src, path.join(RES, lib));
    console.log('Copied ' + lib + ' (native attach) into resources/.');
    copiedNative = true;
  }
}
if (!copiedNative) {
  console.warn('NOTE: no native attach library found in native/prebuilt/; the app will use the Attach API.');
}

// 3) jlink a minimal runtime for the backend.
const jlink = toolFromJavaHome('jlink');
const jreOut = path.join(RES, 'jre');
fs.rmSync(jreOut, { recursive: true, force: true });
const jlinkArgs = ['--add-modules', 'java.base,jdk.attach,java.logging,java.management',
  '--output', jreOut, '--no-header-files', '--no-man-pages', '--strip-debug'];
// Prefer the JDK 21 zip compression; fall back to the legacy flag if this jlink rejects it.
let r = spawnSync(jlink, jlinkArgs.concat(['--compress=zip-6']), { stdio: 'inherit', cwd: DESKTOP });
if (r.status !== 0) {
  fs.rmSync(jreOut, { recursive: true, force: true });
  run(jlink, jlinkArgs.concat(['--compress=2']), DESKTOP);
}
console.log('Built minimal JRE at resources/jre.');
console.log('Resources ready.');
