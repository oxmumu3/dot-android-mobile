#!/usr/bin/env node
import fs from 'node:fs';
import path from 'node:path';
import zlib from 'node:zlib';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.dirname(__dirname);
const resRoot = path.join(repoRoot, 'app', 'src', 'main', 'res');

const DENSITIES = [
  ['mipmap-mdpi', 48],
  ['mipmap-hdpi', 72],
  ['mipmap-xhdpi', 96],
  ['mipmap-xxhdpi', 144],
  ['mipmap-xxxhdpi', 192],
];

function crc32(buf) {
  let c = 0xffffffff;
  for (let i = 0; i < buf.length; i++) {
    c ^= buf[i];
    for (let k = 0; k < 8; k++) {
      c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    }
  }
  return (c ^ 0xffffffff) >>> 0;
}

function pngChunk(type, data) {
  const typeBuf = Buffer.from(type, 'ascii');
  const lenBuf = Buffer.alloc(4);
  lenBuf.writeUInt32BE(data.length, 0);
  const crcBuf = Buffer.alloc(4);
  crcBuf.writeUInt32BE(crc32(Buffer.concat([typeBuf, data])), 0);
  return Buffer.concat([lenBuf, typeBuf, data, crcBuf]);
}

function clamp(v) {
  return Math.max(0, Math.min(255, Math.round(v)));
}

function lerp(a, b, t) {
  return a + (b - a) * t;
}

function smoothstep(edge0, edge1, x) {
  const t = Math.max(0, Math.min(1, (x - edge0) / (edge1 - edge0)));
  return t * t * (3 - 2 * t);
}

function conicWisteriaColor(sx, sy, satDist, scale) {
  const stops = [
    [0, 126, 87, 194],
    [95, 196, 109, 158],
    [195, 217, 155, 82],
    [285, 94, 84, 184],
    [360, 126, 87, 194],
  ];
  const cssDeg = ((Math.atan2(sx, -sy) * 180) / Math.PI + 360) % 360;
  const relDeg = (cssDeg - 28 + 360) % 360;

  let cr = stops[0][1];
  let cg = stops[0][2];
  let cb = stops[0][3];
  for (let i = 0; i < stops.length - 1; i++) {
    const [d0, r0, g0, b0] = stops[i];
    const [d1, r1, g1, b1] = stops[i + 1];
    if (relDeg >= d0 && relDeg <= d1) {
      const t = (relDeg - d0) / (d1 - d0);
      cr = lerp(r0, r1, t);
      cg = lerp(g0, g1, t);
      cb = lerp(b0, b1, t);
      break;
    }
  }
  const poleLimit = 2.2 * scale;
  if (satDist < poleLimit) {
    const poleT = smoothstep(0.0, poleLimit, satDist);
    cr = lerp(158, cr, poleT);
    cg = lerp(109, cg, poleT);
    cb = lerp(155, cb, poleT);
  }
  return [cr, cg, cb];
}

