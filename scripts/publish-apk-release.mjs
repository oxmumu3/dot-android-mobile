#!/usr/bin/env node

import { createHash } from 'node:crypto';
import { execFileSync, spawnSync } from 'node:child_process';
import { createReadStream, existsSync, mkdirSync, copyFileSync, mkdtempSync, rmSync, statSync } from 'node:fs';
import fs from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

export const DEFAULT_REPO = 'oxmumu3/dsh-project-companion';
export const EVERGREEN_ASSET_NAME = 'DSH-Dot-android.apk';
export const EXPECTED_CERT_SHA256 = 'ae67d8797124c01c437822a2c7918701ce1019f98c80ed337bd25bbcc40e448f';
export const DEFAULT_JAVA_HOME = '/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home';
export const DEFAULT_ANDROID_HOME = path.join(os.homedir(), 'Library', 'Android', 'sdk');
export const DEFAULT_REPO_ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
export const DEFAULT_ARCHIVE_DIR = process.env.DOT_ANDROID_ARCHIVE_DIR || path.join(DEFAULT_REPO_ROOT, 'dist', 'releases');
export const LEGACY_V1_ARCHIVE_DIR = process.env.DOT_LEGACY_ARCHIVE_DIR || '';
export const DEFAULT_APK_LEDGER_PATH = process.env.DOT_APK_LEDGER_PATH || '';

export function versionedAssetName(versionName) {
  return `DSH-Dot-v${versionName}-android-release.apk`;
}

export function parseGradleVersion(gradleText) {
  const nameMatch = gradleText.match(/\bversionName\s*=\s*"([^"]+)"/);
  const codeMatch = gradleText.match(/\bversionCode\s*=\s*(\d+)/);
  if (!nameMatch) {
    throw new Error('Could not parse versionName from app/build.gradle.kts');
  }
  return {
    versionName: nameMatch[1].trim(),
    versionCode: codeMatch ? Number.parseInt(codeMatch[1], 10) : null,
  };
}

