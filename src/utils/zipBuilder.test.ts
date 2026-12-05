import test from 'node:test';
import assert from 'node:assert/strict';
import { buildZipArchive, computeCrc32 } from './zipBuilder';
import { buildProjectFiles, filterProjectFiles, groupFilesByCategory } from './projectIndex';

test('computeCrc32 matches standard IEEE 802.3 vector', () => {
  const bytes = new TextEncoder().encode('123456789');
  assert.equal(computeCrc32(bytes), 0xcbf43926);
});

test('buildZipArchive emits valid PKZIP local header and EOCD markers', () => {
  const archive = buildZipArchive([
    { path: 'TrafficLedger/README.md', content: '# TrafficLedger\n' },
    { path: 'TrafficLedger/app/DomainHitCache.kt', content: 'const val MAX = 4056\n' },
  ]);

  const view = new DataView(archive.buffer);
  // Local file header magic PK\x03\x04
  assert.equal(view.getUint32(0, true), 0x04034b50);
  // EOCD magic PK\x05\x06 at tail (22 bytes)
  const eocdOffset = archive.length - 22;
  assert.equal(view.getUint32(eocdOffset, true), 0x06054b50);
  // Total entries count == 2
  assert.equal(view.getUint16(eocdOffset + 10, true), 2);
});

test('projectIndex categorizes, filters, and groups Android Kotlin files', () => {
  const files = buildProjectFiles({
    '/android-app/app/src/main/java/com/trafficledger/vpn/cache/DomainHitCache.kt':
      'const val MAX_CACHE_ENTRIES = 4056',
    '/android-app/app/src/main/java/com/trafficledger/vpn/vpn/LocalTrafficVpnService.kt':
      'class LocalTrafficVpnService : VpnService()',
    '/android-app/app/src/test/java/com/trafficledger/vpn/cache/DomainHitCacheTest.kt':
      'class DomainHitCacheTest {}',
  });

  assert.equal(files.length, 3);
  const filteredByContent = filterProjectFiles(files, '4056', 'All');
  assert.equal(filteredByContent.length, 1);
  assert.equal(filteredByContent[0].fileName, 'DomainHitCache.kt');

  const groups = groupFilesByCategory(files);
  assert.equal(groups.length, 3);
  assert.equal(groups[0].category, 'VPN & Packet Engine');
});