function renderIconPng(size, { roundMask = false } = {}) {
  const rawScanlines = Buffer.alloc(size * (1 + size * 4));
  const scale = size / 1024;
  const cx = size / 2;
  const cy = size / 2;
  const maxHalf = size * 0.46;
  const cornerRadius = roundMask ? maxHalf : size * 0.11;

  for (let y = 0; y < size; y++) {
    const rowOffset = y * (1 + size * 4);
    rawScanlines[rowOffset] = 0;
    for (let x = 0; x < size; x++) {
      const dx = x - cx;
      const dy = y - cy;
      const dist = Math.hypot(dx, dy);

      // Shape alpha (rounded rect or circle for legacy launchers)
      const qx = Math.abs(dx) - (maxHalf - cornerRadius);
      const qy = Math.abs(dy) - (maxHalf - cornerRadius);
      const sdf = roundMask
        ? dist - maxHalf
        : Math.hypot(Math.max(qx, 0), Math.max(qy, 0)) + Math.min(Math.max(qx, qy), 0) - cornerRadius;
      const alpha = sdf >= 0.75 ? 0 : (sdf <= -0.75 ? 255 : clamp((1 - smoothstep(-0.75, 0.75, sdf)) * 255));

      const radial = Math.min(1, dist / (724 * scale));
      let r = lerp(246, 234, radial * radial);
      let g = lerp(244, 227, radial * radial);
      let b = lerp(239, 213, radial * radial);

      const ringR = 336 * scale;
      const ringHalfStroke = Math.max(0.8, 2.2 * scale);
      const ringDist = Math.abs(dist - ringR);
      if (ringDist < ringHalfStroke + 0.8) {
        const ringAlpha = (1 - smoothstep(ringHalfStroke * 0.4, ringHalfStroke + 0.8, ringDist)) * 0.68;
        r = lerp(r, 198, ringAlpha);
        g = lerp(g, 191, ringAlpha);
        b = lerp(b, 176, ringAlpha);
      }

      const sealR = 220 * scale;
      const shadowDist = Math.hypot(dx, dy - 18 * scale);
      if (shadowDist < 248 * scale && dist > sealR - 2 * scale) {
        const sh = (1 - smoothstep(214 * scale, 248 * scale, shadowDist)) * 0.14;
        r = lerp(r, 20, sh);
        g = lerp(g, 19, sh);
        b = lerp(b, 18, sh);
      }

      if (dist < sealR + 1.0) {
        const discMask = 1 - smoothstep(sealR - 0.8, sealR + 0.8, dist);
        const lightT = Math.max(0, Math.min(1, (dy + sealR) / (2 * sealR)));
        r = lerp(r, lerp(36, 21, lightT), discMask);
        g = lerp(g, lerp(35, 20, lightT), discMask);
        b = lerp(b, lerp(32, 19, lightT), discMask);
      }

      const holeR = 44 * scale;
      if (dist < holeR + 1.0) {
        const coreMask = 1 - smoothstep(holeR - 0.75, holeR + 0.75, dist);
        r = lerp(r, 242, coreMask);
        g = lerp(g, 239, coreMask);
        b = lerp(b, 230, coreMask);
      }

      const sx = x - (cx + 150 * scale);
      const sy = y - (cy - 150 * scale);
      const satDist = Math.hypot(sx, sy);
      const haloR = 31 * scale;
      if (satDist < haloR + 0.9) {
        const haloAlpha = (1 - smoothstep(haloR - 0.7, haloR + 0.9, satDist)) * 0.25;
        r = lerp(r, 126, haloAlpha);
        g = lerp(g, 87, haloAlpha);
        b = lerp(b, 194, haloAlpha);
      }

      const satR = Math.max(1.2, 18 * scale);
      if (satDist < satR + 0.9) {
        const satMask = 1 - smoothstep(satR - 0.7, satR + 0.8, satDist);
        const [wr, wg, wb] = conicWisteriaColor(sx, sy, satDist, scale);
        r = lerp(r, wr, satMask);
        g = lerp(g, wg, satMask);
        b = lerp(b, wb, satMask);
      }

      const px = rowOffset + 1 + x * 4;
      rawScanlines[px] = clamp(r);
      rawScanlines[px + 1] = clamp(g);
      rawScanlines[px + 2] = clamp(b);
      rawScanlines[px + 3] = alpha;
    }
  }

  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(size, 0);
  ihdr.writeUInt32BE(size, 4);
  ihdr[8] = 8;
  ihdr[9] = 6; // RGBA
  ihdr[10] = 0;
  ihdr[11] = 0;
  ihdr[12] = 0;

  const compressed = zlib.deflateSync(rawScanlines, { level: 9 });
  const pngSig = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]);
  return Buffer.concat([pngSig, pngChunk('IHDR', ihdr), pngChunk('IDAT', compressed), pngChunk('IEND', Buffer.alloc(0))]);
}

for (const [folder, px] of DENSITIES) {
  const dir = path.join(resRoot, folder);
  fs.mkdirSync(dir, { recursive: true });
  fs.writeFileSync(path.join(dir, 'ic_launcher.png'), renderIconPng(px, { roundMask: false }));
  fs.writeFileSync(path.join(dir, 'ic_launcher_round.png'), renderIconPng(px, { roundMask: true }));
  console.log(`Generated ${folder} (${px}x${px})`);
}