export function formatSizeMb(bytes) {
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

export function normalizeNewlines(text) {
  return String(text ?? '').replace(/\r\n/g, '\n');
}

export function mergeAndroidReleaseTitle(existingName, tagName, versionName) {
  const cleanName = String(existingName ?? '').trim();
  const suffix = `Android v${versionName} 安装包`;
  if (!cleanName) {
    return `${tagName} · ${suffix}`;
  }
  const existingPattern = /(\s*(?:\+|·)\s*Android\s+v[^\s]+\s*安装包)\s*$/;
  if (existingPattern.test(cleanName)) {
    return cleanName.replace(existingPattern, (match) => {
      const separator = match.trimStart().startsWith('+') ? ' + ' : ' · ';
      return `${separator}${suffix}`;
    });
  }
  return `${cleanName} + ${suffix}`;
}

export function buildDesktopPluginInstallSection() {
  return [
    '### 桌面端 DSH Dot 插件安装方式',
    '```text',
    '1. 在 DeepSeek Harness 新建会话，点顶部「标准模式」下拉，切到「创造模式」。',
    '2. 复制下面这句话发给 Agent，弹出授权时点「允许」：',
    '请通过插件管理器，从 npm 官方源安装并启用 @oxmumu3/dsh-project-companion@latest。完成后请核对版本和启用状态，再带我打开左侧「DSH Dot」。',
    '（也可以在「插件 -> 添加插件」直接填入 @oxmumu3/dsh-project-companion@latest 安装并启用。）',
    '开源仓库与图文说明（觉得有帮助欢迎点个 Star）：',
    'https://github.com/oxmumu3/dsh-project-companion',
    '```',
  ].join('\n');
}

export function buildAndroidDownloadSection({ versionName, sizeMb, sha256, repo = DEFAULT_REPO }) {
  return [
    `### 手机端下载（Android v${versionName}）`,
    `- **安装包直链**：[${EVERGREEN_ASSET_NAME}](https://github.com/${repo}/releases/latest/download/${EVERGREEN_ASSET_NAME})（\`${sizeMb}\` · Android 9.0+ · Zero-GMS，国产系统开箱可用）`,
    `- **SHA-256**：\`${sha256}\``,
    '- **安装提示**：微信内请点右上角 `⋯` 选择「在浏览器打开」下载；国产手机若提示未经过应用商店检测，选择「继续安装」即可。',
  ].join('\n');
}

export function mergeAndroidReleaseBody(existingBody, { versionName, sizeMb, sha256, repo = DEFAULT_REPO }) {
  const normalized = normalizeNewlines(existingBody).trim();
  const androidSection = buildAndroidDownloadSection({ versionName, sizeMb, sha256, repo });
  const desktopSectionHeading = '### 桌面端 DSH Dot 插件安装方式';

  const androidHeadingRegex = /(?:^|\n)### 手机端下载（Android [^）\n]*）[\s\S]*?(?=\n### |\s*$)/;
  const hadAndroidSection = androidHeadingRegex.test(normalized);
  let bodyWithoutAndroid = normalized
    .replace(androidHeadingRegex, '')
    .replace(/\n{3,}/g, '\n\n')
    .trim();

  const desktopIdx = bodyWithoutAndroid.indexOf(desktopSectionHeading);
  if (desktopIdx !== -1) {
    const beforeDesktop = bodyWithoutAndroid.slice(0, desktopIdx).trimEnd();
    const fromDesktop = bodyWithoutAndroid.slice(desktopIdx).trimStart();
    return [beforeDesktop, androidSection, fromDesktop].filter(Boolean).join('\n\n');
  }

  const parts = [];
  if (bodyWithoutAndroid) {
    parts.push(bodyWithoutAndroid);
  } else if (!hadAndroidSection) {
    parts.push('DSH Dot 桌面端与手机端同源协同发布。');
  }
  parts.push(androidSection);
  parts.push(buildDesktopPluginInstallSection());
  return parts.join('\n\n');
}

export function parseArgs(argv) {
  const opts = {
    build: false,
    syncLatest: false,
    verifyOnly: false,
    dryRun: false,
    force: false,
    apk: null,
    repo: DEFAULT_REPO,
    tag: 'latest',
    gradleFile: path.join(DEFAULT_REPO_ROOT, 'app', 'build.gradle.kts'),
    archiveDir: DEFAULT_ARCHIVE_DIR,
    help: false,
  };

  for (let i = 0; i < argv.length; i += 1) {
    const arg = argv[i];
    if (arg === '--build') {
      opts.build = true;
    } else if (arg === '--sync-latest') {
      opts.syncLatest = true;
    } else if (arg === '--verify-only') {
      opts.verifyOnly = true;
    } else if (arg === '--dry-run') {
      opts.dryRun = true;
    } else if (arg === '--force') {
      opts.force = true;
    } else if (arg === '--apk') {
      opts.apk = argv[++i];
      if (!opts.apk) throw new Error('--apk requires a path argument');
    } else if (arg === '--repo') {
      opts.repo = argv[++i];
      if (!opts.repo || !opts.repo.includes('/')) throw new Error('--repo must be owner/name');
    } else if (arg === '--tag') {
      opts.tag = argv[++i];
      if (!opts.tag) throw new Error('--tag requires a tag name');
    } else if (arg === '--gradle-file') {
      opts.gradleFile = argv[++i];
      if (!opts.gradleFile) throw new Error('--gradle-file requires a path');
    } else if (arg === '--archive-dir') {
      opts.archiveDir = argv[++i];
      if (!opts.archiveDir) throw new Error('--archive-dir requires a path');
    } else if (arg === '-h' || arg === '--help') {
      opts.help = true;
    } else {
      throw new Error(`Unknown argument: ${arg}`);
    }
  }

  if (opts.build && opts.verifyOnly) {
    throw new Error('--build cannot be combined with --verify-only');
  }

  return opts;
}

function printHelp() {
  console.log(`Usage: node scripts/publish-apk-release.mjs [options]

Options:
  --build          Run ./gradlew testDebugUnitTest lintDebug assembleRelease before publishing
  --sync-latest    Idempotent carry-forward sync for the latest GitHub Release
  --verify-only    Verify local APK cert + live public GitHub Release download without writing
  --dry-run        Print planned release changes and SHA-256 without mutating GitHub
  --force          Re-upload assets and update release notes even when sizes/text already match
  --apk <path>     Use a specific signed release APK path
  --repo <o/r>     Target GitHub repo (default: ${DEFAULT_REPO})
  --tag <tag>      Target Release tag or "latest" (default: latest)
  --help           Show this help text
`);
}

function buildToolchainEnv() {
  const javaHome = process.env.JAVA_HOME && existsSync(process.env.JAVA_HOME)
    ? process.env.JAVA_HOME
    : DEFAULT_JAVA_HOME;
  const androidHome = process.env.ANDROID_HOME && existsSync(process.env.ANDROID_HOME)
    ? process.env.ANDROID_HOME
    : (process.env.ANDROID_SDK_ROOT && existsSync(process.env.ANDROID_SDK_ROOT)
      ? process.env.ANDROID_SDK_ROOT
      : DEFAULT_ANDROID_HOME);
  const pathParts = [];
  if (existsSync(path.join(javaHome, 'bin'))) {
    pathParts.push(path.join(javaHome, 'bin'));
  }
  if (process.env.PATH) {
    pathParts.push(process.env.PATH);
  }
  return {
    ...process.env,
    JAVA_HOME: javaHome,
    ANDROID_HOME: androidHome,
    ANDROID_SDK_ROOT: androidHome,
    PATH: pathParts.join(path.delimiter),
  };
}

function compareSemverDesc(a, b) {
  const pa = a.split('.').map((n) => Number.parseInt(n, 10) || 0);
  const pb = b.split('.').map((n) => Number.parseInt(n, 10) || 0);
  const len = Math.max(pa.length, pb.length);
  for (let i = 0; i < len; i += 1) {
    const diff = (pb[i] ?? 0) - (pa[i] ?? 0);
    if (diff !== 0) return diff;
  }
  return b.localeCompare(a);
}

async function findApkSigner(androidHome) {
  const buildToolsDir = path.join(androidHome, 'build-tools');
  if (!existsSync(buildToolsDir)) {
    throw new Error(`Android build-tools directory not found at ${buildToolsDir}`);
  }
  const versions = (await fs.readdir(buildToolsDir))
    .filter((entry) => /^\d+\.\d+\.\d+/.test(entry))
    .sort(compareSemverDesc);

  for (const ver of versions) {
    const candidate = path.join(buildToolsDir, ver, 'apksigner');
    if (existsSync(candidate)) {
      return candidate;
    }
  }
  throw new Error(`apksigner binary not found under ${buildToolsDir}`);
}

async function verifyApkSignature(apkPath, env) {
  const apksigner = await findApkSigner(env.ANDROID_HOME);
  const res = spawnSync(apksigner, ['verify', '--print-certs', apkPath], {
    env,
    encoding: 'utf8',
  });
  if (res.status !== 0) {
    const detail = (res.stderr || res.stdout || '').trim();
    throw new Error(`apksigner verify failed for ${apkPath}: ${detail || `exit ${res.status}`}`);
  }
  const output = `${res.stdout || ''}\n${res.stderr || ''}`;
  const digestMatch = output.match(/Signer #1 certificate SHA-256 digest:\s*([a-f0-9]{64})/i);
  const dnMatch = output.match(/Signer #1 certificate DN:\s*(.+)/);
  if (!digestMatch) {
    throw new Error(`Could not extract Signer #1 SHA-256 digest from apksigner output`);
  }
  const certSha256 = digestMatch[1].toLowerCase();
  if (certSha256 !== EXPECTED_CERT_SHA256) {
    throw new Error(
      `Signing certificate mismatch! Expected ${EXPECTED_CERT_SHA256} (TECHBOOKS LTD), got ${certSha256}. Refusing to overwrite evergreen APK link to protect user in-place updates.`,
    );
  }
  return {
    apksigner,
    certSha256,
    certDn: dnMatch ? dnMatch[1].trim() : 'unknown',
  };
}

async function sha256File(filePath) {
  return new Promise((resolve, reject) => {
    const hash = createHash('sha256');
    const stream = createReadStream(filePath);
    stream.on('data', (chunk) => hash.update(chunk));
    stream.on('error', reject);
    stream.on('end', () => resolve(hash.digest('hex')));
  });
}

function readGitHubToken() {
  const out = execFileSync('git', ['credential', 'fill'], {
    input: 'protocol=https\nhost=github.com\n\n',
    encoding: 'utf8',
    stdio: ['pipe', 'pipe', 'pipe'],
  });
  for (const line of out.split(/\r?\n/)) {
    if (line.startsWith('password=')) {
      const token = line.slice('password='.length).trim();
      if (token) return token;
    }
  }
  throw new Error('git credential fill did not return a GitHub token for host=github.com');
}

function apiHeaders(token, extra = {}) {
  return {
    Accept: 'application/vnd.github+json',
    'X-GitHub-Api-Version': '2022-11-28',
    'User-Agent': 'dot-android-release-publisher/1.0',
    ...(token ? { Authorization: `Bearer ${token}` } : {}),
    ...extra,
  };
}

async function githubJson(url, { method = 'GET', token = null, body = null } = {}) {
  const res = await fetch(url, {
    method,
    headers: apiHeaders(token, body ? { 'Content-Type': 'application/json' } : {}),
    body: body ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  if (!res.ok) {
    throw new Error(`GitHub API ${method} ${url} failed (${res.status}): ${text.slice(0, 400)}`);
  }
  return text ? JSON.parse(text) : null;
}

async function fetchTargetRelease(repo, tag, token) {
  const endpoint = tag === 'latest'
    ? `https://api.github.com/repos/${repo}/releases/latest`
    : `https://api.github.com/repos/${repo}/releases/tags/${encodeURIComponent(tag)}`;
  return githubJson(endpoint, { token });
}

async function resolveApkPath({ opts, versionName, repoRoot, token }) {
  if (opts.apk) {
    const resolved = path.resolve(opts.apk);
    if (!existsSync(resolved)) {
      throw new Error(`Specified APK does not exist: ${resolved}`);
    }
    return { apkPath: resolved, cleanupDir: null, source: 'explicit' };
  }

  const versioned = versionedAssetName(versionName);
  const candidates = [
    path.join(repoRoot, 'app', 'build', 'outputs', 'apk', 'release', 'app-release.apk'),
    path.join(opts.archiveDir, versioned),
    ...(LEGACY_V1_ARCHIVE_DIR ? [path.join(LEGACY_V1_ARCHIVE_DIR, versioned)] : []),
  ];

  for (const candidate of candidates) {
    if (existsSync(candidate)) {
      return { apkPath: candidate, cleanupDir: null, source: candidate };
    }
  }

  if (opts.syncLatest || opts.verifyOnly) {
    const releases = await githubJson(`https://api.github.com/repos/${opts.repo}/releases?per_page=15`, { token });
    for (const rel of releases) {
      if (rel.draft) continue;
      const asset = (rel.assets || []).find((a) => a.name === EVERGREEN_ASSET_NAME)
        || (rel.assets || []).find((a) => /^DSH-Dot-v.*-android-release\.apk$/.test(a.name));
      if (asset?.browser_download_url) {
        const tmpDir = mkdtempSync(path.join(os.tmpdir(), 'dot-apk-carryover-'));
        const tmpApk = path.join(tmpDir, EVERGREEN_ASSET_NAME);
        const dlRes = await fetch(asset.browser_download_url, {
          headers: { 'User-Agent': 'dot-android-release-publisher/1.0' },
          redirect: 'follow',
        });
        if (!dlRes.ok) {
          rmSync(tmpDir, { recursive: true, force: true });
          throw new Error(`Failed to fetch carryover APK from ${rel.tag_name}: HTTP ${dlRes.status}`);
        }
        const buf = Buffer.from(await dlRes.arrayBuffer());
        await fs.writeFile(tmpApk, buf);
        return {
          apkPath: tmpApk,
          cleanupDir: tmpDir,
          source: `github:${rel.tag_name}/${asset.name}`,
        };
      }
    }
  }

  throw new Error(
    `No release APK found locally (${candidates.join(', ')}). Re-run with --build or --apk <path>.`,
  );
}

async function deleteReleaseAsset(repo, assetId, token) {
  const url = `https://api.github.com/repos/${repo}/releases/assets/${assetId}`;
  const backoffMs = [3000, 6000, 12000, 20000];
  let lastError = null;
  for (let attempt = 1; attempt <= backoffMs.length + 1; attempt += 1) {
    const res = await fetch(url, {
      method: 'DELETE',
      headers: apiHeaders(token),
    });
    if (res.ok || res.status === 404) {
      return;
    }
    const text = await res.text();
    lastError = new Error(`Failed deleting asset ${assetId} (${res.status}): ${text.slice(0, 300)}`);
    if (![500, 502, 503, 504].includes(res.status) || attempt > backoffMs.length) {
      throw lastError;
    }
    const waitMs = backoffMs[attempt - 1];
    console.warn(`[android-release] Transient HTTP ${res.status} deleting asset ${assetId} (attempt ${attempt}/${backoffMs.length + 1}); retrying in ${waitMs / 1000}s...`);
    await new Promise((resolve) => setTimeout(resolve, waitMs));
  }
  throw lastError;
}

async function uploadReleaseAsset(uploadUrlTemplate, filePath, assetName, token, { repo = null, releaseId = null } = {}) {
  const uploadBase = uploadUrlTemplate.replace(/\{[^}]*\}$/, '');
  const uploadUrl = `${uploadBase}?name=${encodeURIComponent(assetName)}`;
  const payload = await fs.readFile(filePath);
  const backoffMs = [3000, 6000, 12000, 20000];
  let lastError = null;

  for (let attempt = 1; attempt <= backoffMs.length + 1; attempt += 1) {
    if (attempt > 1 && repo && releaseId) {
      try {
        const assets = await githubJson(`https://api.github.com/repos/${repo}/releases/${releaseId}/assets`, { token });
        for (const a of assets || []) {
          if (a.name === assetName && a.state !== 'uploaded') {
            await deleteReleaseAsset(repo, a.id, token);
          }
        }
      } catch {
        // Best-effort partial cleanup before retry
      }
    }

    const res = await fetch(uploadUrl, {
      method: 'POST',
      headers: apiHeaders(token, {
        'Content-Type': 'application/vnd.android.package-archive',
        'Content-Length': String(payload.byteLength),
      }),
      body: payload,
    });
    const text = await res.text();
    if (res.ok) {
      return JSON.parse(text);
    }
    lastError = new Error(`Failed uploading asset ${assetName} (${res.status}): ${text.slice(0, 400)}`);
    if (![500, 502, 503, 504].includes(res.status) || attempt > backoffMs.length) {
      throw lastError;
    }
    const waitMs = backoffMs[attempt - 1];
    console.warn(`[android-release] Transient HTTP ${res.status} uploading ${assetName} (attempt ${attempt}/${backoffMs.length + 1}); retrying in ${waitMs / 1000}s...`);
    await new Promise((resolve) => setTimeout(resolve, waitMs));
  }
  throw lastError;
}

async function readLedgerJson(ledgerPath) {
  try {
    const raw = await fs.readFile(ledgerPath, 'utf8');
    const parsed = JSON.parse(raw);
    return parsed && typeof parsed === 'object' && !Array.isArray(parsed) ? parsed : {};
  } catch {
    return {};
  }
}

async function writeLedgerJsonAtomic(ledgerPath, data) {
  const dir = path.dirname(ledgerPath);
  await fs.mkdir(dir, { recursive: true });
  const tmp = path.join(dir, `.${path.basename(ledgerPath)}.tmp-${process.pid}-${Date.now().toString(36)}`);
  await fs.writeFile(tmp, `${JSON.stringify(data, null, 2)}\n`, 'utf8');
  await fs.rename(tmp, ledgerPath);
}

export async function recordArchivedEvergreenAsset(ledgerPath, asset, { repo = DEFAULT_REPO } = {}) {
  if (!ledgerPath || !asset || asset.id == null) return null;
  const ledger = await readLedgerJson(ledgerPath);
  const existingList = Array.isArray(ledger.archived_evergreen_assets) ? ledger.archived_evergreen_assets : [];
  const assetId = String(asset.id);
  const dlCount = Math.max(0, Number(asset.download_count ?? asset.downloads ?? 0) || 0);
  const entry = {
    id: assetId,
    name: String(asset.name || EVERGREEN_ASSET_NAME),
    downloads: dlCount,
    updatedAt: asset.updated_at || asset.updatedAt || null,
    archivedAt: new Date().toISOString(),
    repo,
  };
  const idx = existingList.findIndex((item) => item && String(item.id) === assetId);
  if (idx >= 0) {
    existingList[idx] = {
      ...existingList[idx],
      ...entry,
      downloads: Math.max(Number(existingList[idx].downloads) || 0, dlCount),
    };
  } else {
    existingList.push(entry);
  }
  ledger.archived_evergreen_assets = existingList;
  await writeLedgerJsonAtomic(ledgerPath, ledger);
  return ledger;
}

export async function recordSelfVerifyDownload(ledgerPath, asset) {
  if (!ledgerPath || !asset || asset.id == null) return null;
  const ledger = await readLedgerJson(ledgerPath);
  const map = (ledger.self_verify_downloads && typeof ledger.self_verify_downloads === 'object' && !Array.isArray(ledger.self_verify_downloads))
    ? { ...ledger.self_verify_downloads }
    : {};
  const assetId = String(asset.id);
  map[assetId] = (Number(map[assetId]) || 0) + 1;
  ledger.self_verify_downloads = map;
  await writeLedgerJsonAtomic(ledgerPath, ledger);
  return ledger;
}

async function replaceReleaseAsset({ repo, release, filePath, assetName, token, ledgerPath = DEFAULT_APK_LEDGER_PATH }) {
  const existing = (release.assets || []).find((a) => a.name === assetName);
  if (existing) {
    if (assetName === EVERGREEN_ASSET_NAME && ledgerPath) {
      try {
        await recordArchivedEvergreenAsset(ledgerPath, existing, { repo });
      } catch (err) {
        console.warn(`[android-release] Warning: failed recording evergreen download count before delete: ${err?.message || err}`);
      }
    }
    await deleteReleaseAsset(repo, existing.id, token);
  }
  return uploadReleaseAsset(release.upload_url, filePath, assetName, token, { repo, releaseId: release.id });
}

async function verifyPublicDownloads({ repo, tag, expectedTagName, expectedSha256, expectedSize }) {
  const pageUrl = tag === 'latest'
    ? `https://github.com/${repo}/releases/latest`
    : `https://github.com/${repo}/releases/tag/${encodeURIComponent(tag)}`;

  const pageRes = await fetch(pageUrl, {
    method: 'GET',
    headers: { 'User-Agent': 'dot-android-release-publisher/1.0' },
    redirect: 'follow',
  });
  if (!pageRes.ok) {
    throw new Error(`Public release page check failed (${pageRes.status}): ${pageUrl}`);
  }
  if (tag === 'latest' && expectedTagName && !pageRes.url.endsWith(`/tag/${expectedTagName}`)) {
    throw new Error(
      `Expected /releases/latest to resolve to /tag/${expectedTagName}, resolved to ${pageRes.url}`,
    );
  }

  const downloadUrl = tag === 'latest'
    ? `https://github.com/${repo}/releases/latest/download/${EVERGREEN_ASSET_NAME}`
    : `https://github.com/${repo}/releases/download/${encodeURIComponent(tag)}/${EVERGREEN_ASSET_NAME}`;

  const dlRes = await fetch(downloadUrl, {
    method: 'GET',
    headers: { 'User-Agent': 'dot-android-release-publisher/1.0' },
    redirect: 'follow',
  });
  if (!dlRes.ok || !dlRes.body) {
    throw new Error(`Public APK download failed (${dlRes.status}): ${downloadUrl}`);
  }

  const hash = createHash('sha256');
  let totalBytes = 0;
  for await (const chunk of dlRes.body) {
    hash.update(chunk);
    totalBytes += chunk.byteLength;
  }
  const actualSha256 = hash.digest('hex');
  if (totalBytes !== expectedSize || actualSha256 !== expectedSha256) {
    throw new Error(
      `Public downloaded APK digest/size mismatch! Expected size=${expectedSize} sha256=${expectedSha256}, got size=${totalBytes} sha256=${actualSha256}`,
    );
  }

  return {
    pageUrl,
    resolvedPageUrl: pageRes.url,
    downloadUrl,
    totalBytes,
    actualSha256,
  };
}

function runGradleBuild(repoRoot, env) {
  console.log(`[android-release] Building verified release APK in ${repoRoot}...`);
  const gradlew = path.join(repoRoot, 'gradlew');
  const res = spawnSync(gradlew, ['testDebugUnitTest', 'lintDebug', 'assembleRelease', '--no-daemon'], {
    cwd: repoRoot,
    env,
    stdio: 'inherit',
  });
  if (res.status !== 0) {
    throw new Error(`Gradle build/check failed with exit code ${res.status}`);
  }
}

export async function runCli(argv) {
  const opts = parseArgs(argv);
  if (opts.help) {
    printHelp();
    return;
  }

  const env = buildToolchainEnv();
  const repoRoot = DEFAULT_REPO_ROOT;

  if (opts.build) {
    if (opts.dryRun) {
      console.log('[android-release] --dry-run set: skipping Gradle build execution.');
    } else {
      runGradleBuild(repoRoot, env);
    }
  }

  const gradleText = await fs.readFile(opts.gradleFile, 'utf8');
  const { versionName, versionCode } = parseGradleVersion(gradleText);
  const versionedName = versionedAssetName(versionName);

  const token = (!opts.verifyOnly && !opts.dryRun) ? readGitHubToken() : null;
  let tokenForRead = token;
  if (!tokenForRead) {
    try {
      tokenForRead = readGitHubToken();
    } catch {
      tokenForRead = null;
    }
  }

  const { apkPath, cleanupDir, source } = await resolveApkPath({
    opts,
    versionName,
    repoRoot,
    token: tokenForRead,
  });

  try {
    const certInfo = await verifyApkSignature(apkPath, env);
    const stat = statSync(apkPath);
    const sha256 = await sha256File(apkPath);
    const sizeMb = formatSizeMb(stat.size);

    console.log(
      `[android-release] APK verified: v${versionName}${versionCode != null ? ` (${versionCode})` : ''} | ${sizeMb} (${stat.size} B) | source=${source}`,
    );
    console.log(`[android-release] Signing cert OK: ${certInfo.certDn} | certSha256=${certInfo.certSha256}`);
    console.log(`[android-release] APK SHA-256: ${sha256}`);

    if (!opts.verifyOnly && !opts.dryRun) {
      mkdirSync(opts.archiveDir, { recursive: true });
      const archiveTarget = path.join(opts.archiveDir, versionedName);
      if (path.resolve(apkPath) !== path.resolve(archiveTarget)) {
        copyFileSync(apkPath, archiveTarget);
      }
      console.log(`[android-release] Local archive ready: ${archiveTarget}`);
    }

    const release = await fetchTargetRelease(opts.repo, opts.tag, tokenForRead);
    const mergedTitle = mergeAndroidReleaseTitle(release.name, release.tag_name, versionName);
    const mergedBody = mergeAndroidReleaseBody(release.body, {
      versionName,
      sizeMb,
      sha256,
      repo: opts.repo,
    });

    const existingEvergreen = (release.assets || []).find((a) => a.name === EVERGREEN_ASSET_NAME);
    const existingVersioned = (release.assets || []).find((a) => a.name === versionedName);
    const assetsMatchSize = Boolean(
      existingEvergreen && existingEvergreen.size === stat.size
      && existingVersioned && existingVersioned.size === stat.size,
    );
    const metadataMatches = mergedTitle === (release.name || '')
      && mergedBody === normalizeNewlines(release.body || '');
    const needsMutation = opts.force || !assetsMatchSize || !metadataMatches;

    if (opts.verifyOnly) {
      if (!assetsMatchSize || !metadataMatches) {
        throw new Error(
          `Release ${release.tag_name} (id=${release.id}) is out of sync (assetsMatchSize=${assetsMatchSize}, metadataMatches=${metadataMatches}).`,
        );
      }
      const verified = await verifyPublicDownloads({
        repo: opts.repo,
        tag: opts.tag,
        expectedTagName: release.tag_name,
        expectedSha256: sha256,
        expectedSize: stat.size,
      });
      console.log(`[android-release] VERIFY ONLY PASS: ${verified.downloadUrl} (${verified.actualSha256})`);
      return;
    }

    if (opts.dryRun) {
      console.log(`[android-release] DRY RUN against release ${release.tag_name} (id=${release.id}):`);
      console.log(`  needsMutation: ${needsMutation} (assetsMatchSize=${assetsMatchSize}, metadataMatches=${metadataMatches})`);
      console.log(`  plannedTitle:  ${mergedTitle}`);
      console.log('  plannedBody:\n' + mergedBody);
      return;
    }

    if (!needsMutation) {
      console.log(
        `[android-release] Release ${release.tag_name} (id=${release.id}) already in sync; running public SHA-256 verification...`,
      );
      const verified = await verifyPublicDownloads({
        repo: opts.repo,
        tag: opts.tag,
        expectedTagName: release.tag_name,
        expectedSha256: sha256,
        expectedSize: stat.size,
      });
      console.log(`[android-release] SYNC CHECK PASS: ${verified.resolvedPageUrl}`);
      console.log(`[android-release] DIRECT URL PASS: ${verified.downloadUrl} (sha256=${verified.actualSha256})`);
      return;
    }

    console.log(`[android-release] Updating GitHub Release ${release.tag_name} (id=${release.id}) on ${opts.repo}...`);
    await replaceReleaseAsset({
      repo: opts.repo,
      release,
      filePath: apkPath,
      assetName: versionedName,
      token,
    });
    const uploadedEvergreen = await replaceReleaseAsset({
      repo: opts.repo,
      release,
      filePath: apkPath,
      assetName: EVERGREEN_ASSET_NAME,
      token,
      ledgerPath: DEFAULT_APK_LEDGER_PATH,
    });
    await githubJson(`https://api.github.com/repos/${opts.repo}/releases/${release.id}`, {
      method: 'PATCH',
      token,
      body: {
        name: mergedTitle,
        body: mergedBody,
      },
    });

    const verified = await verifyPublicDownloads({
      repo: opts.repo,
      tag: opts.tag,
      expectedTagName: release.tag_name,
      expectedSha256: sha256,
      expectedSize: stat.size,
    });
    try {
      await recordSelfVerifyDownload(DEFAULT_APK_LEDGER_PATH, uploadedEvergreen);
    } catch (err) {
      console.warn(`[android-release] Warning: failed recording self-verify download: ${err?.message || err}`);
    }
    console.log(`[android-release] PUBLISH PASS: ${verified.resolvedPageUrl}`);
    console.log(`[android-release] DIRECT URL PASS: ${verified.downloadUrl} (sha256=${verified.actualSha256})`);
  } finally {
    if (cleanupDir) {
      rmSync(cleanupDir, { recursive: true, force: true });
    }
  }
}

const isEntrypoint = process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url);
if (isEntrypoint) {
  runCli(process.argv.slice(2)).catch((err) => {
    console.error(`[android-release] ERROR: ${err?.message || err}`);
    process.exitCode = 1;
  });
}
