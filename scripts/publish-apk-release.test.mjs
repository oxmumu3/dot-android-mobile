import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

import {
  DEFAULT_REPO,
  EVERGREEN_ASSET_NAME,
  formatSizeMb,
  mergeAndroidReleaseBody,
  mergeAndroidReleaseTitle,
  parseArgs,
  parseGradleVersion,
  recordArchivedEvergreenAsset,
  recordSelfVerifyDownload,
  versionedAssetName,
} from './publish-apk-release.mjs';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(__dirname, '..');

test('parseGradleVersion extracts versionName and versionCode from real build.gradle.kts', () => {
  const gradleText = fs.readFileSync(path.join(repoRoot, 'app/build.gradle.kts'), 'utf8');
  const parsed = parseGradleVersion(gradleText);
  assert.match(parsed.versionName, /^\d+\.\d+\.\d+/);
  assert.equal(typeof parsed.versionCode, 'number');
  assert.ok(parsed.versionCode >= 1);
  assert.equal(versionedAssetName('1.3.3'), 'DSH-Dot-v1.3.3-android-release.apk');
  assert.equal(formatSizeMb(6257855), '6.0 MB');
});

test('mergeAndroidReleaseTitle appends or upgrades Android suffix cleanly', () => {
  assert.equal(
    mergeAndroidReleaseTitle('v0.43.1 · 桌面端双兼容 + Android v1.3.2 安装包', 'v0.43.1', '1.3.3'),
    'v0.43.1 · 桌面端双兼容 + Android v1.3.3 安装包',
  );
  assert.equal(
    mergeAndroidReleaseTitle('v0.44.0 · 桌面端新特性', 'v0.44.0', '1.3.2'),
    'v0.44.0 · 桌面端新特性 + Android v1.3.2 安装包',
  );
  assert.equal(
    mergeAndroidReleaseTitle('', 'v0.44.0', '1.3.2'),
    'v0.44.0 · Android v1.3.2 安装包',
  );
});

test('mergeAndroidReleaseBody preserves desktop notes, injects mandatory install template, and upgrades idempotently', () => {
  const shaOld = 'a'.repeat(64);
  const shaNew = 'b'.repeat(64);

  const freshBody = mergeAndroidReleaseBody('Desktop bugfixes and OAuth stability.', {
    versionName: '1.3.2',
    sizeMb: '6.0 MB',
    sha256: shaOld,
    repo: DEFAULT_REPO,
  });

  assert.match(freshBody, /^Desktop bugfixes and OAuth stability\./);
  assert.match(freshBody, new RegExp(`https://github\\.com/${DEFAULT_REPO}/releases/latest/download/${EVERGREEN_ASSET_NAME}`));
  assert.match(freshBody, new RegExp(`### 手机端下载（Android v1\\.3\\.2）`));
  assert.match(freshBody, new RegExp(shaOld));
  assert.match(freshBody, /### 桌面端 DSH Dot 插件安装方式/);
  assert.match(freshBody, /@oxmumu3\/dsh-project-companion@latest/);
  assert.doesNotMatch(freshBody, /dsh plugin add/);

  const upgradedBody = mergeAndroidReleaseBody(freshBody.replace(/\n/g, '\r\n'), {
    versionName: '1.3.3',
    sizeMb: '6.2 MB',
    sha256: shaNew,
    repo: DEFAULT_REPO,
  });

  assert.match(upgradedBody, /^Desktop bugfixes and OAuth stability\./);
  assert.match(upgradedBody, /### 手机端下载（Android v1\.3\.3）/);
  assert.match(upgradedBody, new RegExp(shaNew));
  assert.doesNotMatch(upgradedBody, /Android v1\.3\.2/);
  assert.doesNotMatch(upgradedBody, new RegExp(shaOld));

  const idempotentSecondPass = mergeAndroidReleaseBody(upgradedBody, {
    versionName: '1.3.3',
    sizeMb: '6.2 MB',
    sha256: shaNew,
    repo: DEFAULT_REPO,
  });
  assert.equal(idempotentSecondPass, upgradedBody);
});

test('parseArgs handles flags and rejects conflicting --build --verify-only', () => {
  const syncArgs = parseArgs(['--sync-latest', '--force']);
  assert.equal(syncArgs.syncLatest, true);
  assert.equal(syncArgs.force, true);
  assert.equal(syncArgs.repo, DEFAULT_REPO);

  assert.throws(() => parseArgs(['--build', '--verify-only']), /cannot be combined/);
});

test('recordArchivedEvergreenAsset and recordSelfVerifyDownload persist idempotently', async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'dot-apk-ledger-'));
  try {
    const ledgerPath = path.join(tmpDir, 'android-apk-ledger.json');
    await recordArchivedEvergreenAsset(ledgerPath, {
      id: 1001,
      name: EVERGREEN_ASSET_NAME,
      download_count: 5,
      updated_at: '2026-11-29T10:00:00Z',
    });
    await recordArchivedEvergreenAsset(ledgerPath, {
      id: 1001,
      name: EVERGREEN_ASSET_NAME,
      download_count: 3, // smaller count must not overwrite larger archived count
      updated_at: '2026-11-29T10:00:00Z',
    });
    await recordSelfVerifyDownload(ledgerPath, { id: 1002 });
    await recordSelfVerifyDownload(ledgerPath, { id: 1002 });

    const saved = JSON.parse(fs.readFileSync(ledgerPath, 'utf8'));
    assert.equal(saved.archived_evergreen_assets.length, 1);
    assert.equal(saved.archived_evergreen_assets[0].id, '1001');
    assert.equal(saved.archived_evergreen_assets[0].downloads, 5);
    assert.equal(saved.self_verify_downloads['1002'], 2);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});
