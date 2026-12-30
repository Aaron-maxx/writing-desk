import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { errorResponse, sha256Hex } from './util.js';

/**
 * P2-01 图片资源存储：仅接受受信任的位图（PNG/JPEG/WebP/GIF），按内容哈希命名，
 * 文件放在服务端本机 assets 目录；不做任何远程抓取。经 /write/api/assets/:id 读取
 * （仍受站点 /write/ 认证保护）。
 */

export const MAX_ASSET_BYTES = 10 * 1024 * 1024;
export const ASSET_ID_RE = /^[a-f0-9]{64}\.(png|jpg|jpeg|webp|gif)$/;

const MIME_EXT = {
  'image/png': 'png',
  'image/jpeg': 'jpg',
  'image/webp': 'webp',
  'image/gif': 'gif',
};

const EXT_MIME = {
  png: 'image/png',
  jpg: 'image/jpeg',
  jpeg: 'image/jpeg',
  webp: 'image/webp',
  gif: 'image/gif',
};

function sniffImage(buf) {
  if (!buf || buf.length < 12) return null;
  if (buf[0] === 0x89 && buf[1] === 0x50 && buf[2] === 0x4e && buf[3] === 0x47) return 'image/png';
  if (buf[0] === 0xff && buf[1] === 0xd8 && buf[2] === 0xff) return 'image/jpeg';
  if (buf.subarray(0, 4).toString('ascii') === 'RIFF' && buf.subarray(8, 12).toString('ascii') === 'WEBP') return 'image/webp';
  if (buf.subarray(0, 6).toString('ascii') === 'GIF87a' || buf.subarray(0, 6).toString('ascii') === 'GIF89a') return 'image/gif';
  return null;
}

export function saveImageAsset(buffer, declaredMime, assetsDir) {
  if (!Buffer.isBuffer(buffer) || buffer.length === 0) throw errorResponse('bad-request', '缺少图片文件');
  if (buffer.length > MAX_ASSET_BYTES) throw errorResponse('payload-too-large', '图片超过 10MB');
  const sniffed = sniffImage(buffer);
  if (!sniffed) throw errorResponse('validation-failed', '只支持 PNG/JPEG/WebP/GIF 位图');
  const declared = String(declaredMime || '').toLowerCase();
  if (declared && declared !== sniffed && !(declared === 'image/jpg' && sniffed === 'image/jpeg')) {
    throw errorResponse('validation-failed', '图片声明类型与实际内容不一致');
  }
  const ext = MIME_EXT[sniffed];
  const sha = sha256Hex(buffer);
  const id = `${sha}.${ext}`;
  fs.mkdirSync(assetsDir, { recursive: true });
  const dest = path.join(assetsDir, id);
  if (!fs.existsSync(dest)) {
    const tmp = `${dest}.tmp-${crypto.randomBytes(4).toString('hex')}`;
    fs.writeFileSync(tmp, buffer, { mode: 0o644 });
    fs.renameSync(tmp, dest);
  }
  return { id, filename: id, mime: sniffed, size: buffer.length, sha256: sha };
}

export function readImageAsset(id, assetsDir) {
  if (!ASSET_ID_RE.test(String(id || ''))) return null;
  const ext = String(id).split('.').pop();
  const dest = path.join(assetsDir, id);
  if (!fs.existsSync(dest)) return null;
  return { buffer: fs.readFileSync(dest), mime: EXT_MIME[ext] || 'application/octet-stream' };
}
